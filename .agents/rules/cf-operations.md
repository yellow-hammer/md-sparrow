# Слой `io.github.yellowhammer.designerxml.cf`

## Инварианты

- Для нового справочника использовать **`add-md-object --type CATALOG`** (в коде — `MdObjectAddType.CATALOG`), а не отдельную add-команду.
- `Catalogs/<имя>.xml` формируется параметризацией golden-эталона версии (`GoldenScaffold`/`GoldenObjectTemplate`), **без** чтения или копирования чужих `Catalogs/*.xml`; см. [docs/scaffold-golden.md](../../docs/scaffold-golden.md).
- Имя подставляется как целый токен, UUID ремапятся детерминированно (`DistinctUuidRewrite`), `<xr:ClassId>` сохраняется.
- Раскладка путей: **`CfLayout`**, документация — [docs/cf-layout.md](../../docs/cf-layout.md).

## Имена

- Ограничения на идентификатор справочника — **`CatalogNameConstraints`**.

## Конфигурация

- При добавлении объекта следуй порядку из [MdObjectAdd.writeNewObject](../../src/main/java/io/github/yellowhammer/designerxml/cf/MdObjectAdd.java). До записи файлов подготовь новый текст `Configuration.xml` через `ConfigurationChildObjectAppender.appended(configuration, type.configurationXmlTag(), name)`. Учитывай возможные префиксы пространств имён у элементов `Catalog`.
- Запиши файлы объекта и замени `Configuration.xml` через `ConfigurationChildObjectAppender.replace`. Если запись или замена не удалась, откати создание файлов. При правках метаданных оставляй `ConfigDumpInfo.xml` без изменений. Это снимок версий последней выгрузки платформы.
