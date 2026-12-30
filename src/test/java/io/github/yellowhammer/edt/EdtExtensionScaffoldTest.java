/*
 * This file is a part of md-sparrow.
 *
 * Copyright (c) 2026
 * Ivan Karlo <i.karlo@outlook.com> and contributors
 *
 * SPDX-License-Identifier: LGPL-3.0-or-later
 *
 * md-sparrow is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3.0 of the License, or (at your option) any later version.
 *
 * md-sparrow is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with md-sparrow.
 */
package io.github.yellowhammer.edt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.yellowhammer.designerxml.cf.EmptyCfeScaffold.Purpose;
import io.github.yellowhammer.designerxml.cf.MdObjectAddType;
import io.github.yellowhammer.designerxml.cf.ObjectPropertyInheritance;

/**
 * Расширение проекта EDT и заимствование в него.
 *
 * Эталон записала сама 1С:EDT: пустое расширение конфигуратора с тремя
 * заимствованными объектами она превратила в проект, и здесь тот же проект
 * должен получиться из заготовки и заимствования.
 */
class EdtExtensionScaffoldTest {

  private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";

  private static EdtModel model;
  private static Path fixture;

  @TempDir
  Path workDir;

  @BeforeAll
  static void locate() throws Exception {
    model = EdtModel.bundled();
    fixture = Path.of("src", "test", "resources", "edt-extension").toAbsolutePath();
    assertThat(fixture.resolve("Основа.Надстройка")).isDirectory();
  }

  private Path base() throws IOException {
    Path base = workDir.resolve("Основа");
    copy(fixture.resolve("Основа"), base);
    return base;
  }

  static void copy(Path from, Path to) throws IOException {
    try (Stream<Path> files = Files.walk(from)) {
      for (Path file : files.toList()) {
        Path target = to.resolve(from.relativize(file).toString());
        if (Files.isDirectory(file)) {
          Files.createDirectories(target);
        } else {
          Files.createDirectories(target.getParent());
          Files.copy(file, target);
        }
      }
    }
  }

  private static String withoutUuids(Path file) throws IOException {
    return Files.readString(file, StandardCharsets.UTF_8).replaceAll(UUID, "uuid");
  }

  @Test
  void новыйСправочникРасширенияПолучаетПрефиксИПустыеПредставления() throws Exception {
    Path configuration = base().resolve("src/Configuration/Configuration.mdo");
    Path extension = workDir.resolve("Основа.Надстройка");
    EdtExtensionScaffold.create(configuration, extension, "Надстройка", "Надстройка", "нс_", Purpose.CUSTOMIZATION, model);
    Path cfg = extension.resolve("src/Configuration/Configuration.mdo");
    String name = EdtObjectScaffold.addWithNextAvailableName(cfg, model, MdObjectAddType.CATALOG, null, true);
    assertThat(name).isEqualTo("нс_Справочник1");
    Path file = extension.resolve("src/Catalogs/" + name + "/" + name + ".mdo");
    assertThat(EdtObjectReader.read(file).property("name")).isEqualTo(name);
    assertThat(Files.readString(file)).doesNotContain("<synonym>", "<objectPresentation>", "<extendedObjectPresentation>",
        "<listPresentation>", "<extendedListPresentation>", "<explanation>");
    assertThat(EdtObjectScaffold.addWithNextAvailableName(cfg, model, MdObjectAddType.CATALOG))
        .isEqualTo("нс_Справочник2");
  }

  @Test
  void сбросСинонимаВосстанавливаетБайтыЗаимствованногоОбъекта() throws Exception {
    Path base = base();
    Path configuration = base.resolve("src/Configuration/Configuration.mdo");
    Path extension = workDir.resolve("Основа.Надстройка");
    EdtExtensionScaffold.create(configuration, extension, "Надстройка", "Надстройка", "нс_", Purpose.CUSTOMIZATION, model);
    Path original = base.resolve("src/Catalogs/Товары/Товары.mdo");
    byte[] originalBytes = Files.readAllBytes(original);
    assertThatThrownBy(() -> EdtBorrow.borrowObject(original, configuration, model))
        .isInstanceOf(IllegalArgumentException.class);
    Path adopted = EdtBorrow.borrowObject(original, extension.resolve("src/Configuration/Configuration.mdo"), model);
    String originalId = EdtObjectReader.read(original).attributes().get("uuid");
    var node = EdtObjectReader.read(adopted);
    assertThat(node.attributes()).containsEntry("extendedConfigurationObject", originalId);
    assertThat(node.attributes().get("uuid")).isNotEqualTo(originalId);
    assertThat(node.list("extension").getFirst().property("extendedConfigurationObject")).isEqualTo("Checked");
    byte[] before = Files.readAllBytes(adopted);
    var dto = EdtObjectProperties.readDto(adopted, model);
    dto.synonym = dto.internalName + " в расширении";
    EdtObjectWriter.writeDto(adopted, dto, model);
    var resets = ObjectPropertyInheritance.read(adopted, configuration, null).resettable();
    assertThat(resets).containsOnlyKeys("synonym");
    ObjectPropertyInheritance.reset(adopted, null, resets);
    assertThatThrownBy(() -> ObjectPropertyInheritance.reset(adopted, null, resets))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readAllBytes(adopted)).isEqualTo(before);
    assertThat(Files.readAllBytes(original)).isEqualTo(originalBytes);
    Files.writeString(adopted, Files.readString(adopted).replace(originalId, node.attributes().get("uuid")));
    assertThat(ObjectPropertyInheritance.read(adopted, configuration, null)).isNull();
  }

  @Test
  void заимствованиеНеКопируетсяИНеПереименовывается() throws Exception {
    Path base = base();
    Path extension = workDir.resolve("Основа.Надстройка");
    EdtExtensionScaffold.create(base.resolve("src/Configuration/Configuration.mdo"), extension,
        "Надстройка", "Надстройка", "нс_", Purpose.CUSTOMIZATION, model);
    Path configuration = extension.resolve("src/Configuration/Configuration.mdo");
    byte[] original = Files.readAllBytes(configuration);
    Path file = EdtBorrow.borrowObject(base.resolve("src/Catalogs/Товары/Товары.mdo"), configuration, model);
    var object = EdtObjectReader.read(file);
    byte[] borrowed = Files.readAllBytes(configuration);
    String next = object.name() + "2";
    assertThatThrownBy(() -> EdtObjectMutations.duplicate(configuration, file, object.kind(), object.name(), next))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThatThrownBy(() -> EdtObjectMutations.rename(configuration, file, object.kind(), object.name(), next))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThat(Files.readAllBytes(configuration)).isEqualTo(borrowed);
    assertThat(file.getParent().resolveSibling(next)).doesNotExist();
    EdtObjectMutations.delete(configuration, file, object.kind(), object.name());
    assertThat(file).doesNotExist();
    assertThat(Files.readAllBytes(configuration)).isEqualTo(original);
  }

  @Test
  void заимствованиеФормыСоздаётДвеКопииБезПривязок() throws Exception {
    Path fixtures = Path.of(System.getProperty("fixtures.ssl31edt.root"));
    Path src = fixtures.resolve("ssl31/src");
    Path target = workDir.resolve("ssl31._ДемоПустоеРасширение/src");
    Path configuration = target.resolve("Configuration/Configuration.mdo");
    Files.createDirectories(configuration.getParent());
    Files.copy(fixtures.resolve("ssl31._ДемоПустоеРасширение/src/Configuration/Configuration.mdo"), configuration);
    Path document = src.resolve("Documents/_ДемоЗаказПокупателя/_ДемоЗаказПокупателя.mdo");
    Path common = EdtBorrow.borrowObject(src.resolve("CommonForms/_ДемоПримечание/_ДемоПримечание.mdo"),
        configuration, model);
    Path owner = EdtBorrow.borrowObject(document, configuration, model, "ФормаДокумента");
    byte[] registered = Files.readAllBytes(configuration);
    EdtBorrow.borrowObject(document, configuration, model, "ФормаСписка");
    assertThat(Files.readAllBytes(configuration)).isEqualTo(registered);
    assertThat(Files.readString(owner.getParent().resolve("Forms/ФормаСписка/Form.form")))
      .doesNotContain("Список.DefaultPicture");
    assertThat(EdtObjectReader.read(owner).list("forms")).hasSize(2);
    assertThat(Files.readString(owner)).contains("mdclassExtension:BasicFormExtension",
        "extendedConfigurationObject=\"4dd0d3d6-6edd-4571-a181-6320b2cf459a\"");
    for (Path descriptor : List.of(owner, common)) {
      assertThat(Files.readString(descriptor)).contains("<form>Extended</form>");
    }
    for (Path dir : List.of(common.getParent(), owner.getParent().resolve("Forms/ФормаДокумента"))) {
      String body = Files.readString(dir.resolve("Form.form"));
      assertThat(body).isEqualTo(Files.readString(dir.resolve("BaseForm/Form.form")))
          .contains("<items ").doesNotContain("<dataPath ", "<handlers>", "<commandName>", "<attributes>");
      assertThat(dir.resolve("Module.bsl")).doesNotExist();
    }
    byte[] before = Files.readAllBytes(owner);
    assertThatThrownBy(() -> EdtBorrow.borrowObject(document, configuration, model, "ФормаДокумента"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readAllBytes(owner)).isEqualTo(before);
  }

  @Test
  void переноситКартинкуСтрокНоНеКомандыТаблицыИМодуль() throws Exception {
    Path fixtures = Path.of(System.getProperty("fixtures.ssl31edt.root"));
    Path source = fixtures.resolve("ssl31/src/DataProcessors/ВыгрузкаЗагрузкаДанныхXML/ВыгрузкаЗагрузкаДанныхXML.mdo");
    Path configuration = workDir.resolve("ssl31._ДемоПустоеРасширение/src/Configuration/Configuration.mdo");
    Files.createDirectories(configuration.getParent());
    Files.copy(fixtures.resolve("ssl31._ДемоПустоеРасширение/src/Configuration/Configuration.mdo"), configuration);
    Path owner = EdtBorrow.borrowObject(source, configuration, model, "Форма");
    String picture = "Forms/Форма/Items/ДеревоМетаданных/RowsPicture.png";
    assertThat(owner.resolveSibling(picture)).hasSameBinaryContentAs(source.resolveSibling(picture));
    assertThat(Files.readString(owner.resolveSibling("Forms/Форма/Form.form"))).doesNotContain("<excludedCommands>");
    assertThat(owner.resolveSibling("Forms/Форма/Module.bsl")).doesNotExist();
  }

  @Test
  void заимствованиеНеОставляетЛишнихПространствИмён() throws Exception {
    Path src = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31/src");
    Path directory = src.resolve("InformationRegisters/ХранилищеФайлов");
    Path configuration = workDir.resolve("ssl31._ДемоПустоеРасширение/src/Configuration/Configuration.mdo");
    Files.createDirectories(configuration.getParent());
    Path original = src.getParent().getParent().resolve("ssl31._ДемоПустоеРасширение/src/Configuration/Configuration.mdo");
    Files.copy(original, configuration);
    Path owner = EdtBorrow.borrowObject(directory.resolve("ХранилищеФайлов.mdo"), configuration, model, "ФормаСписка");
    String form = "Forms/ФормаСписка/Form.form";
    assertThat(Files.readString(directory.resolve(form))).contains("xmlns:schema=");
    assertThat(Files.readString(owner.resolveSibling(form))).contains("xmlns:core=").doesNotContain("xmlns:schema=");
    Path chart = EdtBorrow.borrowObject(src.resolve("ChartsOfCharacteristicTypes/_ДемоВидыСубконто/_ДемоВидыСубконто.mdo"),
        configuration, model, "ФормаЭлемента");
    assertThat(Files.readString(chart)).contains("<typeExtension/>");
    Path plan = EdtBorrow.borrowObject(src.resolve("ExchangePlans/_ДемоАвтономнаяРабота/_ДемоАвтономнаяРабота.mdo"),
        configuration, model);
    assertThat(Files.readString(plan)).containsSubsequence("uuid=", "extendedConfigurationObject=", "thisNode=");
  }

  private static void setMapping(Path configuration, boolean enabled) throws IOException {
    String key = "keepMappingToExtendedConfigurationObjectsByIDs";
    Files.writeString(configuration, Files.readString(configuration)
        .replace("<" + key + ">" + !enabled + "</" + key + ">", "<" + key + ">" + enabled + "</" + key + ">"));
  }

  @Test
  void расширениеСЗаимствованнымиОбъектамиСовпадаетСЗаписьюEDT() throws Exception {
    Path base = base();
    Path baseConfiguration = base.resolve("src/Configuration/Configuration.mdo");
    Path extension = workDir.resolve("Основа.Надстройка");

    EdtExtensionScaffold.create(baseConfiguration, extension, "Надстройка", "Надстройка", "нс_", Purpose.CUSTOMIZATION, model);
    Path extensionConfiguration = extension.resolve("src/Configuration/Configuration.mdo");
    // Объекты эталона привязаны только по имени. Восстанавливаем настройку перед сверкой описания.
    setMapping(extensionConfiguration, false);
    // Порядок заимствования не совпадает с порядком состава: ссылки встают по схеме
    for (String object : List.of("Documents/Заказ/Заказ.mdo", "Catalogs/Товары/Товары.mdo",
        "CommonModules/ОбщийМодуль/ОбщийМодуль.mdo")) {
      EdtBorrow.borrowObject(base.resolve("src").resolve(object), extensionConfiguration, model);
    }

    setMapping(extensionConfiguration, true);
    Path written = fixture.resolve("Основа.Надстройка");
    assertThat(extension.resolve("src/Roles")).doesNotExist();
    try (Stream<Path> files = Files.walk(written)) {
      for (Path expected : files.filter(Files::isRegularFile).toList()) {
        String relative = written.relativize(expected).toString();
        Path actual = extension.resolve(relative);
        assertThat(actual).as(relative).exists();
        assertThat(withoutUuids(actual)).as(relative).isEqualTo(withoutUuids(expected));
      }
    }
    // У заимствованного объекта свои идентификаторы, не идентификаторы оригинала
    String adopted = Files.readString(extension.resolve("src/Catalogs/Товары/Товары.mdo"), StandardCharsets.UTF_8);
    java.util.regex.Matcher original = java.util.regex.Pattern.compile(UUID)
        .matcher(Files.readString(base.resolve("src/Catalogs/Товары/Товары.mdo"), StandardCharsets.UTF_8));
    while (original.find()) {
      assertThat(adopted).doesNotContain(original.group());
    }
  }

  /**
   * План обмена заимствуется со своими идентификаторами корня, порождаемых типов и своим
   * {@code thisNode}: эталон - заимствованный план обмена, который записала 1С:EDT. Повтор
   * заимствования в копию того же проекта даёт тот же файл.
   */
  @Test
  void планОбменаЗаимствуетсяСоСвоимЭтимУзлом() throws Exception {
    Path source = Path.of("src", "test", "resources", "edt-borrow-exchange-plan").toAbsolutePath();
    List<String> written = new java.util.ArrayList<>();
    for (String copy : List.of("первая", "вторая")) {
      Path root = workDir.resolve(copy);
      copy(source, root);
      Path original = root.resolve("Основа/src/ExchangePlans/ПланОбмена1/ПланОбмена1.mdo");

      Path configuration = root.resolve("Основа.Надстройка/src/Configuration/Configuration.mdo");
      setMapping(configuration, false);
      Path adopted = EdtBorrow.borrowObject(original, configuration, model);

      assertThat(withoutUuids(adopted))
          .isEqualTo(withoutUuids(root.resolve("ожидаемое/ExchangePlans/ПланОбмена1/ПланОбмена1.mdo")));
      String text = Files.readString(adopted, StandardCharsets.UTF_8);
      // Корень, «этот узел» и десять идентификаторов порождаемых типов - все разные
      assertThat(objectIds(text)).hasSize(12);
      for (String uuid : objectIds(Files.readString(original, StandardCharsets.UTF_8))) {
        assertThat(text).doesNotContain(uuid);
      }
      written.add(text);
    }
    assertThat(written.get(1)).isEqualTo(written.get(0));
  }

  @Test
  void идентификаторыРасширенияСвои() throws Exception {
    Path base = base();
    Path baseConfiguration = base.resolve("src/Configuration/Configuration.mdo");
    Path first = workDir.resolve("Основа.Первое");
    Path second = workDir.resolve("Основа.Второе");

    EdtExtensionScaffold.create(baseConfiguration, first, "Первое", "", "", Purpose.PATCH, model);
    EdtExtensionScaffold.create(baseConfiguration, second, "Второе", "Второе расширение", "вт_", Purpose.CUSTOMIZATION, model);

    String one = Files.readString(first.resolve("src/Configuration/Configuration.mdo"), StandardCharsets.UTF_8);
    String two = Files.readString(second.resolve("src/Configuration/Configuration.mdo"), StandardCharsets.UTF_8);
    assertThat(one).contains("<name>Первое</name>", "<value>Первое</value>",
        "<configurationExtensionPurpose>Patch</configurationExtensionPurpose>");
    assertThat(one).doesNotContain("<namePrefix>");
    assertThat(two).contains("<namePrefix>вт_</namePrefix>", "<value>Второе расширение</value>");
    for (String uuid : objectIds(one)) {
      assertThat(two).doesNotContain(uuid);
    }
    assertThat(Files.readString(first.resolve(".project"), StandardCharsets.UTF_8)).contains("<name>Основа.Первое</name>");
  }

  @Test
  void идентификаторыКлассовКакУРасширенийEDT() throws Exception {
    Path base = base();
    Path extension = workDir.resolve("Основа.Надстройка");

    EdtExtensionScaffold.create(base.resolve("src/Configuration/Configuration.mdo"), extension,
        "Надстройка", null, null, Purpose.CUSTOMIZATION, model);

    // Номера классов хранимых данных у всех расширений одни: так их пишет 1С:EDT в
    // настоящих проектах, и с другими платформа расширение не загружает
    String written = Files.readString(extension.resolve("src/Configuration/Configuration.mdo"), StandardCharsets.UTF_8);
    Path real = Path.of(System.getProperty("fixtures.ssl31edt.root"),
        "ssl31._ДемоРасширение", "src", "Configuration", "Configuration.mdo");
    assertThat(classIds(written))
        .hasSize(7)
        .isEqualTo(classIds(Files.readString(real, StandardCharsets.UTF_8)));
    for (String uuid : objectIds(EdtObjectScaffold.golden("Extension/Основа.Пустое/src/Configuration/Configuration.mdo"))) {
      assertThat(written).doesNotContain(uuid);
    }
  }

  /** Идентификаторы классов платформы в {@code classId} по порядку файла. */
  static List<String> classIds(String text) {
    List<String> found = new java.util.ArrayList<>();
    java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("classId=\"(" + UUID + ")\"").matcher(text);
    while (matcher.find()) {
      found.add(matcher.group(1));
    }
    return found;
  }

  /** Все идентификаторы текста, кроме идентификаторов классов. */
  static java.util.Set<String> objectIds(String text) {
    java.util.Set<String> found = new java.util.LinkedHashSet<>();
    java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(UUID).matcher(text);
    while (matcher.find()) {
      found.add(matcher.group());
    }
    found.removeAll(classIds(text));
    return found;
  }

  /**
   * Расширяемый проект с заданными переводами строк.
   *
   * @param directory каталог, в котором встаёт проект «Основа»
   * @param eol переводы строк описания конфигурации
   * @return описание конфигурации
   */
  static Path baseWithEol(Path directory, String eol) throws IOException {
    Path base = directory.resolve("Основа");
    copy(Path.of("src", "test", "resources", "edt-extension", "Основа").toAbsolutePath(), base);
    Path configuration = base.resolve("src/Configuration/Configuration.mdo");
    Files.writeString(configuration,
        Files.readString(configuration, StandardCharsets.UTF_8).replace("\r\n", "\n").replace("\n", eol),
        StandardCharsets.UTF_8);
    return configuration;
  }

  /** Все файлы каталога - с одними и теми же переводами строк. */
  static void assertEol(Path directory, String eol) throws IOException {
    try (Stream<Path> files = Files.walk(directory)) {
      for (Path file : files.filter(Files::isRegularFile).toList()) {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertThat(text).as(file + " " + eol.length()).contains(eol);
        assertThat(text.replace(eol, "")).as(file + " " + eol.length()).doesNotContain("\n", "\r");
      }
    }
  }

  /**
   * Расширение лежит рядом с расширяемым проектом и получает заимствованные
   * объекты из него, поэтому переводы строк у него те же, а не эталона в сборке.
   */
  @Test
  void расширениеСПереводамиСтрокРасширяемогоПроекта() throws Exception {
    for (String eol : List.of("\r\n", "\n")) {
      Path directory = workDir.resolve("eol" + eol.length());
      Path baseConfiguration = baseWithEol(directory, eol);
      Path extension = directory.resolve("Основа.Надстройка");

      EdtExtensionScaffold.create(baseConfiguration, extension, "Надстройка", null, null, Purpose.CUSTOMIZATION, model);

      assertEol(extension, eol);
    }
  }

  @Test
  void повторноеЗаимствованиеИЗанятыйКаталогОтклоняются() throws Exception {
    Path base = base();
    Path baseConfiguration = base.resolve("src/Configuration/Configuration.mdo");
    Path extension = workDir.resolve("Основа.Надстройка");
    EdtExtensionScaffold.create(baseConfiguration, extension, "Надстройка", null, null, Purpose.CUSTOMIZATION, model);
    Path extensionConfiguration = extension.resolve("src/Configuration/Configuration.mdo");
    Path catalog = base.resolve("src/Catalogs/Товары/Товары.mdo");
    EdtBorrow.borrowObject(catalog, extensionConfiguration, model);

    assertThatThrownBy(() -> EdtBorrow.borrowObject(catalog, extensionConfiguration, model))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("уже заимствован");
    assertThatThrownBy(() -> EdtExtensionScaffold.create(
        baseConfiguration, extension, "Надстройка", null, null, Purpose.CUSTOMIZATION, model))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("уже есть");
  }
}
