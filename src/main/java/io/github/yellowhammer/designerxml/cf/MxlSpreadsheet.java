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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;

/**
 * Табличный документ в файле {@code *.mxl} (MXL8, сигнатура MOXCEL).
 *
 * <p>Схемы у формата нет. Наружу отдаётся тот же JSON, что у макета
 * {@code Template.xml}: расширение формат не разбирает.
 */
final class MxlSpreadsheet {

  private static final int ROWS_START = 15;
  private static final String DEFAULT_COLUMNS_ID = "00000000-0000-0000-0000-000000000000";

  private static final String DRAWING_LINE_TYPE = "b7438842-27cc-42a3-846f-2250cd9c1bc3";
  private static final int FONT_SIZE = 3;
  private static final int FONT_WEIGHT = 7;
  private static final int FONT_FACE = 16;
  private static final int FIRST_FONT_STYLE = 8;
  private static final List<String> FONT_STYLES = List.of("italic", "underline", "strikeout");
  private static final Map<Integer, Choice> CHOICES = Map.of(
    8, new Choice("hAlign", Map.of("left", 0L, "right", 2L, "justify", 4L, "auto", 5L, "center", 6L)),
    9, new Choice("vAlign", Map.of("top", 0L, "bottom", 8L, "center", 24L)),
    14, new Choice("placement", Map.of("auto", 0L, "cut", 1L, "block", 2L, "wrap", 3L)));

  private MxlSpreadsheet() {
  }

  static boolean isMxl(Path file) throws IOException {
    try (var in = Files.newInputStream(file)) {
      byte[] magic = in.readNBytes(6);
      return magic.length == 6 && magic[0] == 'M' && magic[1] == 'O' && magic[2] == 'X'
        && magic[3] == 'C' && magic[4] == 'E' && magic[5] == 'L';
    }
  }

  static Map<String, Object> read(Path file) throws IOException {
    return document(Files.readAllBytes(file)).sheet;
  }

  static void setCell(Path file, int row, int column, String text, boolean parameter, Map<String, Object> format)
    throws IOException {
    byte[] data = Files.readAllBytes(file);
    Document doc = document(data);
    Span target = doc.spans.stream().filter(item -> item.row == row && item.column == column)
      .findFirst().orElseThrow(() -> new IllegalArgumentException("Ячейка не найдена."));
    StringBuilder body = new StringBuilder(new String(data, 16, data.length - 16, StandardCharsets.UTF_8));
    // В MXL сначала идут ссылки ячеек, затем форматы и шрифты. Правим с конца, сохраняя смещения.
    int index = format.isEmpty() ? target.cell.format : setFormat(body, doc, target, format);
    if (text != null) {
      Str value = target.cell.text;
      if (value == null || target.cell.parameter != parameter) {
        throw new IllegalArgumentException(parameter ? "В этой ячейке нет параметра." : "В этой ячейке нет текста.");
      }
      body.replace(value.start, value.end, text.replace("\"", "\"\"").replace("\n", "\r\n"));
    }
    if (index != target.cell.format) {
      body.replace(target.format.start, target.format.end, Integer.toString(index));
    }
    byte[] encoded = body.toString().getBytes(StandardCharsets.UTF_8);
    byte[] out = new byte[16 + encoded.length];
    System.arraycopy(data, 0, out, 0, 16);
    System.arraycopy(encoded, 0, out, 16, encoded.length);
    Files.write(file, out);
  }

  private static int setFormat(StringBuilder body, Document doc, Span target, Map<String, Object> format) {
    Formats tables = doc.tables;
    if (tables == null || target.format.value < 0 || target.format.value > tables.count) {
      throw new IllegalArgumentException("Формат ячейки не поддерживается.");
    }
    Map<Integer, Long> fields = new TreeMap<>();
    if (target.format.value > 0) {
      List<Val> source = asList(doc.root.get(tables.start + target.cell.format));
      long flags = num(source, 0);
      for (int i = 1; i < source.size(); i++) {
        if (!(source.get(i) instanceof Num entry)) {
          throw new IllegalArgumentException("Формат ячейки не поддерживается.");
        }
        fields.put(Long.numberOfTrailingZeros(flags), entry.value);
        flags &= flags - 1;
      }
    }
    if (SpreadsheetFormat.changesFont(format)) {
      int start = tables.start + tables.count + 1;
      Integer font = (Integer) target.item.get("font");
      String entry = changedFont(doc.root, start, font, format);
      fields.put(0, (long) findOrAppend(body, doc.root, start, entry));
    }
    for (int i = 0; i < SpreadsheetFormat.SIDES.size(); i++) {
      if (!(format.get(SpreadsheetFormat.SIDES.get(i)) instanceof Number line)) {
        continue;
      }
      int index = line.intValue();
      if (index == -1) {
        fields.remove(i + 1);
      } else if (index >= doc.lines.size() || Boolean.TRUE.equals(doc.lines.get(index).get("drawing"))) {
        throw new IllegalArgumentException("Линия ячейки не найдена.");
      } else {
        fields.put(i + 1, line.longValue());
      }
    }
    CHOICES.forEach((bit, choice) -> {
      if (format.containsKey(choice.name)) {
        fields.put(bit, choice.codes.get(format.get(choice.name)));
      }
    });
    if (fields.isEmpty()) {
      return 0;
    }
    long flags = 0;
    for (int bit : fields.keySet()) {
      flags |= 1L << bit;
    }
    StringJoiner entry = new StringJoiner(",", "{", "}").add(Long.toString(flags));
    fields.values().forEach(value -> entry.add(value.toString()));
    return 1 + findOrAppend(body, doc.root, tables.start, entry.toString());
  }

  private static String changedFont(List<Val> root, int start, Integer font, Map<String, Object> format) {
    List<String> fields = new ArrayList<>();
    if (font == null) {
      // Абсолютный шрифт стандартной ячейки, сохранённый платформой в MXL.
      fields.addAll(List.of("8", "0", "959", "80", "0", "0", "0", "400", "0", "0", "0", "0", "0", "0", "0", "34",
        "\"Arial\"", "1", "100", "0"));
    } else {
      if (font < 0 || font >= num(root, start)) {
        throw new IllegalArgumentException("Шрифт ячейки не найден.");
      }
      List<Val> source = asList(root.get(start + 1 + font));
      if (!absoluteFont(source)) {
        throw new IllegalArgumentException("Изменить можно только абсолютный шрифт.");
      }
      for (Val value : source) {
        fields.add(value instanceof Str s ? quoted(s.value) : Long.toString(((Num) value).value));
      }
    }
    if (format.get("sizePt") instanceof Number size) {
      fields.set(FONT_SIZE, Long.toString(Math.round(size.doubleValue() * 10)));
    }
    if (format.get("bold") instanceof Boolean bold) {
      fields.set(FONT_WEIGHT, bold ? "700" : "400");
    }
    for (int i = 0; i < FONT_STYLES.size(); i++) {
      if (format.get(FONT_STYLES.get(i)) instanceof Boolean enabled) {
        fields.set(FIRST_FONT_STYLE + i, enabled ? "1" : "0");
      }
    }
    if (format.get("face") instanceof String face) {
      fields.set(FONT_FACE, quoted(face));
    }
    return "{" + String.join(",", fields) + "}";
  }

  private static boolean absoluteFont(List<Val> fields) {
    return fields != null && fields.size() == 20 && num(fields, 0) == 8 && num(fields, 1) == 0
      && fields.get(FONT_FACE) instanceof Str && fields.stream().allMatch(value -> value instanceof Num || value instanceof Str);
  }

  private static String quoted(String text) {
    return "\"" + text.replace("\"", "\"\"") + "\"";
  }

  private static int findOrAppend(StringBuilder body, List<Val> root, int start, String entry) {
    Num count = (Num) root.get(start);
    int end = count.end;
    for (int i = 0; i < count.value; i++) {
      Lst existing = (Lst) root.get(start + 1 + i);
      if (body.substring(existing.start, existing.end).equals(entry)) {
        return i;
      }
      end = existing.end;
    }
    body.insert(end, ",\r\n" + entry);
    body.replace(count.start, count.end, Long.toString(count.value + 1));
    return (int) count.value;
  }

  private static Document document(byte[] data) {
    if (data.length < 16 || data[0] != 'M' || data[1] != 'O' || data[2] != 'X'
      || data[3] != 'C' || data[4] != 'E' || data[5] != 'L') {
      throw new IllegalArgumentException("Файл не является табличным документом.");
    }
    if (data[6] == 0 && data[7] == 0 && data[8] == 0 && data[9] == 0 && data[10] == 0
      && (data[11] == 6 || data[11] == 7)) {
      throw new IllegalArgumentException("Файл сохранён в формате 1С 7.7. Его открывает конфигуратор.");
    }
    int versionHigh = (data[7] & 0xff) | ((data[8] & 0xff) << 8);
    int versionLow = (data[9] & 0xff) | ((data[10] & 0xff) << 8);
    if (data[6] != 0 || versionHigh != 8 || versionLow != 1
      || (data[13] & 0xff) != 0xef || (data[14] & 0xff) != 0xbb || (data[15] & 0xff) != 0xbf) {
      throw new IllegalArgumentException("Файл табличного документа повреждён.");
    }
    String text = new String(data, 16, data.length - 16, StandardCharsets.UTF_8);
    List<Val> top = parseBody(text);
    List<Val> root = asList(top.isEmpty() ? null : top.get(0));
    if (root == null || root.size() < 5) {
      throw new IllegalArgumentException("Файл табличного документа повреждён.");
    }
    String language = first(asList(root.get(3))) instanceof Str code ? code.value : null;
    List<Span> spans = new ArrayList<>();
    Rows parsed = root.size() > ROWS_START ? parseRows(root, ROWS_START, language, spans) : null;
    if (parsed == null || parsed.rows.isEmpty()) {
      parsed = null;
      int last = Math.min(40, root.size());
      for (int start = 3; start < last; start++) {
        spans.clear();
        Rows attempt = parseRows(root, start, language, spans);
        if (attempt != null && !attempt.rows.isEmpty()) {
          parsed = attempt;
          break;
        }
      }
    }
    if (parsed == null) {
      throw new IllegalArgumentException("В файле не нашлось строк табличного документа.");
    }
    Formats tables = findFormats(root, parsed.end);
    List<Map<String, Object>> formats = tables == null ? new ArrayList<>() : tables.formats;
    int rowCount = (int) num(root, parsed.end + 1);
    for (Map<String, Object> row : parsed.rows) {
      rowCount = Math.max(rowCount, ((Number) row.get("index")).intValue() + 1);
    }
    List<Map<String, Object>> merges = List.of();
    for (int i = parsed.end; i < root.size(); i++) {
      List<Map<String, Object>> found = mergesFrom(root.get(i));
      if (found != null) {
        merges = found;
        break;
      }
    }
    List<Map<String, Object>> sets = columnSets(root, parsed);
    Map<String, Object> sheet = new LinkedHashMap<>();
    Map<String, Object> defaultFormat = formatFrom(asList(root.get(4)));
    if (!defaultFormat.isEmpty()) {
      int index = formats.indexOf(defaultFormat);
      if (index < 0) {
        index = formats.size();
        formats.add(defaultFormat);
      }
      sheet.put("defaultFormatIndex", index + 1);
    }
    sheet.put("rowCount", rowCount);
    sheet.put("rows", parsed.rows);
    sheet.put("columnSets", sets);
    sheet.put("formats", formats);
    sheet.put("fonts", tables == null ? List.of() : tables.fonts);
    List<Map<String, Object>> lines = findLines(root);
    sheet.put("lines", lines);
    sheet.put("merges", merges);
    sheet.put("areas", areasFrom(root));
    sheet.put("drawings", List.of());
    if (tables == null) {
      spans.forEach(span -> span.item.put("formatEditable", false));
    } else {
      SpreadsheetRead.resolveFormats(sheet);
    }
    return new Document(sheet, spans, root, tables, lines);
  }

  private static List<Val> parseBody(String text) {
    List<Lst> stack = new ArrayList<>();
    stack.add(new Lst(new ArrayList<>(), 0, text.length()));
    int n = text.length();
    int i = 0;
    while (i < n) {
      char ch = text.charAt(i);
      if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n' || ch == ',') {
        i += 1;
        continue;
      }
      if (ch == '{') {
        stack.add(new Lst(new ArrayList<>(), i, 0));
        i += 1;
        continue;
      }
      if (ch == '}') {
        if (stack.size() < 2) {
          throw new IllegalArgumentException("Файл табличного документа повреждён.");
        }
        Lst done = stack.removeLast();
        stack.getLast().items.add(new Lst(done.items, done.start, i + 1));
        i += 1;
        continue;
      }
      if (ch == '"') {
        StringBuilder s = new StringBuilder();
        i += 1;
        int rawStart = i;
        while (true) {
          if (i >= n) {
            throw new IllegalArgumentException("Файл табличного документа повреждён.");
          }
          if (text.charAt(i) == '"') {
            if (i + 1 < n && text.charAt(i + 1) == '"') {
              s.append('"');
              i += 2;
              continue;
            }
            break;
          }
          s.append(text.charAt(i));
          i += 1;
        }
        int rawEnd = i;
        i += 1;
        // В MXL каждый LF записан как CRLF, в том числе после исходного CR.
        stack.getLast().items.add(new Str(s.toString().replace("\r\n", "\n"), rawStart, rawEnd));
        continue;
      }
      int start = i;
      while (i < n && " \t\r\n,{}".indexOf(text.charAt(i)) < 0) {
        i += 1;
      }
      String token = text.substring(start, i);
      if (token.matches("-?\\d+")) {
        try {
          stack.getLast().items.add(new Num(Long.parseLong(token), start, i));
          continue;
        } catch (NumberFormatException ignored) {
          // слишком длинное число остаётся атомом
        }
      }
      stack.getLast().items.add(new Atom(token));
    }
    if (stack.size() != 1) {
      throw new IllegalArgumentException("Файл табличного документа повреждён.");
    }
    return stack.getFirst().items;
  }

  private static Rows parseRows(List<Val> root, int start, String language, List<Span> spans) {
    Long nrows = numAt(root, start);
    if (nrows == null || nrows < 0 || nrows > 1_000_000) {
      return null;
    }
    int i = start + 1;
    List<Map<String, Object>> rows = new ArrayList<>();
    long prev = -1;
    for (long r = 0; r < nrows; r++) {
      Long index = numAt(root, i);
      Long format = numAt(root, i + 1);
      Long ncells = numAt(root, i + 2);
      if (index == null || format == null || ncells == null || index <= prev || ncells < 0 || ncells > 100_000) {
        return null;
      }
      prev = index;
      i += 3;
      List<Map<String, Object>> cells = new ArrayList<>();
      for (long c = 0; c < ncells; c++) {
        Long column = numAt(root, i);
        List<Val> cellFields = asList(i + 1 < root.size() ? root.get(i + 1) : null);
        if (column == null || column < 0 || cellFields == null) {
          return null;
        }
        CellText cell = cellText(cellFields, language);
        if (cell != null && (cell.text != null || cell.format > 0 || !cell.detail.isEmpty())) {
          Map<String, Object> item = new LinkedHashMap<>();
          item.put("column", column.intValue());
          item.put("text", cell.text == null ? "" : cell.text.value);
          item.put("formatIndex", cell.format);
          item.put("parameter", cell.parameter);
          if (!cell.detail.isEmpty()) {
            item.put("detail", cell.detail);
          }
          item.put("editable", cell.text != null);
          cells.add(item);
          if (cellFields.get(1) instanceof Num ref) {
            spans.add(new Span(index.intValue(), column.intValue(), cell, ref, item));
          } else {
            item.put("formatEditable", false);
          }
        }
        i += 2;
      }
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("index", index.intValue());
      row.put("formatIndex", Math.max(0, format.intValue()));
      row.put("cells", cells);
      rows.add(row);
    }
    return new Rows(rows, i);
  }

  private static CellText cellText(List<Val> fields, String language) {
    if (fields.size() < 2 || !(fields.get(0) instanceof Num marker)) {
      return null;
    }
    int format = (int) Math.max(0, fields.get(1) instanceof Num n ? n.value : 0);
    Str text = null;
    int next = 2;
    if (hasBit(marker.value, 1) && next < fields.size() && fields.get(next) instanceof Lst typed
      && typed.items.size() >= 2 && typed.items.get(0) instanceof Str kind && "S".equals(kind.value)
      && typed.items.get(1) instanceof Str value) {
      text = value;
      next += 1;
    } else if (hasBit(marker.value, 1)) {
      next += 1;
    }
    if (hasBit(marker.value, 2)) {
      next += 1;
    }
    String detail = "";
    if (hasBit(marker.value, 3) && next < fields.size()) {
      if (fields.get(next) instanceof Str name) {
        detail = name.value;
      }
      next += 1;
    }
    if (hasBit(marker.value, 4) && next < fields.size() && fields.get(next) instanceof Lst localized) {
      // Для имени параметра 1С оставляет код языка пустым, для текста и шаблона пишет код или «#».
      for (int i = 2; i < localized.items.size(); i++) {
        if (localized.items.get(i) instanceof Lst pair && pair.items.size() == 2
          && pair.items.get(0) instanceof Str code && pair.items.get(1) instanceof Str value
          && (code.value.isEmpty() || code.value.equals(language))) {
          return new CellText(value, format, code.value.isEmpty(), detail);
        }
      }
    }
    return new CellText(text, format, false, detail);
  }

  private static Formats findFormats(List<Val> root, int start) {
    for (int i = start; i + 1 < root.size(); i++) {
      Long n = asNum(root.get(i));
      if (n == null || n < 0 || n >= root.size() - i - 1) {
        continue;
      }
      // Даже если в листе ещё нет форматов, их счётчик следует за областью печати
      // и десятью числовыми параметрами страниц.
      if (n == 0 && (i < start + 11 || !(root.get(i - 11) instanceof Lst area) || area.items.size() != 6
        || !(area.items.get(5) instanceof Atom) || !root.subList(i - 10, i).stream().allMatch(Num.class::isInstance))) {
        continue;
      }
      boolean entriesOk = true;
      for (int k = 0; k < n; k++) {
        List<Val> fields = asList(root.get(i + 1 + k));
        Long flags = asNum(first(fields));
        // После маски формата хранится по одному значению на каждый установленный бит.
        if (flags == null || Long.bitCount(flags) != fields.size() - 1) {
          entriesOk = false;
          break;
        }
      }
      if (!entriesOk) {
        continue;
      }
      int j = i + n.intValue() + 1;
      Long m = asNum(root.get(j));
      if (m == null || m < 0 || m >= root.size() - j) {
        continue;
      }
      boolean fontsOk = true;
      for (int k = 0; k < m; k++) {
        Long tag = asNum(first(asList(root.get(j + 1 + k))));
        if (tag == null || (tag != 6 && tag != 7 && tag != 8)) {
          fontsOk = false;
          break;
        }
      }
      if (!fontsOk) {
        continue;
      }
      List<Map<String, Object>> formats = new ArrayList<>();
      for (int k = 0; k < n; k++) {
        formats.add(formatFrom(asList(root.get(i + 1 + k))));
      }
      List<Map<String, Object>> fonts = new ArrayList<>();
      for (int k = 0; k < m; k++) {
        fonts.add(fontFrom(asList(root.get(j + 1 + k))));
      }
      return new Formats(formats, fonts, i, n.intValue());
    }
    return null;
  }

  private static Map<String, Object> formatFrom(List<Val> fields) {
    Map<String, Object> format = new LinkedHashMap<>();
    if (fields == null || fields.isEmpty() || !(fields.get(0) instanceof Num flags) || flags.value < 0) {
      return format;
    }
    long bits = flags.value;
    for (int i = 1; i < fields.size() && bits != 0; i++) {
      int bit = Long.numberOfTrailingZeros(bits);
      bits &= bits - 1;
      Long value = asNum(fields.get(i));
      if (value == null || value < 0) {
        continue;
      }
      switch (bit) {
        case 0 -> format.put("font", value.intValue());
        case 1, 2, 3, 4 -> format.put(SpreadsheetFormat.SIDES.get(bit - 1), value.intValue());
        case 6 -> format.put("height", value.intValue());
        case 7 -> format.put("width", value.intValue());
        default -> {
          Choice choice = CHOICES.get(bit);
          if (choice != null) {
            choice.codes.forEach((name, code) -> {
              if (code.equals(value)) {
                format.put(choice.name, name);
              }
            });
          }
        }
      }
    }
    return format;
  }

  private static Map<String, Object> fontFrom(List<Val> fields) {
    if (!absoluteFont(fields)) {
      return Map.of("editable", false);
    }
    Map<String, Object> font = new LinkedHashMap<>();
    font.put("face", ((Str) fields.get(FONT_FACE)).value);
    font.put("sizePt", num(fields, FONT_SIZE) / 10.0);
    font.put("bold", num(fields, FONT_WEIGHT) >= 600);
    for (int i = 0; i < FONT_STYLES.size(); i++) {
      font.put(FONT_STYLES.get(i), num(fields, FIRST_FONT_STYLE + i) != 0);
    }
    return font;
  }

  private static List<Map<String, Object>> findLines(List<Val> root) {
    for (Val field : root) {
      List<Val> items = asList(field);
      Long n = items == null ? null : asNum(items.isEmpty() ? null : items.get(0));
      if (items == null || n == null || n < 1 || items.size() != 1 + 3 * n) {
        continue;
      }
      List<Map<String, Object>> lines = new ArrayList<>();
      boolean ok = true;
      for (int k = 0; k < n; k++) {
        Map<String, Object> line = lineFrom(asList(items.get(2 + 3 * k)));
        if (line == null) {
          ok = false;
          break;
        }
        lines.add(line);
      }
      if (ok) {
        return lines;
      }
    }
    return List.of();
  }

  private static Map<String, Object> lineFrom(List<Val> fields) {
    if (fields == null || num(fields, 0) != 4 || num(fields, 1) != 0) {
      return null;
    }
    int kind = (int) Math.max(0, num(fields, 3));
    int thickness = (int) Math.max(0, num(fields, 4));
    boolean drawing = fields.size() > 6 && fields.get(6) instanceof Atom type && DRAWING_LINE_TYPE.equals(type.value);
    String style = switch (kind) {
      case 0 -> "none";
      case 1 -> "solid";
      case 2 -> drawing ? "dashed" : "dotted";
      case 3 -> drawing ? "dotted" : "double";
      case 4 -> drawing ? "dotted" : "thinDashed";
      case 5 -> drawing ? "dotted" : "thickDashed";
      case 6 -> "largeDashed";
      default -> "dashed";
    };
    Map<String, Object> line = new LinkedHashMap<>();
    line.put("style", thickness == 0 ? "none" : style);
    line.put("width", thickness);
    if (drawing) {
      line.put("drawing", true);
    }
    return line;
  }

  private static List<Map<String, Object>> mergesFrom(Val value) {
    List<Val> fields = asList(value);
    Long n = fields == null || fields.isEmpty() ? null : asNum(fields.get(0));
    if (fields == null || n == null || n <= 0 || fields.size() != n + 1) {
      return null;
    }
    List<Map<String, Object>> merges = new ArrayList<>();
    for (int i = 1; i < fields.size(); i++) {
      List<Val> rect = asList(fields.get(i));
      if (rect == null || rect.size() != 5) {
        return null;
      }
      long[] nums = new long[5];
      for (int k = 0; k < 5; k++) {
        Long part = asNum(rect.get(k));
        if (part == null) {
          return null;
        }
        nums[k] = part;
      }
      if (nums[4] != 0 || nums[0] < 0 || nums[1] < 0 || nums[2] < nums[0] || nums[3] < nums[1]) {
        continue;
      }
      Map<String, Object> merge = new LinkedHashMap<>();
      merge.put("row", (int) nums[1]);
      merge.put("column", (int) nums[0]);
      merge.put("rowSpan", (int) (nums[3] - nums[1] + 1));
      merge.put("colSpan", (int) (nums[2] - nums[0] + 1));
      merges.add(merge);
    }
    return merges.isEmpty() ? null : merges;
  }

  private static List<Map<String, Object>> areasFrom(List<Val> root) {
    for (Val field : root) {
      List<Val> items = asList(field);
      Long count = items == null || items.isEmpty() ? null : asNum(items.get(0));
      if (items == null || count == null || count <= 0 || items.size() != 1 + count * 2) {
        continue;
      }
      List<Map<String, Object>> areas = new ArrayList<>();
      boolean ok = true;
      for (int k = 0; k < count; k++) {
        if (!(items.get(1 + k * 2) instanceof Str name) || !(items.get(2 + k * 2) instanceof Lst body)) {
          ok = false;
          break;
        }
        if (num(body.items, 0) == 2) {
          continue; // Именованный рисунок.
        }
        List<Val> rect = body.items.size() > 1 ? asList(body.items.get(1)) : null;
        if (rect == null || rect.size() < 5) {
          ok = false;
          break;
        }
        Long type = asNum(rect.get(0));
        Long beginColumn = asNum(rect.get(1));
        Long beginRow = asNum(rect.get(2));
        Long endColumn = asNum(rect.get(3));
        Long endRow = asNum(rect.get(4));
        if (type == null || beginColumn == null || beginRow == null || endColumn == null || endRow == null) {
          ok = false;
          break;
        }
        Map<String, Object> area = new LinkedHashMap<>();
        area.put("name", name.value);
        area.put("kind", areaKind(type, beginColumn, endColumn, beginRow, endRow));
        area.put("beginRow", beginRow.intValue());
        area.put("endRow", endRow.intValue());
        area.put("beginColumn", beginColumn.intValue());
        area.put("endColumn", endColumn.intValue());
        if (rect.size() > 5 && rect.get(5) instanceof Atom id && !DEFAULT_COLUMNS_ID.equals(id.value)) {
          area.put("columnsId", id.value);
        }
        areas.add(area);
      }
      if (ok) {
        return areas;
      }
    }
    return List.of();
  }

  private static String areaKind(long type, long beginColumn, long endColumn, long beginRow, long endRow) {
    if (type == 2 || (beginRow < 0 && endRow < 0)) {
      return "columns";
    }
    if (beginColumn < 0 && endColumn < 0) {
      return "rows";
    }
    return "rectangle";
  }

  private static List<Map<String, Object>> columnSets(List<Val> root, Rows parsed) {
    List<Map<String, Object>> sets = new ArrayList<>();
    int start = parsed.end;
    sets.add(columnSet(start < root.size() ? asList(root.get(start)) : null));
    // После основного набора и высоты листа идут дополнительные наборы и пары «строка, номер набора».
    int pos = start + 2;
    long count = num(root, pos++);
    if (count <= 0 || count >= root.size() - pos) {
      return sets;
    }
    for (int i = 0; i < count; i++) {
      sets.add(columnSet(asList(root.get(pos++))));
    }
    Map<Integer, Object> byRow = new LinkedHashMap<>();
    long assignments = num(root, pos++);
    for (int i = 0; i < assignments && pos + 1 < root.size(); i++) {
      int row = (int) num(root, pos++);
      int index = (int) num(root, pos++);
      if (index >= 0 && index < count) {
        byRow.put(row, sets.get(index + 1).get("id"));
      }
    }
    for (Map<String, Object> row : parsed.rows) {
      Object id = byRow.get(row.get("index"));
      if (id != null) {
        row.put("columnsId", id);
      }
    }
    return sets;
  }

  private static Map<String, Object> columnSet(List<Val> group) {
    Map<String, Object> set = new LinkedHashMap<>();
    List<Map<String, Object>> columns = new ArrayList<>();
    set.put("columns", columns);
    if (group == null || group.size() < 4 || !(group.get(3) instanceof Num pairs)
      || pairs.value < 0 || group.size() != 4 + pairs.value * 2) {
      set.put("size", 0);
      return set;
    }
    if (group.get(2) instanceof Atom id && !DEFAULT_COLUMNS_ID.equals(id.value)) {
      set.put("id", id.value);
    }
    set.put("size", group.get(0) instanceof Num size ? Math.max(0, size.value) : 0);
    for (int k = 0; k < pairs.value; k++) {
      Long column = asNum(group.get(4 + k * 2));
      Long format = asNum(group.get(5 + k * 2));
      if (column == null || format == null) {
        set.put("size", 0);
        set.put("columns", List.of());
        return set;
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("column", column.intValue());
      item.put("formatIndex", format.intValue());
      columns.add(item);
    }
    return set;
  }

  private static boolean hasBit(long flags, int bit) {
    if (flags <= 0 || bit < 0 || bit > 62) {
      return false;
    }
    return ((flags / (1L << bit)) % 2) == 1;
  }

  private static Long numAt(List<Val> root, int index) {
    return index >= 0 && index < root.size() ? asNum(root.get(index)) : null;
  }

  private static Long asNum(Val value) {
    return value instanceof Num num ? num.value : null;
  }

  private static List<Val> asList(Val value) {
    return value instanceof Lst list ? list.items : null;
  }

  private static Val first(List<Val> items) {
    return items == null || items.isEmpty() ? null : items.get(0);
  }

  private static long num(List<Val> fields, int index) {
    if (fields == null || index >= fields.size() || !(fields.get(index) instanceof Num num)) {
      return 0;
    }
    return num.value;
  }

  private record Choice(String name, Map<String, Long> codes) {
  }

  private record Num(long value, int start, int end) implements Val {
  }

  private record Str(String value, int start, int end) implements Val {
  }

  private record Atom(String value) implements Val {
  }

  private record Lst(List<Val> items, int start, int end) implements Val {
  }

  private sealed interface Val permits Num, Str, Atom, Lst {
  }

  private record Span(int row, int column, CellText cell, Num format, Map<String, Object> item) {
  }

  private record Document(Map<String, Object> sheet, List<Span> spans, List<Val> root, Formats tables,
                          List<Map<String, Object>> lines) {
  }

  private record Rows(List<Map<String, Object>> rows, int end) {
  }

  private record Formats(List<Map<String, Object>> formats, List<Map<String, Object>> fonts,
                         int start, int count) {
  }

  private record CellText(Str text, int format, boolean parameter, String detail) {
  }
}
