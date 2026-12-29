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
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamException;

import io.github.yellowhammer.edt.EdtObjectReader;
import io.github.yellowhammer.edt.EdtObjectReader.EdtNode;
import io.github.yellowhammer.edt.EdtObjectRegions;
import io.github.yellowhammer.edt.EdtObjectRegions.Region;

/**
 * Составные свойства формы. Клиент получает только типизированные значения, без путей XML.
 * Границы изменяемых полей определяются заново по исходному документу перед записью.
 */
public final class FormNestedProperty {

  /** Номер строки внутри коллекции, назначение, уточнение (язык или роль), вид редактора и значение. */
  public record Field(int row, String name, String detail, String kind, String value) {
    private Field withValue(String replacement) {
      return new Field(row, name, detail, kind, replacement);
    }
  }

  /** Состояние до редактирования и новые значения в том же порядке. */
  public record Change(List<Field> before, List<String> values) {
    public void verify(List<Field> written) {
      if (written == null || !expected().equals(written)) {
        throw new IllegalStateException("После записи изменился состав или значение полей свойства");
      }
    }

    private List<Field> expected() {
      if (before == null || before.isEmpty() || values == null || values.size() != before.size()) {
        throw new IllegalArgumentException("Не совпадает количество полей составного свойства");
      }
      var fields = new ArrayList<Field>();
      for (int i = 0; i < before.size(); i++) {
        fields.add(before.get(i).withValue(values.get(i)));
      }
      return fields;
    }
  }

  /** Участок исходного текста для замены. */
  public record Patch(int start, int end, String text) {
  }

  private record Target(Field field, EdtNode node, String attribute, String missing) {
  }

  private static final Set<String> PROPERTIES = Set.of(
      "ChoiceList", "ChoiceParameters", "ChoiceParameterLinks", "TypeLink", "Border",
      "MinValue", "MaxValue", "Period", "UserVisible", "Parameter", "AssociatedTableElementId",
      "BeginOfRepresentationPeriod", "EndOfRepresentationPeriod", "MobileDeviceCommandBarContent",
      "RowFilter", "TopLevelParent", "AvailableTypes");
  private static final Set<String> BORDERS = Set.of("WithoutBorder", "Single", "Double", "Embossed",
      "Indented", "Underline", "DoubleUnderline", "Rounded", "Overline");

  private FormNestedProperty() {
  }

  static void readDesigner(byte[] xml, FormContentDto form) {
    try {
      EdtNode root = EdtObjectReader.parse(new String(xml, StandardCharsets.UTF_8));
      form.nestedProperties = read(root, false);
      var items = new LinkedHashMap<String, EdtNode>();
      index(root, items);
      fill(form.items, items);
    } catch (IOException error) {
      throw new IllegalArgumentException("Не удалось прочитать составные свойства формы", error);
    }
  }

  private static void index(EdtNode parent, Map<String, EdtNode> items) {
    for (EdtNode child : parent.children()) {
      if ("ChildItems".equals(child.kind())) {
        index(child, items);
      } else if (child.attributes().containsKey("id") && child.attributes().containsKey("name")) {
        items.put(child.attributes().get("id"), child);
        index(child, items);
      }
    }
  }

  private static void fill(List<FormItemDto> items, Map<String, EdtNode> nodes) {
    for (FormItemDto item : items) {
      EdtNode node = nodes.get(item.id);
      if (node != null && node.attributes().get("name").equals(item.name)) {
        item.nestedProperties = read(node, false);
      }
      fill(item.items, nodes);
    }
  }

  /** Одно свойство в 1C:EDT может занимать несколько одноимённых узлов в extInfo. */
  public static Map<String, List<Field>> read(EdtNode node, boolean edt) {
    var result = new LinkedHashMap<String, List<Field>>();
    targets(node, edt).forEach((key, list) -> result.put(key, list.stream().map(Target::field).toList()));
    return result;
  }

  private static Map<String, List<Target>> targets(EdtNode owner, boolean edt) {
    var result = new LinkedHashMap<String, List<Target>>();
    collect(owner, edt, result);
    documentParameter(owner, edt, result);
    if (edt) {
      for (EdtNode info : owner.list("extInfo")) {
        collect(info, true, result);
      }
    }
    return result;
  }

  // Вид документа хранится в параметре кнопки, даже когда у нескольких кнопок одна команда.
  private static final Pattern CREATE_BY_PARAMETER = Pattern.compile(
      "Form\\.(?:Item\\.[^.]+\\.)?StandardCommand\\.CreateByParameter");
  private static final Pattern DOCUMENT_NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_]*");

  private static void documentParameter(EdtNode button, boolean edt, Map<String, List<Target>> result) {
    if (!(edt ? "form:Button".equals(button.attributes().get("xsi:type")) : "Button".equals(button.kind()))
        || !CREATE_BY_PARAMETER.matcher(button.property(edt ? "commandName" : "CommandName")).matches()) {
      return;
    }
    List<EdtNode> parameters = button.list(edt ? "parameter" : "Parameter");
    EdtNode parameter = parameters.isEmpty() ? null : parameters.getFirst();
    String document = "";
    if (parameter != null) {
      // Не предлагать замену целого узла для незнакомого или составного типа.
      String type = edt ? "core:TypeDescriptionValue" : "v8:TypeDescription";
      if (parameters.size() != 1 || !type.equals(parameter.attributes().get("xsi:type"))) {
        return;
      }
      EdtNode node = parameter;
      for (String tag : edt ? List.of("value", "types") : List.of("Type")) {
        if (node.children().size() != 1 || !tag.equals(node.children().getFirst().kind())) {
          return;
        }
        node = node.children().getFirst();
      }
      String prefix = edt ? "DocumentRef." : "cfg:DocumentRef.";
      if (!node.value().startsWith(prefix) || !node.children().isEmpty()) {
        return;
      }
      document = node.value().substring(prefix.length());
      if (!DOCUMENT_NAME.matcher(document).matches()) {
        return;
      }
    }
    Field field = new Field(0, "document", "", "document", document);
    result.put("Parameter", List.of(new Target(field, parameter, null, null)));
  }

  private static Patch documentPatch(String xml, Region owner, EdtNode button, Target target, String name, boolean edt)
      throws XMLStreamException {
    if (name == null || !name.isEmpty() && !DOCUMENT_NAME.matcher(name).matches()) {
      throw new IllegalArgumentException("Недопустимое имя документа");
    }
    if (target.node != null) {
      Region parameter = locate(xml, owner, button, target.node);
      if (name.isEmpty()) {
        int start = EdtObjectRegions.lineStart(xml, parameter.start());
        if (start > 0 && xml.substring(start, parameter.start()).isBlank()) {
          start -= start > 1 && xml.charAt(start - 2) == '\r' ? 2 : 1;
        } else {
          start = parameter.start();
        }
        return new Patch(start, parameter.end(), "");
      }
      Region type = edt ? EdtObjectRegions.childRegion(xml,
          EdtObjectRegions.childRegion(xml, parameter, "value"), "types")
          : EdtObjectRegions.childRegion(xml, parameter, "Type");
      return content(xml, type, (edt ? "DocumentRef." : "cfg:DocumentRef.") + name, false);
    }
    Region command = EdtObjectRegions.childRegion(xml, owner, edt ? "commandName" : "CommandName");
    String indent = xml.substring(EdtObjectRegions.lineStart(xml, command.start()), command.start());
    String line = XmlGranularPatch.fileEol(xml) + (indent.isBlank() ? indent : "");
    String body;
    if (edt) {
      String core = xml.contains("xmlns:core=") ? "" : " xmlns:core=\"http://g5.1c.ru/v8/dt/mcore\"";
      body = "<parameter" + core + " xsi:type=\"core:TypeDescriptionValue\">" + line + "  <value>"
          + line + "    <types>DocumentRef." + name + "</types>" + line + "  </value>" + line + "</parameter>";
    } else {
      body = "<Parameter xsi:type=\"v8:TypeDescription\">" + line + "\t<v8:Type>cfg:DocumentRef."
          + name + "</v8:Type>" + line + "</Parameter>";
    }
    return new Patch(command.end(), command.end(), line + body);
  }

  private static void collect(EdtNode owner, boolean edt, Map<String, List<Target>> result) {
    for (EdtNode node : owner.children()) {
      String key = node.kind();
      if (edt) {
        key = Character.toUpperCase(key.charAt(0)) + key.substring(1);
      }
      if (!PROPERTIES.contains(key) || "true".equals(node.attributes().get("xsi:nil"))) {
        continue;
      }
      List<Target> fields = result.computeIfAbsent(key, ignored -> new ArrayList<>());
      int row = fields.isEmpty() ? 1 : fields.getLast().field.row + 1;
      switch (key) {
        case "ChoiceList", "ChoiceParameters", "ChoiceParameterLinks", "MobileDeviceCommandBarContent" -> {
          if (edt) {
            choice(fields, node, key, row, true);
          } else {
            for (EdtNode entry : node.children()) {
              choice(fields, entry, key, row++, false);
            }
          }
        }
        case "UserVisible" -> {
          child(fields, node, edt ? "common" : "Common", 0, "common", "", "boolean", edt ? "false" : null);
          for (EdtNode role : node.list(edt ? "for" : "Value")) {
            if (edt) {
              child(fields, role, "value", row++, "visibility", role.property("role"), "boolean", "false");
            } else {
              leaf(fields, role, row++, "visibility", role.attributes().get("name"), "boolean");
            }
          }
        }
        case "Border" -> {
          child(fields, node, "style", 0, "style", "", "border", edt ? "WithoutBorder" : null);
          if (edt) {
            child(fields, node, "width", 0, "width", "", "integer", "0");
          } else {
            attribute(fields, node, "width", 0, "integer");
          }
        }
        case "TypeLink" -> {
          path(fields, node, 0, edt);
          child(fields, node, edt ? "linkItem" : "LinkItem", 0, "linkItem", "", "integer", edt ? "0" : null);
        }
        case "Period" -> {
          for (String date : List.of("startDate", "endDate")) {
            child(fields, node, date, 0, date, "", "date", null);
          }
        }
        case "AvailableTypes" -> {
          for (EdtNode type : node.list(edt ? "types" : "Type")) {
            leaf(fields, type, row++, "type", "", "type");
          }
          for (EdtNode qualifiers : node.list(edt ? "stringQualifiers" : "StringQualifiers")) {
            child(fields, qualifiers, edt ? "length" : "Length", 0, "length", "", "integer", edt ? "0" : null);
            if (edt) {
              child(fields, qualifiers, "fixed", 0, "fixed", "", "boolean", "false");
            } else {
              child(fields, qualifiers, "AllowedLength", 0, "allowedLength", "", "lengthMode", null);
            }
          }
        }
        default -> typed(fields, node, 0, edt);
      }
      if (fields.isEmpty()) {
        result.remove(key);
      }
    }
  }

  private static void choice(List<Target> fields, EdtNode entry, String key, int row, boolean edt) {
    if ("ChoiceParameterLinks".equals(key) || "ChoiceParameters".equals(key)) {
      if (!edt && "ChoiceParameters".equals(key)) {
        attribute(fields, entry, "name", row, "name");
      } else {
        child(fields, entry, edt ? "name" : "Name", row, "name", "", "name", null);
      }
    }
    if ("ChoiceParameterLinks".equals(key)) {
      path(fields, entry, row, edt);
      child(fields, entry, edt ? "changeMode" : "ValueChange", row, "valueChange", "", "changeMode",
          edt ? "Clear" : null);
      return;
    }
    for (EdtNode item : edt ? List.of(entry) : entry.children()) {
      if (edt || "FormChoiceListDesTimeValue".equals(item.attributes().get("xsi:type"))) {
        for (EdtNode title : item.list(edt ? "presentation" : "Presentation")) {
          for (EdtNode text : edt ? List.of(title) : title.list("item")) {
            child(fields, text, edt ? "value" : "content", row, "presentation",
                text.property(edt ? "key" : "lang"), "text", null);
          }
        }
        for (EdtNode value : item.list(edt ? "value" : "Value")) {
          typed(fields, value, row, edt);
        }
      } else if ("MobileDeviceCommandBarContent".equals(key) && "Value".equals(item.kind())) {
        typed(fields, item, row, false);
      }
    }
  }

  private static void path(List<Target> fields, EdtNode entry, int row, boolean edt) {
    if (edt) {
      for (EdtNode path : entry.list("datapath")) {
        child(fields, path, "segments", row, "path", "", "dataPath", null);
      }
    } else {
      child(fields, entry, "DataPath", row, "path", "", "dataPath", null);
    }
  }

  private static void typed(List<Target> fields, EdtNode node, int row, boolean edt) {
    String type = node.attributes().getOrDefault("xsi:type", "");
    if ("form:FormChoiceListDesTimeValue".equals(type)) {
      choice(fields, node, "ChoiceList", row, true);
      return;
    }
    String kind = switch (type) {
      case "core:StringValue", "xs:string" -> "text";
      case "core:NumberValue", "xs:decimal" -> "number";
      case "core:BooleanValue", "xs:boolean" -> "boolean";
      case "core:DateValue", "xs:dateTime" -> "date";
      case "core:ReferenceValue", "xr:DesignTimeRef", "xr:MDObjectRef" -> "reference";
      case "form:AccountTypeValue", "ent:AccountType" -> "accountType";
      default -> null;
    };
    if (kind == null) {
      return;
    }
    if (edt) {
      String fallback = switch (kind) {
        case "boolean" -> "false";
        case "number" -> "0";
        case "text" -> "";
        case "accountType" -> "Active";
        default -> null;
      };
      child(fields, node, "value", row, "value", "", kind, fallback);
    } else {
      leaf(fields, node, row, "value", "", kind);
    }
  }

  private static void child(List<Target> fields, EdtNode node, String tag, int row,
      String name, String detail, String kind, String fallback) {
    List<EdtNode> children = node.list(tag);
    if (children.isEmpty() && fallback != null) {
      fields.add(new Target(new Field(row, name, detail, kind, fallback), node, null, tag));
    }
    for (EdtNode child : children) {
      leaf(fields, child, row, name, detail, kind);
    }
  }

  private static void attribute(List<Target> fields, EdtNode node, String name, int row, String kind) {
    String value = node.attributes().get(name);
    if (value != null) {
      fields.add(new Target(new Field(row, name, "", kind, value), node, name, null));
    }
  }

  private static void leaf(List<Target> fields, EdtNode node, int row, String name, String detail, String kind) {
    if (node.children().isEmpty() && !node.attributes().containsKey("xsi:nil")) {
      fields.add(new Target(new Field(row, name, detail, kind, node.value()), node, null, null));
    }
  }

  /** В отсутствие узла платформа разрешает просмотр всем. */
  public static void checkVisibility(FormItemPropertyChangeDto change) {
    var common = new Field(0, "common", "", "boolean", "true");
    if (change.value != null || change.structuredValue != null
        || !List.of(common).equals(change.nestedValue.before) || !List.of("false").equals(change.nestedValue.values)) {
      throw new IllegalArgumentException("Пользовательская видимость изменилась");
    }
  }

  static Patch designerPatch(String xml, Region owner, FormItemPropertyChangeDto change) throws IOException {
    EdtNode form = EdtObjectReader.parse(xml);
    EdtNode node = form;
    if (change.itemId != null) {
      var index = new LinkedHashMap<String, EdtNode>();
      index(form, index);
      node = index.get(change.itemId);
    }
    try {
      return patch(xml, owner, node, change, false);
    } catch (XMLStreamException error) {
      throw new IOException("Не удалось определить границы полей свойства", error);
    }
  }

  /** Границы и типы берём из текущей формы. Незнакомые узлы и соседние строки не пересобираем. */
  public static Patch patch(String xml, Region owner, EdtNode node, FormItemPropertyChangeDto change, boolean edt)
      throws XMLStreamException {
    if (node == null || change.value != null || change.structuredValue != null || change.nestedValue == null) {
      throw new IllegalArgumentException("Для составного свойства нужны только вложенные значения");
    }
    List<Target> fields = targets(node, edt).get(change.property);
    Change request = change.nestedValue;
    if (fields == null || !fields.stream().map(Target::field).toList().equals(request.before)) {
      throw new IllegalArgumentException("Составное свойство изменилось. Откройте его заново");
    }
    List<Field> expected = request.expected();
    List<Patch> patches = new ArrayList<>();
    var missing = new LinkedHashMap<Region, StringBuilder>();
    for (int i = 0; i < fields.size(); i++) {
      Target target = fields.get(i);
      if (target.field.equals(expected.get(i))) {
        continue;
      }
      String value = expected.get(i).value;
      if ("document".equals(target.field.kind)) {
        return documentPatch(xml, owner, node, target, value, edt);
      }
      validate(target.field, value);
      Region region = locate(xml, owner, node, target.node);
      String text = ScaffoldPropertyEdit.escape(value);
      if (target.missing != null) {
        missing.computeIfAbsent(region, ignored -> new StringBuilder())
            .append('<').append(target.missing).append('>').append(text)
            .append("</").append(target.missing).append('>');
      } else if (target.attribute != null) {
        var attr = Pattern.compile("\\s" + target.attribute + "\\s*=\\s*([\"'])(.*?)\\1")
            .matcher(xml).region(region.start(), xml.indexOf('>', region.start()));
        if (!attr.find()) {
          throw new IllegalArgumentException("Не найден атрибут свойства " + target.attribute);
        }
        patches.add(new Patch(attr.start(2), attr.end(2), text.replace("\"", "&quot;").replace("'", "&apos;")));
      } else {
        patches.add(content(xml, region, text, false));
      }
    }
    missing.forEach((region, text) -> patches.add(content(xml, region, text.toString(), true)));
    if (patches.isEmpty()) {
      return new Patch(owner.start(), owner.start(), "");
    }
    patches.sort(Comparator.comparingInt(Patch::start).reversed());
    int start = patches.getLast().start;
    int end = patches.getFirst().end;
    var buffer = new StringBuilder(xml.substring(start, end));
    for (Patch patch : patches) {
      buffer.replace(patch.start - start, patch.end - start, patch.text);
    }
    return new Patch(start, end, buffer.toString());
  }

  private static Region locate(String xml, Region owner, EdtNode root, EdtNode target) throws XMLStreamException {
    List<Integer> path = new ArrayList<>();
    if (!find(root, target, path)) {
      throw new IllegalArgumentException("Не найден узел свойства");
    }
    Region current = owner;
    for (int index : path) {
      var children = EdtObjectRegions.children(xml, current);
      root = root.children().get(index);
      if (index >= children.size() || !root.kind().equals(children.get(index).name())) {
        throw new IllegalArgumentException("Не удалось сопоставить узлы свойства");
      }
      current = children.get(index).region();
    }
    return current;
  }

  private static boolean find(EdtNode parent, EdtNode target, List<Integer> path) {
    if (parent == target) {
      return true;
    }
    for (int i = 0; i < parent.children().size(); i++) {
      path.add(i);
      if (find(parent.children().get(i), target, path)) {
        return true;
      }
      path.removeLast();
    }
    return false;
  }

  private static Patch content(String xml, Region region, String text, boolean insert) {
    int from = xml.indexOf('>', region.start()) + 1;
    if (EdtObjectRegions.emptyTag(xml, region)) {
      String tag = xml.substring(region.start() + 1, from - 2).split("\\s", 2)[0];
      return new Patch(from - 2, from, ">" + text + "</" + tag + ">");
    }
    int end = insert ? from : xml.lastIndexOf("</", region.end() - 1);
    if (end < from || xml.substring(from, end).contains("<")) {
      throw new IllegalArgumentException("Внутри значения есть дополнительная разметка");
    }
    return new Patch(from, end, text);
  }

  private static void validate(Field field, String value) {
    boolean valid = value != null && switch (field.kind) {
      case "text" -> true;
      case "boolean" -> "true".equals(value) || "false".equals(value);
      case "number" -> value.matches("-?\\d+(\\.\\d+)?");
      case "integer" -> value.matches("\\d{1,9}");
      case "date" -> validDate(value);
      case "reference", "name", "dataPath" -> value.matches("[\\p{L}_][\\p{L}\\p{N}_]*(\\.[\\p{L}_][\\p{L}\\p{N}_]*)*");
      case "type" -> value.matches("[\\p{L}_][\\p{L}\\p{N}_]*(?:[:.][\\p{L}_][\\p{L}\\p{N}_]*)*")
          && value.substring(0, value.lastIndexOf('.') + 1).equals(
              field.value.substring(0, field.value.lastIndexOf('.') + 1)) && value.contains(".");
      case "border" -> BORDERS.contains(value);
      case "changeMode" -> Set.of("Clear", "DontChange").contains(value);
      case "accountType" -> Set.of("Active", "Passive", "ActivePassive").contains(value);
      case "lengthMode" -> Set.of("Fixed", "Variable").contains(value);
      default -> false;
    };
    if (!valid) {
      throw new IllegalArgumentException("Недопустимое значение вложенного поля " + field.name);
    }
  }

  private static boolean validDate(String value) {
    try {
      LocalDateTime.parse(value);
      return value.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}");
    } catch (DateTimeParseException error) {
      return false;
    }
  }
}
