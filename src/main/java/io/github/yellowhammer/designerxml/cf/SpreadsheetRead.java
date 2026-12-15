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
package io.github.yellowhammer.designerxml.cf;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.cf.XmlGranularPatch.Replacement;
import io.github.yellowhammer.designerxml.cf.XmlTextRegions.Element;
import io.github.yellowhammer.designerxml.reflect.JaxbReflect;
import io.github.yellowhammer.edt.EdtSupportRules;

import jakarta.xml.bind.JAXBElement;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Unmarshaller;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.util.StreamReaderDelegate;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Табличный документ: XML выгрузки и EDT ({@code Template.xml}, {@code Template.mxlx})
 * и двоичный файл {@code *.mxl}.
 *
 * <p>Корень XML в XSD объявлен как {@code choice} без повтора, поэтому документ целиком
 * модель не принимает. Читаются его элементы — строки, колонки, форматы, шрифты —
 * типами той же схемы. Файл {@code *.mxl} схемы не имеет, его читает {@link MxlSpreadsheet}
 * в тот же JSON.
 */
public final class SpreadsheetRead {

  private static final String SPREADSHEET = "v8_2_data_spreadsheet";
  private static final String UI = "v8_1_data_ui";

  private SpreadsheetRead() {
  }

  /**
   * Состав листа для просмотра.
   *
   * @param templateXml файл табличного документа
   * @param version     версия схем, которой собран JAXB
   */
  public static Map<String, Object> read(Path templateXml, SchemaVersion version)
    throws IOException, JAXBException {
    if (MxlSpreadsheet.isMxl(templateXml)) {
      return MxlSpreadsheet.read(templateXml);
    }
    return ConfigurationLanguage.with(templateXml, () -> readXml(templateXml, version));
  }

  private static Map<String, Object> readXml(Path templateXml, SchemaVersion version) throws IOException, JAXBException {
    String pkg = "io.github.yellowhammer.designerxml.jaxb."
      + version.name().toLowerCase(Locale.ROOT) + ".";
    Class<?> rowsItem = type(pkg, SPREADSHEET, "RowsItem");
    Class<?> columns = type(pkg, SPREADSHEET, "Columns");
    Class<?> format = type(pkg, SPREADSHEET, "Format");
    Class<?> namedItem = type(pkg, SPREADSHEET, "NamedItem");
    Class<?> namedCells = type(pkg, SPREADSHEET, "NamedItemCells");
    Class<?> merge = type(pkg, SPREADSHEET, "Merge");
    Class<?> drawing = type(pkg, SPREADSHEET, "Drawing");
    Class<?> font = type(pkg, UI, "Font");
    Class<?> line = type(pkg, UI, "Line");

    Map<String, Object> out = new LinkedHashMap<>();
    List<Object> rowNodes = new ArrayList<>();
    List<Map<String, Object>> columnSets = new ArrayList<>();
    List<Map<String, Object>> formats = new ArrayList<>();
    List<Map<String, Object>> fonts = new ArrayList<>();
    List<Map<String, Object>> lines = new ArrayList<>();
    List<Map<String, Object>> merges = new ArrayList<>();
    List<Map<String, Object>> areas = new ArrayList<>();
    List<Map<String, Object>> drawings = new ArrayList<>();
    Integer height = null;

    XMLInputFactory factory = XMLInputFactory.newFactory();
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    Unmarshaller unmarshaller = version.jaxbContext().createUnmarshaller();
    try (InputStream in = Files.newInputStream(templateXml)) {
      XMLStreamReader reader = factory.createXMLStreamReader(in);
      if (!reader.hasNext()) {
        throw new IOException("Табличный документ пуст.");
      }
      reader.next();
      boolean inDocument = false;
      while (true) {
        boolean consumed = false;
        if (reader.getEventType() == XMLStreamConstants.START_ELEMENT) {
          if (!inDocument) {
            inDocument = "document".equals(reader.getLocalName());
          } else {
            String name = reader.getLocalName();
            switch (name) {
              case "rowsItem" -> {
                rowNodes.add(unmarshal(unmarshaller, reader, rowsItem));
                consumed = true;
              }
              case "columns" -> {
                columnSets.add(columnSet(unmarshal(unmarshaller, reader, columns)));
                consumed = true;
              }
              case "format" -> {
                formats.add(format(unmarshal(unmarshaller, reader, format)));
                consumed = true;
              }
              case "font" -> {
                fonts.add(font(unmarshal(unmarshaller, reader, font)));
                consumed = true;
              }
              case "line" -> {
                lines.add(line(unmarshaller, reader, line));
                consumed = true;
              }
              case "merge" -> {
                merges.add(merge(unmarshal(unmarshaller, reader, merge)));
                consumed = true;
              }
              case "drawing" -> {
                drawings.add(drawing(unmarshal(unmarshaller, reader, drawing)));
                consumed = true;
              }
              case "namedItem" -> {
                String xsi = reader.getAttributeValue("http://www.w3.org/2001/XMLSchema-instance", "type");
                Class<?> kind = xsi != null && xsi.endsWith("NamedItemCells") ? namedCells : namedItem;
                Map<String, Object> area = area(unmarshal(unmarshaller, reader, kind));
                if (area != null) {
                  areas.add(area);
                }
                consumed = true;
              }
              case "defaultFormatIndex" -> putInt(out, name, reader.getElementText());
              case "height" -> height = integer(reader.getElementText());
              default -> skip(reader);
            }
          }
        }
        if (consumed) {
          continue;
        }
        if (!reader.hasNext()) {
          break;
        }
        reader.next();
      }
    } catch (XMLStreamException e) {
      throw new IOException("Табличный документ не прочитан: " + e.getMessage(), e);
    }

    List<Map<String, Object>> rows = new ArrayList<>();
    for (Object rowNode : rowNodes) {
      Map<String, Object> row = row(rowNode, formats);
      rows.add(row);
      Integer indexTo = (Integer) row.get("indexTo");
      int index = ((Number) row.get("index")).intValue();
      if (indexTo != null && indexTo > index) {
        for (int extra = index + 1; extra <= indexTo; extra++) {
          Map<String, Object> copy = new LinkedHashMap<>(row);
          copy.put("index", extra);
          copy.remove("indexTo");
          rows.add(copy);
        }
        row.remove("indexTo");
      }
    }

    int last = 0;
    for (Map<String, Object> row : rows) {
      last = Math.max(last, ((Number) row.get("index")).intValue() + 1);
    }
    out.put("rowCount", Math.max(height == null ? 0 : height, last));
    out.put("rows", rows);
    out.put("columnSets", columnSets);
    out.put("formats", formats);
    out.put("fonts", fonts);
    out.put("lines", lines);
    out.put("merges", merges);
    out.put("areas", areas);
    out.put("drawings", drawings);
    resolveFormats(out);
    return out;
  }

  @SuppressWarnings("unchecked")
  static void resolveFormats(Map<String, Object> sheet) {
    var formats = (List<Map<String, Object>>) sheet.get("formats");
    Map<Object, Map<Object, Integer>> columns = new HashMap<>();
    for (var set : (List<Map<String, Object>>) sheet.get("columnSets")) {
      Map<Object, Integer> indices = new HashMap<>();
      for (var column : (List<Map<String, Object>>) set.get("columns")) {
        indices.put(column.get("column"), (Integer) column.get("formatIndex"));
      }
      columns.put(set.get("id"), indices);
    }
    var properties = List.of("font", "hAlign", "vAlign", "placement");
    for (var row : (List<Map<String, Object>>) sheet.get("rows")) {
      var indices = columns.getOrDefault(row.get("columnsId"), Map.of());
      for (var cell : (List<Map<String, Object>>) row.get("cells")) {
        for (String key : properties) {
          Object value = SpreadsheetFormat.inherited(i -> formats.get(i - 1).get(key),
            (Integer) cell.get("formatIndex"), (Integer) row.get("formatIndex"), indices.get(cell.get("column")),
            (Integer) sheet.get("defaultFormatIndex"));
          if (value != null) {
            cell.put(key, value);
          }
        }
      }
    }
    formats.forEach(format -> format.keySet().removeAll(properties));
  }

  /** Координаты с нуля. Отсутствующий текст или формат остаётся без изменений. */
  public record Change(Integer row, Integer column, String text, boolean parameter, Map<String, Object> format) {
    public Change {
      if (row == null || column == null || row < 0 || column < 0) {
        throw new IllegalArgumentException("Не указаны координаты ячейки.");
      }
      format = format == null ? Map.of() : format;
      if (text == null && format.isEmpty()) {
        throw new IllegalArgumentException("Не указаны изменения ячейки.");
      }
      format.forEach(SpreadsheetFormat::validate);
    }
  }

  /**
   * Записывает текст и оформление одной ячейки.
   *
   * @param file   файл табличного документа
   * @param change изменения ячейки
   * @throws IllegalStateException если правила поддержки запрещают правку макета
   * @throws IOException при ошибке чтения или записи
   */
  public static void setCell(Path file, Change change) throws IOException {
    if (MxlSpreadsheet.isMxl(file)) {
      MxlSpreadsheet.setCell(file, change.row, change.column, change.text, change.parameter, change.format);
      return;
    }
    if (EdtSupportRules.sourceRoot(file) != null) {
      EdtSupportRules.ensureEditable(file);
    } else {
      SupportRules.ensureEditable(file);
    }
    String xml = Files.readString(file);
    String updated = replaceCell(xml, change, ConfigurationLanguage.codeOf(file));
    XmlTextRegions.parse(updated);
    Files.writeString(file, updated);
  }

  private static String replaceCell(String xml, Change change, String language) throws IOException {
    Element sheet = XmlTextRegions.parse(xml);
    for (Element item : sheet.children("rowsItem")) {
      Element row = item.child("row");
      if (Integer.parseInt(item.value("index").trim()) != change.row || item.child("indexTo") != null || row == null) {
        continue;
      }
      Element cell = cellAt(row, change.column);
      List<Replacement> patches = new ArrayList<>();
      if (change.text != null) {
        Element target = change.parameter ? cell.child("parameter") : content(cell.child("tl"), language);
        if (target == null) {
          throw new IllegalArgumentException(change.parameter
            ? "В этой ячейке нет параметра." : "В этой ячейке нет текста на языке " + language + ".");
        }
        String escaped = ScaffoldPropertyEdit.escape(XmlGranularPatch.lineBreaks(change.text, XmlGranularPatch.fileEol(xml)));
        patches.add(target.empty()
          ? new Replacement(target.openEnd - 2, target.end, ">" + escaped + "</" + target.name + ">")
          : new Replacement(target.openEnd, target.closeStart, escaped));
      }
      if (!change.format.isEmpty()) {
        new SpreadsheetFormat(xml, sheet, patches).edit(row, cell, change);
      }
      return XmlGranularPatch.apply(xml, patches);
    }
    throw new IllegalArgumentException("Ячейка не найдена.");
  }

  private static Element cellAt(Element row, int column) {
    int current = -1;
    for (Element group : row.children("c")) {
      Element index = group.child("i");
      current = index == null ? current + 1 : Integer.parseInt(index.value().trim());
      if (current == column && group.child("c") != null) {
        return group.child("c");
      }
    }
    throw new IllegalArgumentException("Ячейка не найдена.");
  }

  private static Element content(Element translations, String language) {
    if (translations != null) {
      for (Element item : translations.children("item")) {
        if (language.equals(item.value("lang").trim())) {
          return item.child("content");
        }
      }
    }
    return null;
  }

  private static Class<?> type(String pkg, String schema, String name) {
    try {
      return Class.forName(pkg + schema + "." + name);
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException("Модель табличного документа не собрана: " + name, e);
    }
  }

  private static Object unmarshal(Unmarshaller unmarshaller, XMLStreamReader reader, Class<?> type)
    throws JAXBException {
    JAXBElement<?> element = unmarshaller.unmarshal(reader, type);
    if (element == null || element.getValue() == null) {
      throw new IllegalArgumentException("Пустой элемент табличного документа: " + type.getSimpleName());
    }
    return element.getValue();
  }

  /** Пропускает элемент, которого в просмотре нет: читатель уже стоит на его начале. */
  private static void skip(XMLStreamReader reader) throws XMLStreamException {
    int depth = 1;
    while (depth > 0 && reader.hasNext()) {
      int event = reader.next();
      if (event == XMLStreamConstants.START_ELEMENT) {
        depth++;
      } else if (event == XMLStreamConstants.END_ELEMENT) {
        depth--;
      }
    }
  }

  private static Map<String, Object> row(Object rowsItem, List<Map<String, Object>> formats) {
    Map<String, Object> out = new LinkedHashMap<>();
    int index = integer(JaxbReflect.get(rowsItem, "getIndex"));
    out.put("index", index);
    Integer indexTo = integer(JaxbReflect.getOptional(rowsItem, "getIndexTo"));
    if (indexTo != null && indexTo > index) {
      out.put("indexTo", indexTo);
    }
    Object row = JaxbReflect.get(rowsItem, "getRow");
    int formatIndex = integerOrZero(JaxbReflect.getOptional(row, "getFormatIndex"));
    out.put("formatIndex", formatIndex);
    String columnsId = text(JaxbReflect.getOptional(row, "getColumnsID"));
    if (!columnsId.isEmpty()) {
      out.put("columnsId", columnsId);
    }
    if (flag(row, "isEmpty", "getEmpty")) {
      out.put("empty", true);
    }
    List<Map<String, Object>> cells = new ArrayList<>();
    int column = 0;
    boolean placed = false;
    for (Object group : JaxbReflect.<Object>listOptional(row, "getC")) {
      Integer explicit = integer(JaxbReflect.getOptional(group, "getI"));
      if (explicit != null) {
        column = explicit;
      } else if (placed) {
        column += 1;
      }
      placed = true;
      Object cell = JaxbReflect.get(group, "getC");
      int cellFormat = integerOrZero(JaxbReflect.getOptional(cell, "getF"));
      String parameter = JaxbReflect.getStringOptional(cell, "getParameter");
      String template = LocalStringSync.contentOrNull(JaxbReflect.getOptional(cell, "getTl"));
      boolean parameterFill = cellFormat > 0 && cellFormat <= formats.size()
        && Boolean.TRUE.equals(formats.get(cellFormat - 1).get("parameterFill"));
      boolean isParameter = parameter != null && (parameterFill || template == null || template.isEmpty());
      String value = isParameter ? parameter : template;
      String detail = text(JaxbReflect.getOptional(cell, "getDetailParameter"));
      if (value == null && cellFormat == 0 && detail.isEmpty()) {
        continue;
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("column", column);
      item.put("text", value == null ? "" : value);
      item.put("editable", value != null);
      item.put("formatIndex", cellFormat);
      item.put("parameter", isParameter);
      if (!detail.isEmpty()) {
        item.put("detail", detail);
      }
      cells.add(item);
    }
    out.put("cells", cells);
    return out;
  }

  private static Map<String, Object> columnSet(Object columns) {
    Map<String, Object> out = new LinkedHashMap<>();
    String id = text(JaxbReflect.getOptional(columns, "getId"));
    if (!id.isEmpty()) {
      out.put("id", id);
    }
    out.put("size", integerOrZero(JaxbReflect.getOptional(columns, "getSize")));
    List<Map<String, Object>> items = new ArrayList<>();
    for (Object item : JaxbReflect.<Object>listOptional(columns, "getColumnsItem")) {
      Integer index = integer(JaxbReflect.getOptional(item, "getIndex"));
      Object column = JaxbReflect.getOptional(item, "getColumn");
      Integer format = integer(JaxbReflect.getOptional(column, "getFormatIndex"));
      if (index == null || format == null) {
        continue;
      }
      Map<String, Object> width = new LinkedHashMap<>();
      width.put("column", index);
      width.put("formatIndex", format);
      items.add(width);
    }
    out.put("columns", items);
    return out;
  }

  private static Map<String, Object> format(Object source) {
    Map<String, Object> out = new LinkedHashMap<>();
    putInt(out, "font", JaxbReflect.getOptional(source, "getFont"));
    putInt(out, "border", JaxbReflect.getOptional(source, "getBorder"));
    putInt(out, "leftBorder", JaxbReflect.getOptional(source, "getLeftBorder"));
    putInt(out, "topBorder", JaxbReflect.getOptional(source, "getTopBorder"));
    putInt(out, "rightBorder", JaxbReflect.getOptional(source, "getRightBorder"));
    putInt(out, "bottomBorder", JaxbReflect.getOptional(source, "getBottomBorder"));
    putInt(out, "height", JaxbReflect.getOptional(source, "getHeight"));
    putInt(out, "width", JaxbReflect.getOptional(source, "getWidth"));
    String horizontal = enumText(JaxbReflect.getOptional(source, "getHorizontalAlignment"));
    if (!horizontal.isEmpty()) {
      out.put("hAlign", horizontal.toLowerCase(Locale.ROOT));
    }
    String vertical = enumText(JaxbReflect.getOptional(source, "getVerticalAlignment"));
    if (!vertical.isEmpty()) {
      out.put("vAlign", vertical.toLowerCase(Locale.ROOT));
    }
    String placement = enumText(JaxbReflect.getOptional(source, "getTextPlacement"));
    if (!placement.isEmpty()) {
      out.put("placement", placement.toLowerCase(Locale.ROOT));
    }
    String fill = enumText(JaxbReflect.getOptional(source, "getFillType"));
    out.put("parameterFill", fill.toLowerCase(Locale.ROOT).contains("parameter"));
    return out;
  }

  private static Map<String, Object> font(Object source) {
    if (!"ABSOLUTE".equals(enumText(JaxbReflect.getOptional(source, "getKind")))) {
      return Map.of("editable", false);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    String face = text(JaxbReflect.getOptional(source, "getFaceName"));
    out.put("face", face.isEmpty() ? "Arial" : face);
    Number height = number(JaxbReflect.getOptional(source, "getHeight"));
    out.put("sizePt", height == null ? 8 : height.doubleValue());
    out.put("bold", flag(source, "isBold", "getBold"));
    out.put("italic", flag(source, "isItalic", "getItalic"));
    out.put("underline", flag(source, "isUnderline", "getUnderline"));
    out.put("strikeout", flag(source, "isStrikeout", "getStrikeout"));
    return out;
  }

  private static Map<String, Object> line(Unmarshaller unmarshaller, XMLStreamReader reader, Class<?> type)
    throws JAXBException {
    // JAXB оставляет у стиля только текст. Тип линии хранится в xsi:type элемента style.
    var typed = new StreamReaderDelegate(reader) {
      boolean drawing;

      @Override
      public int next() throws XMLStreamException {
        int event = super.next();
        if (event == XMLStreamConstants.START_ELEMENT && "style".equals(getLocalName())) {
          String kind = getAttributeValue("http://www.w3.org/2001/XMLSchema-instance", "type");
          drawing = kind != null && kind.endsWith("SpreadsheetDocumentDrawingLineType");
        }
        return event;
      }
    };
    Object source = unmarshal(unmarshaller, typed, type);
    int width = integerOrZero(JaxbReflect.getOptional(source, "getWidth"));
    String style = enumText(JaxbReflect.getOptional(source, "getStyle"));
    String kind = switch (style) {
      case "" -> "solid";
      case "DashDotted", "DashDottedDotted" -> "dotted";
      default -> Character.toLowerCase(style.charAt(0)) + style.substring(1);
    };
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("style", width > 0 ? kind : "none");
    out.put("width", width);
    if (typed.drawing) {
      out.put("drawing", true);
    }
    return out;
  }

  private static Map<String, Object> merge(Object source) {
    int row = integerOrZero(JaxbReflect.getOptional(source, "getR"));
    int column = integerOrZero(JaxbReflect.getOptional(source, "getC"));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("row", row);
    out.put("column", column);
    out.put("rowSpan", integerOrZero(JaxbReflect.getOptional(source, "getH")) + 1);
    out.put("colSpan", integerOrZero(JaxbReflect.getOptional(source, "getW")) + 1);
    String columnsId = text(JaxbReflect.getOptional(source, "getColumnsID"));
    if (!columnsId.isEmpty()) {
      out.put("columnsId", columnsId);
    }
    return out;
  }

  private static Map<String, Object> area(Object source) {
    String name = text(JaxbReflect.getOptional(source, "getName"));
    Object area = JaxbReflect.getOptional(source, "getArea");
    if (name.isEmpty() || area == null) {
      return null;
    }
    String kindName = enumText(JaxbReflect.getOptional(area, "getType")).toLowerCase(Locale.ROOT);
    String kind = kindName.contains("column") ? "columns" : kindName.contains("rectangle") ? "rectangle" : "rows";
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("name", name);
    out.put("kind", kind);
    out.put("beginRow", integerOr(JaxbReflect.getOptional(area, "getBeginRow"), -1));
    out.put("endRow", integerOr(JaxbReflect.getOptional(area, "getEndRow"), -1));
    out.put("beginColumn", integerOr(JaxbReflect.getOptional(area, "getBeginColumn"), -1));
    out.put("endColumn", integerOr(JaxbReflect.getOptional(area, "getEndColumn"), -1));
    String columnsId = text(JaxbReflect.getOptional(area, "getColumnsID"));
    if (!columnsId.isEmpty()) {
      out.put("columnsId", columnsId);
    }
    return out;
  }

  private static Map<String, Object> drawing(Object source) {
    int row = integerOrZero(JaxbReflect.getOptional(source, "getBeginRow"));
    int column = integerOrZero(JaxbReflect.getOptional(source, "getBeginColumn"));
    int endRow = integerOrZero(JaxbReflect.getOptional(source, "getEndRow"));
    int endColumn = integerOrZero(JaxbReflect.getOptional(source, "getEndColumn"));
    String type = enumText(JaxbReflect.getOptional(source, "getDrawingType")).toLowerCase(Locale.ROOT);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("row", row);
    out.put("column", column);
    out.put("rowSpan", Math.max(1, endRow - row + 1));
    out.put("colSpan", Math.max(1, endColumn - column + 1));
    out.put("label", type.contains("text") ? "Надпись" : "Рисунок");
    return out;
  }

  private static boolean flag(Object source, String... getters) {
    for (String getter : getters) {
      if (JaxbReflect.getOptional(source, getter) instanceof Boolean value) {
        return value;
      }
    }
    return false;
  }

  private static void putInt(Map<String, Object> out, String key, Object value) {
    Integer number = integer(value);
    if (number != null) {
      out.put(key, number);
    }
  }

  private static String enumText(Object value) {
    Object unwrapped = JaxbReflect.value(value);
    if (unwrapped == null) {
      return "";
    }
    if (unwrapped instanceof Enum<?> typed) {
      return typed.name();
    }
    return unwrapped.toString();
  }

  private static String text(Object value) {
    return value == null ? "" : String.valueOf(value);
  }

  private static Number number(Object value) {
    Object unwrapped = JaxbReflect.value(value);
    if (unwrapped instanceof Number typed) {
      return typed;
    }
    if (unwrapped == null) {
      return null;
    }
    try {
      return new BigDecimal(unwrapped.toString());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static Integer integer(Object value) {
    Number number = number(value);
    return number == null ? null : number.intValue();
  }

  private static int integerOrZero(Object value) {
    Integer number = integer(value);
    return number == null ? 0 : number;
  }

  private static int integerOr(Object value, int fallback) {
    Integer number = integer(value);
    return number == null ? fallback : number;
  }
}
