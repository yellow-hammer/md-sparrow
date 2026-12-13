# md-sparrow

Библиотека Java и CLI для работы с выгрузками Designer XML и проектами 1С:EDT. Основной пакет — `io.github.yellowhammer.designerxml`.

## Изменения контракта и CLI

- Меняй контракт вместе с документацией. Добавляй поддержку старых имён параметров CLI, дубли методов и ветки для старых версий только по явному запросу или для соблюдения гарантий стабильного выпуска.
- В [DesignerXmlCli](src/main/java/io/github/yellowhammer/designerxml/cli/DesignerXmlCli.java) (picocli) кратко опиши назначение команды, опций и параметров. Состав выгрузки и отличия от конфигуратора документируй в [docs/cf-layout.md](docs/cf-layout.md). Избегай перечней файлов и последовательностей шагов в `--help`. Подробности публичного API уместны в Javadoc.
- Для интеграций используй [каналы CLI](CONTRIBUTING.md#новые-операции-cli). При изменении операции проверь JSON и соответствующий вызов в 1CPT.
- Пиши комментарии и пользовательские сообщения по-русски там, где это принято в коде. Не повторяй имя продукта в каждом комментарии. Оформляй коммиты по [Conventional Commits](https://www.conventionalcommits.org/), с описанием на русском.

## Схемы и метаданные

- Схемы и их историю смотри в [namespace-forest](https://github.com/yellow-hammer/namespace-forest) (`resources/namespace-forest`). Не копируй схемы в md-sparrow. Gradle обнаруживает форматы в `schemas/designer`, генерирует `bindings.xjb`, `catalog.xml` и классы JAXB через XJC. Поддерживаемые версии перечислены в [SchemaVersion](src/main/java/io/github/yellowhammer/designerxml/SchemaVersion.java). Для EDT используется новейшая метамодель `schemas/edt/<YYYY.N>/ecore`.
- `DesignerXml` читает и пишет `MetaDataObject` через `read`, `write`, `unmarshal` и `marshal` для выбранной версии схемы. Для API ориентируйся на [Jakarta XML Binding 4.0](https://jakarta.ee/specifications/xml-binding/4.0/) и реализацию Eclipse JAXB (`JAXBContext`, `Marshaller`, `Unmarshaller`).
- В пакете `cf` операции работают с деревом `src/cf`. Для формы справочника в VS Code используй `CatalogFormEdit` и `CatalogFormDto` через JAXB. Не правь XML вне библиотеки. Создавай объекты через `GoldenScaffold` по [эталонам](docs/scaffold-golden.md), без копирования соседних файлов.

## Пустая конфигурация

- `fixtures/ssl31` — типовая большая выгрузка, `fixtures/ssl31-edt` — та же конфигурация в формате EDT. У пустой и типовой выгрузок одинаковая структура `Configuration.xml`, но различаются значения свойств и состав `ChildObjects`. Не бери из ssl31 значения по умолчанию пустой базы.
- `init-empty-cf` (`EmptyCfScaffold`) воспроизводит результат `ibcmd infobase create` и выгрузки. За основу берётся проекция `cf-bare-objects` нужного формата через `FormatProjection`. Оставь в `ChildObjects` язык, установи `CompatibilityMode` по версии платформы и `UsePurposes` в `PlatformApplication`. Сверяй результат с `fixtures/samples-1c-platform/snapshots/<формат>/cf-empty-infobase`, где есть такой снимок.
- XSD требует `Configuration/@formatVersion`, а платформа указывает версию только в `MetaDataObject/@version`. Сохраняй поведение платформы в эталонах. При проверке `XmlValidator` через `XsdPlatformShims` делает атрибут необязательным в схеме, оставляя документ без изменений.

## Проверка

Используй JDK 25. Выполни `git submodule update --init --recursive`, затем `./gradlew build`. Меняй подмодули со схемами, выгрузками и эталонами только по задаче. Сборка локального JAR, тестовые данные и обновление правил описаны в [CONTRIBUTING.md](CONTRIBUTING.md).

При изменении записи метаданных проверь результат на копии реального проекта.

1. Измени одно свойство через CLI. Сверь список и содержимое изменённых файлов, открой объект заново. При запрете записи убедись, что файлы остались прежними.
2. Для выгрузки конфигуратора загрузи результат в тестовую базу и выгрузи повторно, например через `ibcmd`. Для проекта EDT проверь импорт, валидацию и экспорт в EDT.
3. Сверь смысл правки после обработки платформой. Например, у роли проверь и права, которые 1С не выгружает при значении по умолчанию. Если проверил только чтение собственным парсером, прямо укажи, какой этап не выполнен.

## Правила по маскам

Перед правкой или ревью файла сопоставь его путь от корня проекта со всеми масками. Прочитай каждое совпавшее правило один раз. Файлы, которые открыты только для поиска примера или команды запуска, сами по себе не требуют загрузки правил.

- [cf-metadata-jaxb-only](.agents/rules/cf-metadata-jaxb-only.md) · `src/main/java/io/github/yellowhammer/designerxml/cf/**/*.java`
- [cf-operations](.agents/rules/cf-operations.md) · `**/designerxml/cf/*.java`
- [code-style-java](.agents/rules/code-style-java.md) · `**/*.java`
- [fixture-ssl31-policy](.agents/rules/fixture-ssl31-policy.md) · `fixtures/ssl31`, `fixtures/ssl31/**`
- [gradle-and-xjc](.agents/rules/gradle-and-xjc.md) · `**/*.gradle.kts`, `**/gradle.properties`
- [test-fixtures-from-submodule](.agents/rules/test-fixtures-from-submodule.md) · `src/test/**/*.java`
