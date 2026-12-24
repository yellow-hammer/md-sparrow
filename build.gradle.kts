import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.javadoc.Javadoc
import java.io.File
import java.security.MessageDigest

buildscript {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        constraints {
            classpath("org.codehaus.plexus:plexus-utils:4.3.0")
            classpath("org.apache.logging.log4j:log4j-core:2.26.1")
            classpath("org.apache.logging.log4j:log4j-api:2.26.1")
        }
    }
    configurations.named("classpath") {
        resolutionStrategy.force(
            "org.codehaus.plexus:plexus-utils:4.3.0",
            "org.apache.logging.log4j:log4j-core:2.26.1",
            "org.apache.logging.log4j:log4j-api:2.26.1",
        )
    }
}

plugins {
    `java-library`
    application
    id("com.gradleup.shadow") version "9.6.1"
}

repositories {
    mavenCentral()
}

group = "io.github.yellowhammer"
version = "0.8.0"

// Корень XSD: каталог submodule `resources/namespace-forest/` (см. .gitmodules, gradle.properties `xsd.root`).
val xsdRootPath = (findProperty("xsd.root") as String?) ?: "resources/namespace-forest"
val xsdRootDir = layout.projectDirectory.dir(xsdRootPath)
// XSD выгрузки конфигуратора: schemas/designer/<версия формата>
val schemasDir = xsdRootDir.dir("schemas/designer")

// Метамодель 1С:EDT: schemas/edt/<версия EDT>/ecore
val edtSchemasDir = xsdRootDir.dir("schemas/edt")

/** Самая свежая версия схем EDT в хранилище: свойства только добавляются, поэтому старые проекты она описывает тоже. */
fun latestEdtVersion(): String? =
    edtSchemasDir.asFile.listFiles { file: File -> file.isDirectory && file.name.matches(Regex("[0-9]{4}[.][0-9]+")) }
        ?.maxByOrNull { file ->
            val (year, release) = file.name.split(".").map(String::toInt)
            year * 100 + release
        }
        ?.name

/**
 * Схемы метамодели метаданных: от классов конфигурации по ссылкам между схемами.
 *
 * Метамодель EDT описывает и редактор, и отладчик, и формы - в jar нужна только
 * та её часть, без которой не прочитать метаданные.
 */
fun edtMetadataSchemas(ecoreDir: File): List<File> {
    val files = ecoreDir.listFiles { file: File -> file.name.endsWith(".ecore") }?.toList() ?: emptyList()
    val byName = files.associateBy { it.name }
    val byNamespace = mutableMapOf<String, File>()
    val texts = files.associateWith { it.readText() }
    texts.forEach { (file, text) ->
        Regex("nsURI=\"([^\"]+)\"").findAll(text).forEach { match ->
            byNamespace.putIfAbsent(match.groupValues[1], file)
        }
    }

    val roots = listOf(
        "g5.1c.ru.v8.dt.metadata.mdclass.ecore",
        "g5.1c.ru.v8.dt.metadata.mdclass.extension.ecore",
        // Управляемая форма: по ней панель знает свойства элементов
        "g5.1c.ru.v8.dt.form.ecore",
        // Поставка: режимы поддержки объектов в Configuration.distr
        "g5.1c.ru.v8.dt.distribution.model.ecore",
    )
    val chosen = linkedSetOf<File>()
    val queue = ArrayDeque(roots.mapNotNull { byName[it] })
    while (queue.isNotEmpty()) {
        val file = queue.removeFirst()
        if (!chosen.add(file)) {
            continue
        }
        // Схемы ссылаются друг на друга и по пространству имён, и по имени файла
        Regex("href=\"([^\"#]+)#").findAll(texts.getValue(file)).forEach { match ->
            val target = match.groupValues[1]
            val dependency = byNamespace[target] ?: byName[target]
            if (dependency != null && dependency !in chosen) {
                queue.addLast(dependency)
            }
        }
    }
    return chosen.toList()
}

val prepareEdtSchemas = tasks.register("prepareEdtSchemas") {
    val version = latestEdtVersion()
    val ecoreDir = version?.let { edtSchemasDir.dir("$it/ecore").asFile }
    val target = layout.buildDirectory.dir("generated/edt-schemas")
    inputs.dir(edtSchemasDir).withPropertyName("схемы EDT")
    outputs.dir(target)
    doLast {
        val output = target.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        if (ecoreDir == null || !ecoreDir.isDirectory) {
            throw GradleException("Схемы EDT не найдены: $edtSchemasDir. Обновите submodule namespace-forest.")
        }
        val schemas = edtMetadataSchemas(ecoreDir)
        if (schemas.isEmpty()) {
            throw GradleException("В $ecoreDir нет схем метаданных EDT.")
        }
        schemas.forEach { it.copyTo(output.resolve(it.name), overwrite = true) }
        // Каталог ресурсов из jar не перечислить: список файлов и версия лежат рядом
        output.resolve("index.txt").writeText(schemas.joinToString("\n") { it.name } + "\n")
        output.resolve("version.txt").writeText("$version\n")
    }
}

// Пространства имён 1С → имя файла xsd и сегмент Java-пакета.
// Состав каталога версии может отличаться: берём только те схемы, что там лежат.
data class Ns(val uri: String, val file: String, val pkg: String)

val schemaNamespaces = listOf(
    Ns("http://v8.1c.ru/8.1/data/core", "v8.1c.ru-8.1-data-core.xsd", "v8_1_data_core"),
    Ns("http://v8.1c.ru/8.1/data/enterprise", "v8.1c.ru-8.1-data-enterprise.xsd", "v8_1_data_enterprise"),
    Ns("http://v8.1c.ru/8.1/data/ui", "v8.1c.ru-8.1-data-ui.xsd", "v8_1_data_ui"),
    Ns("http://v8.1c.ru/8.2/managed-application/core", "v8.1c.ru-8.2-managed-application-core.xsd", "v8_2_managed_application_core"),
    Ns("http://v8.1c.ru/8.2/managed-application/cmi", "v8.1c.ru-8.2-managed-application-cmi.xsd", "v8_2_managed_application_cmi"),
    Ns("http://v8.1c.ru/8.2/managed-application/logform", "v8.1c.ru-8.2-managed-application-logform.xsd", "v8_2_managed_application_logform"),
    Ns("http://v8.1c.ru/8.3/xcf/enums", "v8.1c.ru-8.3-xcf-enums.xsd", "v8_3_xcf_enums"),
    Ns("http://v8.1c.ru/8.3/xcf/readable", "v8.1c.ru-8.3-xcf-readable.xsd", "v8_3_xcf_readable"),
    Ns("http://v8.1c.ru/8.3/xcf/predef", "v8.1c.ru-8.3-xcf-predef.xsd", "v8_3_xcf_predef"),
    Ns("http://v8.1c.ru/8.2/data/spreadsheet", "v8.1c.ru-8.2-data-spreadsheet.xsd", "v8_2_data_spreadsheet"),
    Ns("http://v8.1c.ru/8.2/data/bsl", "v8.1c.ru-8.2-data-bsl.xsd", "v8_2_data_bsl"),
    Ns("http://v8.1c.ru/8.2/managed-application/modules", "v8.1c.ru-8.2-managed-application-modules.xsd", "v8_2_managed_application_modules"),
    Ns("http://v8.1c.ru/8.2/uobjects", "v8.1c.ru-8.2-uobjects.xsd", "v8_2_uobjects"),
    Ns("http://v8.1c.ru/8.3/MDClasses", "v8.1c.ru-8.3-MDClasses.xsd", "mdclasses"),
    Ns("http://v8.1c.ru/8.3/xcf/logform", "v8.1c.ru-8.3-xcf-logform.xsd", "v8_3_xcf_logform"),
    Ns("http://v8.1c.ru/8.2/managed-application/dynamic-list-data", "v8.1c.ru-8.2-managed-application-dynamic-list-data.xsd", "v8_2_managed_application_dynamic_list_data"),
    Ns("http://v8.1c.ru/8.3/data/pdf", "v8.1c.ru-8.3-data-pdf.xsd", "v8_3_data_pdf"),
    Ns("http://v8.1c.ru/8.1/data-composition-system/core", "v8.1c.ru-8.1-data-composition-system-core.xsd", "v8_1_dcs_core"),
    Ns("http://v8.1c.ru/8.1/data-composition-system/common", "v8.1c.ru-8.1-data-composition-system-common.xsd", "v8_1_dcs_common"),
    Ns("http://v8.1c.ru/8.1/data-composition-system/details", "v8.1c.ru-8.1-data-composition-system-details.xsd", "v8_1_dcs_details"),
    Ns("http://v8.1c.ru/8.1/data-composition-system/schema", "v8.1c.ru-8.1-data-composition-system-schema.xsd", "v8_1_dcs_schema"),
    Ns("http://v8.1c.ru/8.1/data-composition-system/settings", "v8.1c.ru-8.1-data-composition-system-settings.xsd", "v8_1_dcs_settings"),
    Ns("http://v8.1c.ru/8.1/data-composition-system/area-template", "v8.1c.ru-8.1-data-composition-system-area-template.xsd", "v8_1_dcs_area_template"),
)

val mdClassesFile = "v8.1c.ru-8.3-MDClasses.xsd"
val logFormFile = "v8.1c.ru-8.3-xcf-logform.xsd"

// Корни генерации: MDClasses (объекты метаданных) и logform (содержимое управляемой формы).
// Второго корня в старых каталогах ещё нет, поэтому берём только существующие.
val rootSchemaFiles = listOf(mdClassesFile, logFormFile)

fun namespacesIn(dir: File): List<Ns> = schemaNamespaces.filter { File(dir, it.file).isFile }

fun rootsIn(dir: File): List<String> = rootSchemaFiles.filter { File(dir, it).isFile }

// Версия формата -> сегмент пакета (2.17 -> v2_17).
fun versionToModelId(version: String): String = "v" + version.replace('.', '_')

// SHA-1 набора *.xsd каталога (для дедупа идентичных форматов в одну модель).
fun schemaSetHash(dir: File): String {
    val md = MessageDigest.getInstance("SHA-1")
    dir.listFiles { f -> f.isFile && f.name.endsWith(".xsd") }
        ?.sortedBy { it.name }
        ?.forEach { md.update(it.readBytes()) }
    return md.digest().joinToString("") { "%02x".format(it) }
}

// Каталоги форматов в submodule (только те, где есть MDClasses.xsd).
fun discoverVersions(): List<String> {
    val dir = schemasDir.asFile
    if (!dir.isDirectory) return emptyList()
    return dir.listFiles { f -> f.isDirectory && File(f, mdClassesFile).isFile }
        ?.map { it.name }
        ?.sortedWith(compareBy({ it.substringBefore('.').toIntOrNull() ?: 0 },
            { it.substringAfter('.').toIntOrNull() ?: 0 }))
        ?: emptyList()
}

// Дедуп: версия -> modelId (версия-представитель группы с одинаковым набором схем).
fun dedupModels(versions: List<String>): Map<String, String> {
    val hashToRep = LinkedHashMap<String, String>()
    val versionToModel = LinkedHashMap<String, String>()
    for (v in versions) {
        val h = schemaSetHash(schemasDir.dir(v).asFile)
        val rep = hashToRep.getOrPut(h) { v }
        versionToModel[v] = versionToModelId(rep)
    }
    return versionToModel
}

fun bindingsXml(modelId: String, namespaces: List<Ns>): String {
    val sb = StringBuilder()
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
    sb.append("<jaxb:bindings version=\"3.0\" xmlns:jaxb=\"https://jakarta.ee/xml/ns/jaxb\" xmlns:xs=\"http://www.w3.org/2001/XMLSchema\">\n")
    for (ns in namespaces) {
        sb.append("  <jaxb:bindings scd=\"x-schema::tns\" xmlns:tns=\"").append(ns.uri).append("\">\n")
        sb.append("    <jaxb:schemaBindings>\n")
        sb.append("      <jaxb:package name=\"io.github.yellowhammer.designerxml.jaxb.")
            .append(modelId).append('.').append(ns.pkg).append("\"/>\n")
        sb.append("    </jaxb:schemaBindings>\n")
        sb.append("  </jaxb:bindings>\n")
    }
    sb.append("</jaxb:bindings>\n")
    return sb.toString()
}

// Схема формы объявляет состав элементов как xs:choice, хотя платформа кладёт в ChildItems
// элементы разных типов вперемешку и их порядок - это порядок на форме. Без этой привязки XJC
// раскладывает элементы по спискам на каждый тип и порядок теряется.
fun formBindingsXml(absSchemaDir: File): String {
    val schemaUri = File(absSchemaDir, logFormFile).toURI().toString()
    return """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <jaxb:bindings version="3.0" xmlns:jaxb="https://jakarta.ee/xml/ns/jaxb" xmlns:xs="http://www.w3.org/2001/XMLSchema">
          <jaxb:bindings schemaLocation="$schemaUri">
            <jaxb:bindings node="//xs:complexType[@name='ChildItems']/xs:choice">
              <jaxb:property name="items"/>
            </jaxb:bindings>
            <jaxb:bindings node="//xs:complexType[@name='FormAttributeColumns']/xs:choice">
              <jaxb:property name="columns"/>
            </jaxb:bindings>
            <jaxb:bindings node="//xs:complexType[@name='Field']//xs:element[@name='DisplayImportance']">
              <jaxb:property name="fieldDisplayImportance"/>
            </jaxb:bindings>
          </jaxb:bindings>
        </jaxb:bindings>
    """.trimIndent()
}

fun catalogXml(absSchemaDir: File, namespaces: List<Ns>, roots: List<String>): String {
    val sb = StringBuilder()
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    sb.append("<catalog xmlns=\"urn:oasis:names:tc:entity:xmlns:xml:catalog\">\n")
    for (ns in namespaces) {
        if (ns.file in roots) continue
        val uri = File(absSchemaDir, ns.file).toURI().toString()
        sb.append("  <uri name=\"").append(ns.uri).append("\" uri=\"").append(uri).append("\"/>\n")
    }
    sb.append("</catalog>\n")
    return sb.toString()
}

val discoveredVersions = discoverVersions()
val versionToModel = dedupModels(discoveredVersions)
val modelToVersions = versionToModel.entries.groupBy({ it.value }, { it.key })

val xjc = configurations.create("xjc")
dependencies {
    xjc("org.glassfish.jaxb:jaxb-xjc:4.0.10")
    xjc("org.glassfish.jaxb:jaxb-runtime:4.0.10")

    api("jakarta.xml.bind:jakarta.xml.bind-api:4.0.6")
    implementation("org.glassfish.jaxb:jaxb-runtime:4.0.10")
    implementation("info.picocli:picocli:4.7.7")
    implementation("com.google.code.gson:gson:2.15.0")
    // Автозаполнение СКД использует ту же модель запроса, что конструктор.
    implementation("org.graalvm.polyglot:polyglot:25.6.5.1")
    runtimeOnly("org.graalvm.js:js-language:25.6.5.1")
    implementation("com.fasterxml.woodstox:woodstox-core:7.3.0")

    // Модель формата EDT читается динамически по .ecore из хранилища схем:
    // генерировать классы не нужно, метамодель приходит вместе со схемами
    implementation("org.eclipse.emf:org.eclipse.emf.ecore:2.44.0")
    implementation("org.eclipse.emf:org.eclipse.emf.ecore.xmi:2.41.0")
    implementation("org.eclipse.emf:org.eclipse.emf.common:2.47.0")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val requiredJavaVersion = 25

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(requiredJavaVersion)
    }
}

// Регистрируем по одной задаче XJC на КАЖДУЮ РАЗЛИЧНУЮ модель (после дедупа).
// bindings.xjb и catalog.xml генерируются из шаблонов в build/generated/xjb/<modelId>.
val xjcTaskNames = mutableListOf<String>()
val xjcOutputDirs = mutableListOf<Provider<Directory>>()

for ((modelId, versions) in modelToVersions) {
    val representativeVersion = versions.first()
    val xsdDir = schemasDir.dir(representativeVersion)
    val output = layout.buildDirectory.dir("generated/sources/xjc-$modelId")
    val genXjbDir = layout.buildDirectory.dir("generated/xjb/$modelId")
    val taskName = "xjc_$modelId"
    xjcTaskNames += taskName
    xjcOutputDirs += output

    tasks.register<JavaExec>(taskName) {
        group = "build"
        description = "Generate JAXB for model $modelId (версии: ${versions.joinToString(", ")})"
        classpath = xjc
        mainClass = "com.sun.tools.xjc.Driver"
        workingDir = xsdDir.asFile
        inputs.dir(xsdDir)
        outputs.dir(output)
        doFirst {
            val out = output.get().asFile
            out.mkdirs()
            val xjbDir = genXjbDir.get().asFile
            xjbDir.mkdirs()
            val namespaces = namespacesIn(xsdDir.asFile)
            val roots = rootsIn(xsdDir.asFile)
            val bindingsFile = File(xjbDir, "bindings.xjb")
            val catalogFile = File(xjbDir, "catalog.xml")
            bindingsFile.writeText(bindingsXml(modelId, namespaces))
            catalogFile.writeText(catalogXml(xsdDir.asFile, namespaces, roots))
            args(
                "-extension",
                "-catalog", catalogFile.absolutePath,
                "-b", bindingsFile.absolutePath,
                "-d", out.absolutePath,
            )
            if (logFormFile in roots) {
                val formBindingsFile = File(xjbDir, "form-bindings.xjb")
                formBindingsFile.writeText(formBindingsXml(xsdDir.asFile))
                args("-b", formBindingsFile.absolutePath)
            }
            args(roots)
        }
    }
    sourceSets["main"].java.srcDir(output)
}

tasks.compileJava {
    dependsOn(xjcTaskNames)
}

application {
    mainClass = "io.github.yellowhammer.designerxml.cli.DesignerXmlCli"
}

// Эталоны (submodule samples-1c-platform) → ресурсы jar для scaffold по golden.
/**
 * Схемы выгрузки конфигуратора самой свежей версии: по ним имя типа из файла EDT
 * получает пространство имён записи конфигуратора.
 */
val prepareDesignerTypeSchemas = tasks.register("prepareDesignerTypeSchemas") {
    val version = discoverVersions().lastOrNull()
    val target = layout.buildDirectory.dir("generated/designer-schemas")
    inputs.dir(schemasDir).withPropertyName("схемы конфигуратора")
    outputs.dir(target)
    doLast {
        val output = target.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        if (version == null) {
            throw GradleException("Схемы конфигуратора не найдены: $schemasDir. Обновите submodule namespace-forest.")
        }
        val schemas = schemasDir.dir(version).asFile
            .listFiles { file: File -> file.isFile && file.name.endsWith(".xsd") }
            ?.sortedBy { it.name }
            ?: emptyList()
        schemas.forEach { it.copyTo(output.resolve(it.name), overwrite = true) }
        output.resolve("index.txt").writeText(schemas.joinToString("\n") { it.name } + "\n")
    }
}

// Эталоны выгрузки платформы: snapshots/<формат>/… в submodule samples-1c-platform
val snapshotsDir = layout.projectDirectory.dir("fixtures/samples-1c-platform/snapshots")

/** Формат канонического набора: самый новый каталог снимков, у которого есть cf-bare-objects. */
fun canonicalGoldenVersion(): String? =
    snapshotsDir.asFile.listFiles { file: File -> file.isDirectory && File(file, "cf-bare-objects").isDirectory }
        ?.map { it.name }
        ?.filter { it.matches(Regex("[0-9]+[.][0-9]+")) }
        ?.maxWithOrNull(compareBy({ it.substringBefore('.').toInt() }, { it.substringAfter('.').toInt() }))

/**
 * Канонический набор эталонов для scaffold: в jar один формат, остальные получаются проекцией
 * (cf/FormatProjection). Плюс то, что проекцией не получить: разрешения мобильного приложения 2.10.
 */
val prepareCanonicalGolden = tasks.register("prepareCanonicalGolden") {
    val version = canonicalGoldenVersion()
    val target = layout.buildDirectory.dir("generated/golden")
    inputs.dir(snapshotsDir).withPropertyName("эталоны")
    outputs.dir(target)
    doLast {
        val output = target.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        if (version == null) {
            throw GradleException("Эталоны не найдены: $snapshotsDir. Обновите submodule samples-1c-platform.")
        }
        val base = snapshotsDir.dir(version).asFile
        fun required(relative: String): File {
            val file = File(base, relative)
            if (!file.exists()) {
                throw GradleException("В эталонах формата $version нет $relative: канонический набор неполон.")
            }
            return file
        }
        val cfe = required("cfe-empty")
        val external = required("external-files/empty")
        // Пустая управляемая форма - форма внешнего отчёта, как её записала платформа
        val forms = "external-files/empty-full-objects/ВнешнийОтчет1/ВнешнийОтчет1/Forms"
        val formDescriptor = required("$forms/Форма.xml")
        val formContent = required("$forms/Форма/Ext/Form.xml")
        File(base, "cf-bare-objects").copyRecursively(output.resolve("cf"))
        cfe.copyRecursively(output.resolve("cfe"))
        external.copyRecursively(output.resolve("ext"))
        formDescriptor.copyTo(output.resolve("form/Форма.xml"))
        formContent.copyTo(output.resolve("form/Форма/Ext/Form.xml"))
        output.resolve("format.txt").writeText("$version\n")

        // 2.10 пишет непустой список разрешений, которого в XSD не вывести: берём блок из эталона 2.10
        val configuration210 = snapshotsDir.file("2.10/cf-bare-objects/Configuration.xml").asFile
        val text = configuration210.readText()
        val opening = text.indexOf("<RequiredMobileApplicationPermissions>")
        val closing = "</RequiredMobileApplicationPermissions>"
        val end = text.indexOf(closing)
        if (opening < 0 || end < 0) {
            throw GradleException("В $configuration210 нет списка RequiredMobileApplicationPermissions.")
        }
        val block = text.substring(text.lastIndexOf('\n', opening) + 1, end + closing.length)
        val rules = output.resolve("rules/2.10")
        rules.mkdirs()
        rules.resolve("RequiredMobileApplicationPermissions.xml").writeText(block)
        output.resolve("index.txt").writeText(resourceIndex(output))
    }
}

/**
 * Перечень файлов каталога для index.txt: каталог ресурсов в jar не перечислить, а scaffold
 * берёт все файлы объекта-прототипа (описание и файлы рядом с ним). Пути относительные, через «/».
 */
fun resourceIndex(directory: File): String =
    directory.walkTopDown()
        .filter { it.isFile }
        .map { it.relativeTo(directory).invariantSeparatorsPath }
        .sorted()
        .joinToString("\n", postfix = "\n")

/**
 * Канонический эталон макета СКД (cf-dcs) формата golden/format.txt: описания макета отчёта и общего
 * макета с их Template.xml. Старые форматы: описания - проекцией (cf/FormatProjection), Template.xml -
 * снятием объявлений пространств имён, которых формат ещё не пишет (cf/DcsSettingsNamespaces).
 * Владелец и конфигурация в набор не входят: у пользователя они свои.
 */
val prepareCanonicalDcs = tasks.register("prepareCanonicalDcs") {
    val version = canonicalGoldenVersion()
    val target = layout.buildDirectory.dir("generated/golden-dcs")
    inputs.dir(snapshotsDir).withPropertyName("эталоны")
    outputs.dir(target)
    doLast {
        val output = target.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        if (version == null) {
            throw GradleException("Эталоны не найдены: $snapshotsDir. Обновите submodule samples-1c-platform.")
        }
        val base = snapshotsDir.dir("$version/cf-dcs").asFile
        for (relative in listOf("Reports/Отчет1/Templates", "CommonTemplates")) {
            val source = File(base, relative)
            if (!source.isDirectory) {
                throw GradleException("В эталонах формата $version нет cf-dcs/$relative: канонический набор неполон.")
            }
            source.copyRecursively(output.resolve(relative))
        }
    }
}

/** Перечень эталонов, записанных 1С:EDT: edt-golden/index.txt. */
val indexEdtGolden = tasks.register("indexEdtGolden") {
    val source = layout.projectDirectory.dir("src/main/resources/edt-golden")
    val target = layout.buildDirectory.dir("generated/edt-golden-index")
    inputs.dir(source).withPropertyName("эталоны EDT")
    outputs.dir(target)
    doLast {
        val output = target.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        output.resolve("index.txt").writeText(resourceIndex(source.asFile))
    }
}

/**
 * Эталоны дочерних узлов (реквизит, табличная часть, команда…) канонического формата: объекты-владельцы
 * из cf-object-nodes, по файлу на вид владельца - golden/nodes/<Вид>.xml (cf/GoldenNodes).
 */
val prepareCanonicalNodes = tasks.register("prepareCanonicalNodes") {
    val version = canonicalGoldenVersion()
    val target = layout.buildDirectory.dir("generated/golden-nodes")
    inputs.dir(snapshotsDir).withPropertyName("эталоны")
    outputs.dir(target)
    doLast {
        val output = target.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        if (version == null) {
            throw GradleException("Эталоны не найдены: $snapshotsDir. Обновите submodule samples-1c-platform.")
        }
        val nodes = snapshotsDir.dir("$version/cf-object-nodes").asFile
        if (!nodes.isDirectory) {
            throw GradleException("В эталонах формата $version нет cf-object-nodes: канонический набор неполон.")
        }
        val kindOf = Regex("<MetaDataObject\\b[^>]*>\\s*<(\\w+)\\b")
        nodes.walkTopDown().filter { it.isFile && it.name.endsWith(".xml") }.sortedBy { it.path }.forEach { file ->
            val kind = kindOf.find(file.readText())?.groupValues?.get(1)
                ?: throw GradleException("$file: не объект метаданных")
            val copy = output.resolve("$kind.xml")
            if (copy.exists()) {
                throw GradleException("В $nodes два владельца вида $kind")
            }
            file.copyTo(copy)
        }
    }
}

tasks.named<Copy>("processResources") {
    // Метамодель EDT: edt-schemas/<файлы схем>
    from(prepareEdtSchemas) {
        into("edt-schemas")
    }
    // Схемы конфигуратора: designer-schemas/<файлы схем>
    from(prepareDesignerTypeSchemas) {
        into("designer-schemas")
    }
    // Строгая проверка СКД использует XSD той версии, в которой выгружен макет.
    from(schemasDir) {
        include("*/v8.1c.ru-8.1-data-composition-system-*.xsd")
        include("*/v8.1c.ru-8.1-data-core.xsd", "*/v8.1c.ru-8.1-data-ui.xsd")
        include("*/v8.1c.ru-8.1-data-enterprise.xsd", "*/v8.1c.ru-8.2-data-spreadsheet.xsd")
        into("dcs-schemas")
    }
    // Канонический набор: golden/{cf,cfe,ext,form}/…, golden/format.txt, golden/rules/…, golden/index.txt
    from(prepareCanonicalGolden) {
        into("golden")
    }
    // Канонический эталон макета СКД: golden/dcs/… (формат - golden/format.txt)
    from(prepareCanonicalDcs) {
        into("golden/dcs")
    }
    // Перечень эталонов EDT: edt-golden/index.txt
    from(indexEdtGolden) {
        into("edt-golden")
    }
    // Эталоны дочерних узлов: golden/nodes/<вид владельца>.xml
    from(prepareCanonicalNodes) {
        into("golden/nodes")
    }
}

val runtimeManifest = mapOf(
    "Main-Class" to application.mainClass.get(),
    "Implementation-Title" to "md-sparrow",
    // версию CLI берёт отсюда: иначе её пришлось бы дублировать в коде и она бы отставала
    "Implementation-Version" to project.version,
    "X-Required-Java-Version" to requiredJavaVersion.toString(),
)

tasks.jar {
    archiveBaseName.set("md-sparrow")
    manifest {
        attributes.putAll(runtimeManifest)
    }
}

tasks.shadowJar {
    archiveClassifier.set("all")
    archiveBaseName.set("md-sparrow")
    // FAIL для всех прочих конфликтов; INCLUDE нужен только для ServiceLoader.
    duplicatesStrategy = DuplicatesStrategy.FAIL
    filesMatching("META-INF/services/**") {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }
    mergeServiceFiles()
    // Исключаем метаданные зависимостей с конфликтующими ZIP entry names.
    exclude(
        "META-INF/LICENSE", "META-INF/LICENSE.*",
        "META-INF/LICENCE", "META-INF/LICENCE.*",
        "META-INF/NOTICE", "META-INF/NOTICE.*",
        "META-INF/COPYRIGHT", "META-INF/COPYRIGHT.*",
        "LICENSE", "LICENSE.*", "LICENCE", "LICENCE.*",
        "NOTICE", "NOTICE.*", "COPYRIGHT", "COPYRIGHT.*",
        "plugin.xml", "plugin.properties", "about.*",
        "about_files/**", "modeling32.png",
    )
    failOnDuplicateEntries = true
    manifest {
        attributes.putAll(runtimeManifest)
    }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("xsd.root", project.file(xsdRootPath).absolutePath)
    systemProperty(
        "fixtures.ssl31.root",
        layout.projectDirectory.dir("fixtures/ssl31").asFile.absolutePath,
    )
    // Та же конфигурация в формате EDT: сверка поведения на двух раскладках
    systemProperty(
        "fixtures.ssl31edt.root",
        layout.projectDirectory.dir("fixtures/ssl31-edt").asFile.absolutePath,
    )
    systemProperty(
        "samples.root",
        layout.projectDirectory.dir("fixtures/samples-1c-platform").asFile.absolutePath,
    )
    // Тесты сверяют результат с эталонами, схемами и фикстурами: их смена должна перезапускать тесты, а
    // не отдавать прошлый результат. ssl31 и ssl31-edt не объявлены: они большие (по 270 МБ), хешировать
    // их на каждой сборке дорого; после обновления этих submodule нужен ./gradlew test --rerun.
    inputs.dir(snapshotsDir).withPropertyName("эталоны samples-1c-platform")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(xsdRootPath).withPropertyName("схемы namespace-forest")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("fixtures/unsupported-extension").withPropertyName("расширение чужого формата")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // Расширение чужого формата рядом с читаемыми: только Configuration.xml
    systemProperty(
        "fixtures.unsupportedExtension.root",
        layout.projectDirectory.dir("fixtures/unsupported-extension").asFile.absolutePath,
    )
}

tasks.withType<JavaCompile>().configureEach {
    options.release = requiredJavaVersion
    options.encoding = "UTF-8"
    // Компиляция ~24k сгенерированных JAXB-классов: отдельный процесс с своей памятью.
    options.isFork = true
    options.forkOptions.memoryMaximumSize = "2g"
}

// HTML API-документация: ./gradlew javadoc → build/docs/javadoc/index.html
tasks.withType<Javadoc>().configureEach {
    dependsOn(xjcTaskNames)
    options.encoding = "UTF-8"
    // Явно отрезаем сгенерированный JAXB (exclude на задаче не всегда отсекает все roots).
    source = sourceSets["main"].java.matching {
        exclude("**/designerxml/jaxb/**")
    }
}

// Заголовок лицензии: полный текст license/HEADER.txt в комментарии /* … */ в начале файла.
// Нужен только исходникам, написанным руками: классы xjc из build/generated не проверяем.
val licenseHeaderFile = layout.projectDirectory.file("license/HEADER.txt")
val licenseHeaderValues = mapOf(
    "project" to "md-sparrow",
    "year" to "2026",
    "name" to "Ivan Karlo <i.karlo@outlook.com>",
)
val licensedSources = fileTree("src/main/java").plus(fileTree("src/test/java")).matching { include("**/*.java") }

/** Шапка из license/HEADER.txt с подставленными `${…}`, строки через `\n`. */
fun licenseHeader(): String {
    var text = licenseHeaderFile.asFile.readText()
    licenseHeaderValues.forEach { (key, value) -> text = text.replace("\${$key}", value) }
    Regex("""\$\{[^}]*}""").find(text)?.let { throw GradleException("license/HEADER.txt: нет значения для ${it.value}") }
    return text.trimEnd().lines().joinToString("\n", "/*\n", "\n */") { line -> if (line.isBlank()) " *" else " * $line" }
}

/** Начинается ли исходник с шапки [header]; переводы строк в файле любые. */
fun hasLicenseHeader(text: String, header: String): Boolean =
    text.replace("\r\n", "\n").startsWith(header + "\n")

// Комментарий в начале файла: блочный (Javadoc не берём - в package-info он свой) или строки // подряд
val leadingComment = Regex("""^(?:/\*(?!\*)[\s\S]*?\*/|(?://[^\n]*(?:\n|$))+)""")

/**
 * Исходник с шапкой [header]. Прежние шапки лицензии в начале файла (комментарии с Copyright
 * или SPDX-License-Identifier) заменяются, остальное остаётся как было, с переводами строк файла.
 */
fun withLicenseHeader(text: String, header: String): String {
    val eol = if ("\r\n" in text) "\r\n" else "\n"
    var body = text.trimStart()
    while (true) {
        val comment = leadingComment.find(body)?.value ?: break
        if (!Regex("copyright|spdx-license-identifier", RegexOption.IGNORE_CASE).containsMatchIn(comment)) {
            break
        }
        body = body.substring(comment.length).trimStart()
    }
    return header.replace("\n", eol) + eol + body
}

val license = tasks.register("license") {
    group = "license"
    description = "Проверяет, что у исходников src/main/java и src/test/java стоит заголовок license/HEADER.txt."
    val root = layout.projectDirectory.asFile
    inputs.file(licenseHeaderFile)
    inputs.property("values", licenseHeaderValues)
    inputs.files(licensedSources)
    doLast {
        val header = licenseHeader()
        val missing = licensedSources.files.filter { !hasLicenseHeader(it.readText(), header) }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Заголовок лицензии не совпадает с license/HEADER.txt:\n" +
                    missing.sorted().joinToString("\n") { "  " + it.relativeTo(root).invariantSeparatorsPath } +
                    "\nРасставить: ./gradlew licenseFormat",
            )
        }
    }
}

tasks.register("licenseFormat") {
    group = "license"
    description = "Ставит заголовок license/HEADER.txt исходникам src/main/java и src/test/java, где его нет или он устарел."
    val root = layout.projectDirectory.asFile
    doLast {
        val header = licenseHeader()
        licensedSources.files.sorted().forEach { file ->
            val text = file.readText()
            if (!hasLicenseHeader(text, header)) {
                file.writeText(withLicenseHeader(text, header))
                logger.lifecycle("Заголовок лицензии: ${file.relativeTo(root).invariantSeparatorsPath}")
            }
        }
    }
}

tasks.check {
    dependsOn(license)
}
