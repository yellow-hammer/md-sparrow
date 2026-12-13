---
description: "Создание объектов метаданных cf — из golden-эталонов, без копирования соседних файлов"
paths: ["src/main/java/io/github/yellowhammer/designerxml/cf/**/*.java"]
---

# Создание объектов метаданных в `designerxml.cf`

Новые объекты создаются параметризацией **golden-эталона** нужной версии формата, а не «из головы» по XSD
(значений по умолчанию в XSD нет) и не копированием файлов из рабочего `src/cf`. См. [docs/scaffold-golden.md](../../../docs/scaffold-golden.md).

- Эталоны — забандленные ресурсы, собранные из submodule **`fixtures/samples-1c-platform`**: один
  канонический набор самого нового формата (`golden/cf/…`, `golden/cfe/…`, `golden/ext/…`, `golden/form/…`
  из `snapshots/<версия>/cf-bare-objects`, `cfe-empty`, `external-files/empty` и пустой формы внешнего отчёта
  `external-files/empty-full-objects`). Файл формата V — проекция канонического
  (`cf/FormatProjection`): состав по JAXB-модели формата, порядок и значения из эталона.
- Генерация — `cf/GoldenScaffold` поверх `cf/GoldenObjectTemplate.parametrize` (имя как целый токен +
  детерминированный ремап UUID; `<xr:ClassId>` сохраняется как идентификатор класса платформы).
- Дочерние узлы (реквизит, табличная часть, команда, измерение, ресурс…) — тоже из эталона:
  `cf/GoldenNodes` (`golden/nodes/<вид владельца>.xml` из `cf-object-nodes`), не собирать узел кодом.
- **Не** читать соседние файлы рабочей выгрузки (`src/cf/**`) как образец и не копировать с них структуру.
- Эталонные значения «как в типовой базе» для тестов чтения смотреть в submodule **`fixtures/ssl31`**.
