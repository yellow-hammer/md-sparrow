---
description: "Gradle, XJC, bindings и generated sources в md-sparrow"
paths: ["**/*.gradle.kts", "**/gradle.properties"]
---

# Gradle и XJC

## Корень XSD

- Свойство **`xsd.root`** (по умолчанию каталог submodule `resources/namespace-forest`). Переопределение: `./gradlew … -Pxsd.root=/абсолютный/путь`.
- Версии форматов **автоматически** обнаруживаются по каталогам `resources/namespace-forest/schemas/designer/*`, в которых есть `v8.1c.ru-8.3-MDClasses.xsd`; идентичные наборы схем дедуплицируются в одну XJC-модель.
- Метамодель EDT: `resources/namespace-forest/schemas/edt/<YYYY.N>/{ecore,xcore}`. Сборка берёт только самую свежую версию и только `ecore`.

## Bindings

- `bindings.xjb` и `catalog.xml` (OASIS) для XJC **генерируются в сборке** в `build/generated/xjb/<modelId>` (см. `bindingsXml()` / `catalogXml()` в `build.gradle.kts`). Вручную их хранить и править не нужно.
- Карта import'ов для валидатора строится в памяти (`XmlValidator.buildSchemaUriMap`) — отдельный `catalog.xml` не требуется.

## Generated code

- Каталог **`build/generated/sources/xjc-*/`** и классы в пакетах `io.github.yellowhammer.designerxml.jaxb.v2_*` — **не редактировать вручную**; правки через XSD/bindings и пересборку XJC.

## Задачи

- На каждую различную модель регистрируется задача **`xjc_<modelId>`** (например `xjc_v2_20`); `compileJava` зависит от них всех.
- Новая версия набора схем: добавить каталог `schemas/designer/<версия>/` в submodule `resources/namespace-forest` и константу в **`SchemaVersion`** — bindings/catalog и XJC-задача появятся сами.
- Новая версия EDT: каталог `schemas/edt/<YYYY.N>/` в submodule; код не меняется.
- **`prepareEdtSchemas`** → `build/generated/edt-schemas`, в jar `edt-schemas/`: замыкание по ссылкам между схемами от корней `g5.1c.ru.v8.dt.metadata.mdclass.ecore`, `g5.1c.ru.v8.dt.metadata.mdclass.extension.ecore`, `g5.1c.ru.v8.dt.form.ecore`, `g5.1c.ru.v8.dt.distribution.model.ecore`, плюс `index.txt` и `version.txt`. Читает `EdtModel`.
- **`prepareDesignerTypeSchemas`** → `build/generated/designer-schemas`, в jar `designer-schemas/`: все `*.xsd` самой свежей `schemas/designer/<версия>` и `index.txt`. Читает `DesignerTypeSchemas`.
- Свойства для тестов задаются в `tasks.test`. См. [тестовые данные](../../../CONTRIBUTING.md#тестовые-данные).
