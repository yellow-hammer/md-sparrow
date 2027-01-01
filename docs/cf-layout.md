# Раскладка каталога конфигурации (`src/cf`)

Структура `src/cf` согласована с выгрузкой конфигуратора. **Типовая большая** выгрузка для тестов —
submodule **`fixtures/ssl31`** (не путать с пустой ИБ). **Эталоны** голых объектов и пустой конфигурации —
submodule **`fixtures/samples-1c-platform`** (см. [scaffold-golden.md](scaffold-golden.md)).

Команда CLI **`project-metadata-tree`** строит обзор дерева метаданных по корню проекта: `src/cf`,
при наличии — расширения `src/cfe/*/Configuration.xml`, плюс внешние отчёты/обработки в `src/erf` и `src/epf`.

В состав конфигурации входят только корневые подсистемы. Для них дерево ищет
`Subsystems/<Имя>.xml`. Если этого файла нет, путь остаётся пустым, даже когда
существует одноимённая вложенная подсистема. Операция `cf-md-subsystem-tree`
читает вложенные подсистемы из каталогов их родителей.

В ответе `cf-md-object-structure-get` для 1C:Конфигуратор и 1C:EDT порядок шаблонов URL
и операций задают `urlTemplates` и `operations`. По имени шаблона в `urlTemplateMethods`
доступны его методы с полями `name` и `handler`. Строка `handler` пустая, если обработчик
не назначен. По имени операции в `operationParameters` доступен список имён параметров,
в `operationHandlers` хранится имя процедуры, если она назначена. Для шаблона без методов
и операции без параметров соответствующие списки пусты.

У объекта в дереве поле **`open`**: что открывать по клику в IDE (`form`, `module`, `properties`) и
пути к файлам выгрузки относительно корня проекта. Пусто только если файла объекта нет.
То же правило отдаёт **`cf-md-object-open-get`**.

У каждого источника есть **`schemaVersion`** (значение `MetaDataObject/@version`), **`version`**
(свойство `Version` конфигурации или расширения, например `3.1.11.392`) и **`schemaSupported`**.
У внешних отчётов и обработок `version` пусто.
Расширение с версией вне поддерживаемых остаётся в `sources` с `schemaSupported: false` и пустым
`groups`: имя берётся из `Configuration.xml`, состав не читается, остальные источники строятся
как обычно. Для **основной** конфигурации такая версия по-прежнему ошибка. `cf-md-graph` объекты
такого расширения не собирает. Пример проекта: `fixtures/unsupported-extension`.

- `src/cf/Configuration.xml` — корневой `MetaDataObject` с `Configuration`; список объектов в `Configuration/ChildObjects`.
- `src/cf/Catalogs/<ИмяСправочника>.xml` — `MetaDataObject` с единственным `Catalog`.

## Имена в `ChildObjects`

Элементы списка — **только имя** объекта (без префикса `Catalog.`):

```xml
<Catalog>_ДемоКассы</Catalog>
```

файл: `Catalogs/_ДемоКассы.xml`.

## Имя справочника

Идентификатор 1С: буква/подчёркивание в начале, далее буквы, цифры, подчёркивание; кириллица поддерживается (`\p{L}`).

## Добавление объекта (`add-md-object`)

Создание объекта (`MdObjectAdd`) пишет `<Подкаталог>/<имя>.xml` и файлы из каталога прототипа
(`<Подкаталог>/<имя>/Ext/…`) параметризацией golden-эталона нужной версии (см.
[scaffold-golden.md](scaffold-golden.md#виды-объектов)) — **не** читает и **не** копирует структуру других
файлов в каталоге. Затем имя добавляется в `Configuration.xml`. Перечень видов и форматов —
[cf-md-object.md](cf-md-object.md#создание-объектов-add-md-object).

Новый текст `Configuration.xml` готовится до записи файлов объекта, поэтому отказ состава ничего
не пишет. Если не удалась запись файла объекта или самого `Configuration.xml`, уже записанные файлы
и созданные для них каталоги удаляются: файлов объекта без ссылки в составе не остаётся.

Строка в `Configuration.xml` вставляется **точечно** (без JAXB), с тем же отступом, что у строк `ChildObjects`.
Состав идёт блоками по виду (`ConfigurationChildObjectsOrder`): набор видов — из `ConfigurationChildObjects`
схемы формата, порядок блоков — как в выгрузке платформы. У поздних видов он расходится со схемой: `Bot` и
`PaletteColor` платформа пишет после `DefinedType`, `WebSocketClient` — после `WSReference`. Первый объект вида
встаёт перед блоком следующего вида, остальные — в **конец** своего блока, без сортировки по имени.
Дубликат имени проверяется по тексту `ChildObjects`. Пустой состав платформа пишет самозакрытым
`<ChildObjects/>` (так выглядит расширение в режиме совместимости 8.3.13 и ниже, пока в нём нет объектов):
первый объект раскрывает тег, а его строка встаёт на уровень глубже `ChildObjects`.

## Пустая выгрузка (`init-empty-cf`)

При очистке каталога выгрузки `init-empty-cf` и `init-empty-cfe` сохраняют в его корне
`.git`, `.gitignore`, `.gitattributes`, `.vscode`, `packagedef`, `README`, `README.md` и `tests`.
При удалении остального содержимого команда не переходит по символическим ссылкам и точкам соединения.

Затем `init-empty-cf` (`EmptyCfScaffold.writeEmptyTree`) создаёт минимальную выгрузку из эталона версии.

- `Configuration.xml` — эталон с `ChildObjects`, обрезанным до языка «Русский»; `DefaultLanguage` —
  `Language.Русский`, имя по умолчанию **«Конфигурация»**, пустые синоним/поставщик/версия; UUID ремапятся
  детерминированно.
- `Languages/Русский.xml` — из эталона.

Один позиционный аргумент — каталог `src/cf`. Имя конфигурации: **`--name`** (по умолчанию «Конфигурация»).
**`--synonym-ru`** по умолчанию пустой. **`--vendor`** / **`--app-version`** по умолчанию пустые строки.

```text
init-empty-cf path/to/src/cf -v V2_21
init-empty-cf path/to/src/cf -v V2_20 --name МояБаза --synonym-ru "Моя база" --vendor "ООО Ромашка" --app-version 1.0.0
```

### Проект 1С:EDT

С **`--format edt`** (по умолчанию `designer`) та же команда создаёт проект конфигурации 1С:EDT:
позиционный аргумент — каталог проекта, он должен быть пустым или отсутствовать. Имя проекта —
**`--project-name`**, по умолчанию имя каталога; версия платформы проекта (`Runtime-Version`) —
линейка платформы формата `-v`. Остальные параметры те же. В канале `apply-mutation` это поля
`format` и `projectName` рядом с `targetCfRoot`. Состав проекта и значения новой конфигурации — в
[scaffold-golden.md](scaffold-golden.md#пустой-проект-1сedt).

```text
init-empty-cf path/to/Основа -v V2_21 --format edt
init-empty-cf path/to/project -v V2_20 --format edt --project-name Основа --name Основа
```

На созданном проекте работают `add-md-object`, `init-empty-cfe` и `external-artifact-add` канала
`apply-mutation`: формат EDT они узнают по файлу `src/Configuration/Configuration.mdo` в поле
`configurationXml` (`add-md-object`) или `mainConfigurationXml`, и переводы строк новых файлов берут у
него же. Одноимённые подкоманды CLI работают только с выгрузкой конфигуратора.

> **`Configuration/@formatVersion`:** в XSD атрибут обязателен, но в реальной выгрузке платформы на
> `<Configuration>` его нет (версия только в `MetaDataObject/@version`). Golden-эталоны повторяют поведение
> платформы; проверка по XSD (`validate`, `XmlValidator`) считает атрибут необязательным.

## `fixtures/ssl31` vs `fixtures/samples-1c-platform`

- **`fixtures/ssl31`** — типовая большая конфигурация для тестов **чтения**; не эталон пустой выгрузки.
- **`fixtures/samples-1c-platform`** — эталоны голых объектов и пустой конфигурации для **scaffold**
  (cf-bare-objects / external-files / seed; см. [scaffold-golden.md](scaffold-golden.md)).
