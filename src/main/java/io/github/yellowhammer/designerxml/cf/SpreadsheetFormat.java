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

import io.github.yellowhammer.designerxml.cf.XmlGranularPatch.Replacement;
import io.github.yellowhammer.designerxml.cf.XmlTextRegions.Element;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;

/** Форматы и шрифты разделяются ячейками. Меняется только ссылка в выбранной ячейке. */
final class SpreadsheetFormat {

  private static final Set<String> FONT_PROPERTIES = Set.of("face", "sizePt", "bold", "italic", "underline", "strikeout");
  static final List<String> SIDES = List.of("leftBorder", "topBorder", "rightBorder", "bottomBorder");
  private static final List<String> ORDER = List.of("font", "border", "leftBorder", "topBorder", "rightBorder",
    "bottomBorder", "borderColor", "height", "width", "autoWidthCalculation", "widthWeightFactor",
    "horizontalAlignment", "verticalAlignment", "textColor", "backColor", "patternColor", "pattern", "textPlacement");

  private final String xml;
  private final Element sheet;
  private final List<Replacement> patches;
  private final List<Element> formats;
  private final String prefix;
  private final String separator;

  SpreadsheetFormat(String xml, Element sheet, List<Replacement> patches) {
    this.xml = xml;
    this.sheet = sheet;
    this.patches = patches;
    formats = sheet.children("format");
    prefix = sheet.name.substring(0, sheet.name.length() - sheet.local.length());
    separator = XmlGranularPatch.fileEol(xml) + XmlGranularPatch.currentLineIndent(xml, sheet.children.getLast().start);
  }

  static void validate(String name, Object value) {
    boolean valid = switch (name) {
      case "face" -> value instanceof String face && !face.isBlank() && face.chars().noneMatch(Character::isISOControl);
      case "sizePt" -> value instanceof Number n && n.doubleValue() >= 0 && n.doubleValue() * 10 <= Integer.MAX_VALUE
        && BigDecimal.valueOf(n.doubleValue()).stripTrailingZeros().scale() <= 1;
      case "bold", "italic", "underline", "strikeout" -> value instanceof Boolean;
      case "placement" -> value instanceof String && Set.of("auto", "cut", "block", "wrap").contains(value);
      case "hAlign" -> value instanceof String && Set.of("auto", "left", "center", "right", "justify").contains(value);
      case "vAlign" -> value instanceof String && Set.of("top", "center", "bottom").contains(value);
      case "leftBorder", "topBorder", "rightBorder", "bottomBorder" -> value instanceof Number n
        && n.doubleValue() == n.intValue() && n.intValue() >= -1;
      default -> false;
    };
    if (!valid) {
      throw new IllegalArgumentException("Недопустимое свойство ячейки или его значение: " + name);
    }
  }

  static <T> T inherited(IntFunction<T> property, Integer cell, Integer row, Integer column, Integer sheet) {
    for (Integer index : new Integer[] {cell, row, column, sheet}) {
      if (index != null && index > 0) {
        T value = property.apply(index);
        if (value != null) {
          return value;
        }
      }
    }
    return null;
  }

  static boolean changesFont(Map<String, Object> format) {
    return format.keySet().stream().anyMatch(FONT_PROPERTIES::contains);
  }

  void edit(Element row, Element cell, SpreadsheetRead.Change change) {
    String index = Integer.toString(formatIndex(row, cell, change));
    Element target = cell.child("f");
    if (target != null) {
      patches.add(new Replacement(target.openEnd, target.closeStart, index));
    } else {
      String indent = XmlGranularPatch.currentLineIndent(xml, cell.start);
      String tag = "<" + prefix + "f>" + index + "</" + prefix + "f>";
      patches.add(new Replacement(cell.openEnd, cell.openEnd, XmlGranularPatch.fileEol(xml) + indent + "\t" + tag));
    }
  }

  private int formatIndex(Element row, Element cell, SpreadsheetRead.Change change) {
    int index = index(cell, "f");
    Element source = index == 0 ? null : formats.get(index - 1);
    Map<String, String> fields = source == null ? new LinkedHashMap<>() : fields(source);
    Map<String, Object> changes = change.format();
    if (changesFont(changes)) {
      Integer font = inherited(i -> {
        String value = formats.get(i - 1).value("font").trim();
        return value.isEmpty() ? null : Integer.valueOf(value);
      }, index, index(row, "formatIndex"), columnFormat(row, change.column()), index(sheet, "defaultFormatIndex"));
      put(fields, "font", font(font, changes));
    }
    if (SIDES.stream().anyMatch(changes::containsKey)) {
      borders(fields, source, changes);
    }
    if (changes.get("hAlign") instanceof String horizontal) {
      put(fields, "horizontalAlignment", capitalize(horizontal));
    }
    if (changes.get("vAlign") instanceof String vertical) {
      put(fields, "verticalAlignment", capitalize(vertical));
    }
    if (changes.get("placement") instanceof String placement) {
      put(fields, "textPlacement", capitalize(placement));
    }
    if (fields.isEmpty()) {
      return 0;
    }
    for (int i = 0; i < formats.size(); i++) {
      if (fields.equals(fields(formats.get(i)))) {
        return i + 1;
      }
    }
    var block = new StringBuilder("<").append(prefix).append("format>");
    fields.entrySet().stream().sorted(Comparator.comparingInt(field -> {
      int order = ORDER.indexOf(field.getKey());
      return order < 0 ? ORDER.size() : order;
    })).forEach(field -> block.append(separator).append('\t').append(field.getValue()));
    block.append(separator).append("</").append(prefix).append("format>");
    int at = formats.isEmpty() ? sheet.children.getLast().end : formats.getLast().end;
    patches.add(new Replacement(at, at, separator + block));
    return formats.size() + 1;
  }

  private int columnFormat(Element row, int column) {
    for (Element set : sheet.children("columns")) {
      if (set.value("id").equals(row.value("columnsID"))) {
        for (Element item : set.children("columnsItem")) {
          if (index(item, "index") == column) {
            return index(item.child("column"), "formatIndex");
          }
        }
      }
    }
    return 0;
  }

  private static int index(Element parent, String name) {
    String value = parent.value(name).trim();
    return value.isEmpty() ? 0 : Integer.parseInt(value);
  }

  private Map<String, String> fields(Element format) {
    Map<String, String> fields = new LinkedHashMap<>();
    for (Element child : format.children) {
      fields.put(child.local, xml.substring(child.start, child.end));
    }
    return fields;
  }

  private void put(Map<String, String> fields, String name, Object value) {
    String tag = prefix + name;
    fields.put(name, "<" + tag + ">" + value + "</" + tag + ">");
  }

  private void borders(Map<String, String> fields, Element source, Map<String, Object> changes) {
    List<Element> lines = sheet.children("line");
    if (fields.remove("border") != null) {
      for (String side : SIDES) {
        put(fields, side, index(source, "border"));
      }
    }
    for (String side : SIDES) {
      if (changes.get(side) instanceof Number line) {
        int i = line.intValue();
        if (i < 0) {
          fields.remove(side);
        } else {
          Element style = i < lines.size() ? lines.get(i).child("style") : null;
          if (style == null || !"SpreadsheetDocumentCellLineType".equals(style.type)) {
            throw new IllegalArgumentException("Линия ячейки не найдена.");
          }
          put(fields, side, i);
        }
      }
    }
  }

  private int font(Integer index, Map<String, Object> changes) {
    List<Element> fonts = sheet.children("font");
    Map<String, String> attributes = new LinkedHashMap<>();
    if (index == null) {
      attributes.put("faceName", "Arial");
      attributes.put("height", "8");
      attributes.put("bold", "false");
      attributes.put("italic", "false");
      attributes.put("underline", "false");
      attributes.put("strikeout", "false");
      attributes.put("kind", "Absolute");
      attributes.put("scale", "100");
    } else {
      attributes.putAll(fonts.get(index).attributes);
      if (!"Absolute".equals(attributes.get("kind"))) {
        throw new IllegalArgumentException("Шрифт ячейки задан стилем.");
      }
    }
    for (String name : FONT_PROPERTIES) {
      Object value = changes.get(name);
      if (value instanceof Number size) {
        attributes.put("height", BigDecimal.valueOf(size.doubleValue()).stripTrailingZeros().toPlainString());
      } else if (value != null) {
        attributes.put("face".equals(name) ? "faceName" : name, value.toString());
      }
    }
    for (int i = 0; i < fonts.size(); i++) {
      if (attributes.equals(fonts.get(i).attributes)) {
        return i;
      }
    }
    var tag = new StringBuilder("<").append(prefix).append("font");
    attributes.forEach((name, value) -> tag.append(' ').append(name).append("=\"")
      .append(ScaffoldPropertyEdit.escape(value).replace("\"", "&quot;")).append('"'));
    tag.append("/>");
    int at = formats.isEmpty() ? sheet.children.getLast().end : formats.getFirst().start;
    patches.add(new Replacement(at, at, formats.isEmpty() ? separator + tag : tag + separator));
    return fonts.size();
  }

  private static String capitalize(String value) {
    return Character.toUpperCase(value.charAt(0)) + value.substring(1);
  }
}
