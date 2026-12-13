---
description: "Операции над выгрузкой src/cf (add-md-object и слой cf)"
paths: ["**/designerxml/cf/*.java"]
---

# Слой `io.github.yellowhammer.designerxml.cf`

## Инварианты

- Для нового справочника использовать **`add-md-object --type CATALOG`** (в коде — `MdObjectAddType.CATALOG`), а не отдельную add-команду.
- `Catalogs/<имя>.xml` формируется параметризацией golden-эталона версии (`GoldenScaffold`/`GoldenObjectTemplate`), **без** чтения или копирования чужих `Catalogs/*.xml`; см. [docs/scaffold-golden.md](../../../docs/scaffold-golden.md).
- Имя подставляется как целый токен, UUID ремапятся детерминированно (`DistinctUuidRewrite`), `<xr:ClassId>` сохраняется.
- Раскладка путей: **`CfLayout`**, документация — [docs/cf-layout.md](../../../docs/cf-layout.md).

## Имена

- Ограничения на идентификатор справочника — **`CatalogNameConstraints`**.

## Конфигурация

- Запись ссылки в **`Configuration.xml`** — через `ConfigurationChildObjectAppender.append(..., "Catalog", ...)`; учитывать, что в XML могут быть префиксы пространств имён у элементов `Catalog`.
