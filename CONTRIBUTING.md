# Участие в разработке

## Сборка

```bash
./gradlew build
./gradlew test
./gradlew shadowJar   # fat JAR → build/libs/md-sparrow-*-all.jar
./gradlew javadoc     # HTML → build/docs/javadoc/index.html
```

Проверка лицензионных заголовков входит в `./gradlew check` (задача `license` в `build.gradle.kts`): каждый `.java` в `src/main/java` и `src/test/java` должен начинаться с полного текста `license/HEADER.txt` в комментарии `/* … */`. Поставить недостающие и заменить устаревшие: `./gradlew licenseFormat`.

## Схемы (`xsd.root`)

По умолчанию корень XSD — `resources/namespace-forest/` (submodule). Другой путь:

```bash
./gradlew build -Pxsd.root=C:/path/to/namespace-forest
```

Новая версия набора схем:

- добавить каталог `schemas/designer/<версия>/` в submodule `resources/namespace-forest` и обновить указатель submodule;
- добавить константу в `src/main/java/io/github/yellowhammer/designerxml/SchemaVersion.java`.

`bindings.xjb`/`catalog.xml` для XJC и карта import'ов валидатора строятся автоматически
(см. `build.gradle.kts` и `XmlValidator`) — править их вручную не нужно.

## Тестовые данные

В `build.gradle.kts` задача `test` передаёт `xsd.root` и пути к тестовым данным через `systemProperty`.

| Путь | Свойство | Назначение |
| --- | --- | --- |
| `fixtures/ssl31` | `fixtures.ssl31.root` | Типовая выгрузка для тестов чтения через `Ssl31SubmodulePaths` |
| `fixtures/ssl31-edt` | `fixtures.ssl31edt.root` | Та же конфигурация в формате 1С:EDT |
| `fixtures/samples-1c-platform` | `samples.root` | Эталоны создания объектов и пустой базы |
| [fixtures/unsupported-extension](fixtures/unsupported-extension/README.md) | `fixtures.unsupportedExtension.root` | Проверка через `UnsupportedExtensionFixture` на файлах `Configuration.xml` основной конфигурации 2.20 и расширений `New` 2.20 и `Old` 2.9 |

Первые три каталога — подмодули. Последний хранится в самом репозитории. После обновления `ssl31` или `ssl31-edt` выполните `./gradlew test --rerun`, поскольку Gradle не учитывает содержимое этих двух больших каталогов при проверке актуальности тестов.

## Проверка своей сборки

`./gradlew shadowJar` собирает fat JAR в `build/libs/`. Если поведение CLI расходится с исходниками, а тесты зелёные — пересоберите с `--rerun-tasks`: причина обычно в протухшем build cache.

Программы, вызывающие библиотеку подпроцессом, обычно берут выпущенный JAR из GitHub Releases, поэтому для проверки своей сборки в такой программе нужно указать ей путь к локальному файлу и отключить автообновление, если оно есть.

## Новые операции CLI

Изменения и чтение вызывающие программы делают не отдельными подкомандами, а двумя каналами: `apply-mutation` и `read-json` с `--params` — путём к UTF-8 JSON. Причина в `CliParams`: на Windows лаунчер `java.exe` декодирует `argv` через ANSI-кодовую страницу ОС, и кириллические имена и пути превращаются в `?`. Поэтому новая операция заводится полем `op` в этом канале, а одиночная подкоманда остаётся для скриптов и ручного запуска.

## Правила проекта

Общие требования храните в [AGENTS.md](AGENTS.md). Текст правила для отдельных файлов храните в `.claude/rules/md-sparrow/`. При изменении текста достаточно исправить этот файл.

При изменении набора правил или масок обновите [список в AGENTS.md](AGENTS.md#правила-по-маскам) и указатели в `.cursor/rules/`. Сверьте маски `paths` у правила и `globs` у указателя. В теле `.mdc` оставьте только путь к правилу и просьбу его прочитать.
