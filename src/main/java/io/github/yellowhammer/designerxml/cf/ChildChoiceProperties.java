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

import io.github.yellowhammer.designerxml.cf.XmlTextRegions.Element;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtSupportRules;

import javax.xml.datatype.DatatypeConstants;
import javax.xml.datatype.DatatypeFactory;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Типизированные значения заполнения и параметры выбора реквизитов и полей регистров. */
public final class ChildChoiceProperties {
  private static final String XS = "http://www.w3.org/2001/XMLSchema";
  private static final String XSI = "http://www.w3.org/2001/XMLSchema-instance";
  private static final String XR = "http://v8.1c.ru/8.3/xcf/readable";
  private static final String EDT_CORE = "http://g5.1c.ru/v8/dt/mcore";
  private static final String CORE = "http://v8.1c.ru/8.1/data/core";
  private static final String APP = "http://v8.1c.ru/8.2/managed-application/core";
  private static final String PARAMETERS = "ChoiceParameters";
  private static final String TYPE_LINK = "LinkByType";
  private static final String LINKS = "ChoiceParameterLinks";
  private static final String FILL_VALUE = "FillValue";
  private static final String FILL_FROM_DATA = "FillFromFillingValue";
  private static final Set<String> FORM_PROPERTIES = Set.of(PARAMETERS, LINKS, TYPE_LINK, "linkByType", FILL_VALUE, FILL_FROM_DATA,
    "choiceParameters", "choiceParameterLinks", "fillValue", "fillFromFillingValue");
  private static final Pattern NUMBER = Pattern.compile("[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)");
  private static final Pattern REFERENCE = Pattern.compile("[\\p{L}\\p{Nd}_-]+(?:[.][\\p{L}\\p{Nd}_-]+)+");
  private static final Map<String, String> CF_FEATURES = Map.of(
    "attributes", "Attribute", "dimensions", "Dimension", "resources", "Resource",
    "addressingAttributes", "AddressingAttribute");

  private ChildChoiceProperties() {
  }

  public record Value(String kind, String text, List<Value> items) {
    Value(String kind, String text) {
      this(kind, text, List.of());
    }
  }

  public record Parameter(int index, String name, Value value) {
  }

  public record Link(String name, String dataPath, String mode) {
  }

  public record TypeLink(String dataPath, int item) {
  }

  public record Data(String generation, List<Parameter> parameters, List<Link> links, boolean readonly,
                     Value fillValue, Boolean fillFromData, TypeLink typeLink, List<String> paths) {
  }

  public static Data read(Path file, String kind, String name, String section) throws IOException {
    return new Source(file, kind, name, section).data();
  }

  public static void write(Path file, String kind, String name, String section, Data next) throws IOException {
    var source = new Source(file, kind, name, section);
    ensureEditable(file, kind, name, section);
    Data original = source.data();
    if (original.readonly()) {
      throw new IllegalArgumentException("Эти свойства заимствованного реквизита изменяются в основной конфигурации.");
    }
    if (next == null || !original.generation().equals(next.generation())) {
      throw new IllegalArgumentException("Свойства реквизита изменились на диске. Перечитайте их перед записью.");
    }
    String updated = source.apply(original, next);
    if (!source.xml.equals(updated)) {
      XmlTextRegions.parse(updated);
      Files.writeString(file, updated);
    }
  }

  /** У реквизита и у его владельца могут быть отдельные правила поддержки. */
  public static void ensureEditable(Path file, String kind, String name, String section) throws IOException {
    if ("commonAttribute".equals(kind)) {
      if (EdtLayout.isObjectFile(file)) {
        EdtSupportRules.ensureEditable(file);
      } else {
        SupportRules.ensureEditable(file);
      }
      return;
    }
    String element = switch (kind) {
      case "attributes" -> section == null ? "attribute" : "tabular-attribute";
      case "dimensions" -> "dimension";
      case "resources" -> "resource";
      default -> "addressing-attribute";
    };
    String key = "element:cf-md-" + element + ":" + (section == null ? name : section + "/" + name);
    if (EdtLayout.isObjectFile(file)) {
      EdtSupportRules.ensureEditable(file);
      EdtSupportRules.ensureElementEditable(file, key);
    } else {
      SupportRules.ensureEditable(file);
      SupportRules.ensureElementEditable(file, key);
    }
  }

  private static final class Source {
    final boolean edt;
    final String xml;
    final String eol;
    final String indent;
    final Element owner;
    final List<String> paths = new ArrayList<>();
    final String childId;
    final boolean fullAttribute;
    final boolean readonly;

    Source(Path file, String kind, String name, String section) throws IOException {
      edt = EdtLayout.isObjectFile(file);
      xml = Files.readString(file);
      eol = XmlGranularPatch.fileEol(xml);
      indent = edt ? "  " : "\t";
      Element root = XmlTextRegions.parse(xml);
      Element object = edt ? root : root.children.stream()
        .filter(node -> MdObjectXmlRegions.MD_CLASSES.equals(node.namespace)).findFirst()
        .orElseThrow(() -> new IOException("В файле нет объекта метаданных."));
      if ("commonAttribute".equals(kind)) {
        owner = properties(object);
        if (!"CommonAttribute".equals(object.local) || section != null
            || !owner.value(edt ? "name" : "Name").equals(name)) {
          throw new IllegalArgumentException("Общий реквизит не найден: " + name);
        }
        childId = object.attributes.getOrDefault("uuid", name);
        fullAttribute = true;
        readonly = adopted(owner);
        return;
      }
      String feature = CF_FEATURES.get(kind);
      if (feature == null || name == null || name.isBlank() || section != null && !kind.equals("attributes")) {
        throw new IllegalArgumentException("Укажите реквизит, измерение или ресурс.");
      }
      Element container = section == null ? object : child(object, "tabularSections", "TabularSection", section);
      Element target = child(container, kind, feature, name);
      owner = properties(target);
      String prefix = object.local + "." + properties(object).value(tag("Name"));
      collectPaths(object, prefix);
      if (section != null) {
        collectPaths(container, prefix + ".TabularSection." + section);
      }
      childId = object.attributes.getOrDefault("uuid", "") + ":" + target.attributes.getOrDefault("uuid", name);
      fullAttribute = kind.equals("attributes") && section == null;
      readonly = adopted(owner);
    }

    private void collectPaths(Element parent, String prefix) {
      Element children = edt ? parent : parent.child("ChildObjects");
      if (children == null) {
        return;
      }
      for (Element node : children.children) {
        for (var entry : CF_FEATURES.entrySet()) {
          if (node.local.equals(edt ? entry.getKey() : entry.getValue()) && properties(node) != owner) {
            paths.add(prefix + "." + entry.getValue() + "." + properties(node).value(tag("Name")));
          }
        }
      }
    }

    private Element child(Element parent, String edtKind, String cfKind, String name) {
      Element children = edt ? parent : parent.child("ChildObjects");
      if (children != null) {
        for (Element node : children.children(edt ? edtKind : cfKind)) {
          if (name.equals(properties(node).value(edt ? "name" : "Name"))) {
            return node;
          }
        }
      }
      throw new IllegalArgumentException("Элемент состава не найден: " + name);
    }

    private Element properties(Element element) {
      Element properties = edt ? element : element.child("Properties");
      if (properties == null) {
        throw new IllegalArgumentException("У элемента нет свойств: " + element.local);
      }
      return properties;
    }

    private boolean adopted(Element element) {
      return "Adopted".equals(element.value(edt ? "objectBelonging" : "ObjectBelonging"));
    }

    List<Element> entries(String group, String cfEntry) {
      if (edt) {
        return owner.children(tag(group));
      }
      Element wrapper = owner.child(group);
      return wrapper == null ? List.of() : wrapper.children(cfEntry);
    }

    Data data() throws IOException {
      var rows = new ArrayList<Parameter>();
      for (Element entry : entries(PARAMETERS, "item")) {
        String name = edt ? entry.value("name") : entry.attributes.getOrDefault("name", "");
        rows.add(new Parameter(rows.size(), name, readValue(entry.child("value"))));
      }
      List<Link> links = entries(LINKS, "Link").stream().map(this::readLink).toList();
      String snapshot = childId + "\n" + readonly + "\n" + owner.children.stream()
        .filter(node -> FORM_PROPERTIES.contains(node.local)).map(this::raw)
        .collect(java.util.stream.Collectors.joining("\n"));
      Element fill = owner.child(tag(FILL_VALUE));
      Element from = owner.child(tag(FILL_FROM_DATA));
      Element link = owner.child(tag(TYPE_LINK));
      String item = link == null ? "" : link.value(tag("LinkItem"));
      TypeLink typeLink = link == null && !edt ? null : new TypeLink(
        link == null ? "" : link.value(edt ? "field" : "DataPath"), linkItem(item));
      return new Data(XmlTextRegions.generation(snapshot), rows, links, readonly,
        fill == null && !fullAttribute ? null : readValue(fill),
        from == null && !fullAttribute ? null : from != null && booleanValue(from.value()), typeLink, List.copyOf(paths));
    }

    private static int linkItem(String value) throws IOException {
      String item = value.strip();
      if (item.isEmpty()) {
        return 0;
      }
      String message = "Некорректный номер элемента связи по типу.";
      if (!NUMBER.matcher(item).matches()) {
        throw new IOException(message);
      }
      try {
        // В выгрузке LinkItem имеет тип decimal, а номер элемента должен быть целым.
        int index = new BigDecimal(item).intValueExact();
        if (index < 0) {
          throw new IOException(message);
        }
        return index;
      } catch (NumberFormatException | ArithmeticException e) {
        throw new IOException(message, e);
      }
    }

    private Link readLink(Element entry) {
      String mode = entry.value(edt ? "changeMode" : "ValueChange");
      return new Link(entry.value(edt ? "name" : "Name"), entry.value(edt ? "field" : "DataPath"),
        mode.isEmpty() ? "Clear" : mode);
    }

    private String raw(Element node) {
      return xml.substring(node.start, node.end);
    }

    private String tag(String property) {
      return edt ? Character.toLowerCase(property.charAt(0)) + property.substring(1) : property;
    }

    private Value readValue(Element node) {
      if (node == null || node.nil) {
        return new Value("undefined", "");
      }
      String type = node.type;
      String text = edt ? node.value("value") : node.value();
      if (edt && type != null && EDT_CORE.equals(node.typeNamespace)) {
        return switch (type) {
          case "StringValue" -> new Value("string", text);
          case "NumberValue" -> new Value("number", text.isEmpty() ? "0" : text);
          case "BooleanValue" -> new Value("boolean", Boolean.toString(booleanValue(text)));
          case "DateValue" -> new Value("date", text);
          case "ReferenceValue" -> new Value("reference", text);
          case "UndefinedValue" -> new Value("undefined", "");
          case "FixedArrayValue" -> readArray(node, "values");
          default -> opaque(node);
        };
      }
      if (type != null && XS.equals(node.typeNamespace)) {
        return switch (type) {
          case "string" -> new Value("string", text);
          case "decimal" -> new Value("number", text);
          case "boolean" -> new Value("boolean", Boolean.toString(booleanValue(text)));
          case "dateTime" -> new Value("date", text);
          default -> opaque(node);
        };
      }
      if ("DesignTimeRef".equals(type) && XR.equals(node.typeNamespace)) {
        return new Value("reference", text);
      }
      if ("FixedArray".equals(type) && CORE.equals(node.typeNamespace)) {
        return readArray(node, "Value");
      }
      return opaque(node);
    }

    private Value readArray(Element node, String child) {
      var items = node.children(child).stream().map(this::readValue).toList();
      return items.stream().anyMatch(item -> item.kind().equals("opaque"))
        ? opaque(node) : new Value("array", "", items);
    }

    private static Value opaque(Element node) {
      return new Value("opaque", node.type == null ? node.value() : node.type);
    }

    String apply(Data before, Data next) {
      if (next.parameters() == null || next.links() == null) {
        throw new IllegalArgumentException("Нужны списки параметров выбора и связей.");
      }
      var edits = new ArrayList<XmlGranularPatch.Replacement>();
      if (!before.links().equals(next.links())) {
        var names = new HashSet<String>();
        var rows = new ArrayList<String>();
        List<Element> originals = entries(LINKS, "Link");
        String invalidLink = "Укажите уникальные имена, пути и режимы изменения связей.";
        for (Link link : next.links()) {
          if (link == null || !names.add(link.name())) {
            throw new IllegalArgumentException(invalidLink);
          }
          int old = before.links().indexOf(link);
          if (old >= 0) {
            rows.add(raw(originals.get(old)));
          } else if (link.name() != null && !link.name().isBlank() && link.dataPath() != null
            && !link.dataPath().isBlank() && link.mode() != null && Set.of("Clear", "DontChange").contains(link.mode())) {
            rows.add(linkMarkup(link));
          } else {
            throw new IllegalArgumentException(invalidLink);
          }
        }
        replace(LINKS, rows, edits);
      }
      if (!before.parameters().equals(next.parameters())) {
        patchParameters(before, next, edits);
      }
      if (next.typeLink() != null && !next.typeLink().equals(before.typeLink())) {
        replaceTypeLink(next.typeLink(), edits);
      }
      if (next.fillValue() != null && !next.fillValue().equals(before.fillValue())) {
        if (before.fillValue() == null) {
          throw new IllegalArgumentException("У реквизита нет значения заполнения.");
        }
        setFillingProperty(FILL_VALUE, valueMarkup(tag(FILL_VALUE), next.fillValue(), 0), edits);
      }
      if (next.fillFromData() != null && !next.fillFromData().equals(before.fillFromData())) {
        if (before.fillFromData() == null) {
          throw new IllegalArgumentException("У реквизита нет заполнения из данных заполнения.");
        }
        setFillingProperty(FILL_FROM_DATA, text(tag(FILL_FROM_DATA), Boolean.toString(next.fillFromData())), edits);
      }
      return XmlGranularPatch.apply(xml, edits);
    }

    private void replaceTypeLink(TypeLink link, List<XmlGranularPatch.Replacement> edits) {
      String path = link.dataPath();
      Element current = owner.child(tag(TYPE_LINK));
      if (path == null || !path.isEmpty() && !REFERENCE.matcher(path).matches() || link.item() < 0
          || path.isEmpty() && link.item() != 0 || !edt && current == null) {
        throw new IllegalArgumentException("Проверьте путь связи по типу и номер элемента.");
      }
      String index = Integer.toString(link.item());
      String markup = edt
        ? "<linkByType>" + (link.item() == 0 ? "" : text("linkItem", index)) + text("field", path) + "</linkByType>"
        : "<LinkByType xmlns:xr=\"" + XR + "\">" + text("xr:DataPath", path) + text("xr:LinkItem", index) + "</LinkByType>";
      if (path.isEmpty()) {
        markup = edt ? "" : "<LinkByType/>";
      }
      if (current != null) {
        edits.add(new XmlGranularPatch.Replacement(current.start, current.end, markup));
      } else {
        var following = Set.of("choiceHistoryOnInput", "fillValue", "use", "indexing", "fullTextSearch", "dataHistory");
        int at = owner.children.stream().filter(node -> following.contains(node.local)).mapToInt(node -> node.start)
          .findFirst().orElse(owner.closeStart);
        insertBefore(at, indentOfProperties() + markup + eol, edits);
      }
    }

    private void setFillingProperty(String property, String markup, List<XmlGranularPatch.Replacement> edits) {
      Element existing = owner.child(tag(property));
      if (existing != null) {
        edits.add(new XmlGranularPatch.Replacement(existing.start, existing.end, markup));
        return;
      }
      var following = Set.of("fillChecking", "FillChecking", "choiceFoldersAndItems", "ChoiceFoldersAndItems",
        "choiceParameterLinks", LINKS, "choiceParameters", PARAMETERS, "quickChoice", "QuickChoice",
        "fullTextSearch", "FullTextSearch", "dataHistory", "DataHistory");
      Element before = owner.children.stream().filter(node -> following.contains(node.local)
        || property.equals(FILL_FROM_DATA) && node.local.equals(tag(FILL_VALUE))).findFirst().orElse(null);
      int at = before == null ? owner.closeStart : before.start;
      insertBefore(at, indentOfProperties() + markup + eol, edits);
    }

    private void patchParameters(Data before, Data next, List<XmlGranularPatch.Replacement> edits) {
      var rows = new ArrayList<String>();
      var used = new HashSet<Integer>();
      var names = new HashSet<String>();
      var originals = entries(PARAMETERS, "item");
      for (Parameter row : next.parameters()) {
        if (row == null || row.name() == null || row.name().isBlank() || !names.add(row.name())
          || row.index() < -1 || row.index() >= originals.size() || row.index() >= 0 && !used.add(row.index())) {
          throw new IllegalArgumentException("Укажите уникальные имена параметров выбора.");
        }
        Parameter old = row.index() < 0 ? null : before.parameters().get(row.index());
        if (row.equals(old)) {
          rows.add(raw(originals.get(row.index())));
        } else {
          Element previous = old == null ? null : originals.get(row.index()).child("value");
          String value = old != null && old.value().equals(row.value()) && previous != null
            ? xml.substring(previous.start, previous.end) : valueMarkup(edt ? "value" : "app:value", row.value(), 0);
          rows.add(edt ? "<choiceParameters>" + text("name", row.name()) + value + "</choiceParameters>"
            : "<app:item xmlns:app=\"" + APP + "\" name=\"" + attribute(row.name()) + "\">" + value + "</app:item>");
        }
      }
      replace(PARAMETERS, rows, edits);
    }

    private void replace(String group, List<String> values, List<XmlGranularPatch.Replacement> edits) {
      String tag = tag(group);
      var previous = owner.children(tag);
      String offset = indentOfProperties();
      if (!edt) {
        String inner = offset + indent;
        String body = lines(values, inner);
        if (!previous.isEmpty()) {
          Element wrapper = previous.getFirst();
          if (wrapper.empty()) {
            if (!body.isEmpty()) {
              edits.add(new XmlGranularPatch.Replacement(wrapper.openEnd - 2, wrapper.end,
                ">" + eol + body + offset + "</" + wrapper.name + ">"));
            }
          } else {
            edits.add(new XmlGranularPatch.Replacement(wrapper.openEnd, wrapper.closeStart, eol + body + offset));
          }
          return;
        }
        if (!values.isEmpty()) {
          insert(group, offset + "<" + tag + ">" + eol + body + offset + "</" + tag + ">" + eol, edits);
        }
      } else {
        String body = lines(values, offset);
        if (previous.isEmpty()) {
          insert(group, body, edits);
          return;
        }
        Element first = previous.getFirst();
        int start = first.start - XmlGranularPatch.currentLineIndent(xml, first.start).length();
        edits.add(new XmlGranularPatch.Replacement(start, first.end, body.stripTrailing()));
        for (Element element : previous.subList(1, previous.size())) {
          int line = element.start - XmlGranularPatch.currentLineIndent(xml, element.start).length();
          int after = xml.indexOf('\n', element.end);
          boolean ownLine = after >= 0 && xml.substring(element.end, after).isBlank();
          edits.add(new XmlGranularPatch.Replacement(ownLine ? line : element.start, ownLine ? after + 1 : element.end, ""));
        }
      }
    }

    private void insert(String group, String body, List<XmlGranularPatch.Replacement> edits) {
      if (body.isEmpty()) {
        return;
      }
      var after = group.equals(LINKS)
        ? Set.of("ChoiceParameters", "choiceParameters", "QuickChoice", "quickChoice", "CreateOnInput", "createOnInput",
          "ChoiceForm", "choiceForm", "LinkByType", "linkByType", "ChoiceHistoryOnInput", "choiceHistoryOnInput",
          "Use", "use", "Indexing", "indexing", "FullTextSearch", "fullTextSearch", "DataHistory", "dataHistory")
        : Set.of("QuickChoice", "quickChoice", "CreateOnInput", "createOnInput", "ChoiceForm", "choiceForm",
          "LinkByType", "linkByType", "ChoiceHistoryOnInput", "choiceHistoryOnInput", "Use", "use", "Indexing",
          "indexing", "FullTextSearch", "fullTextSearch", "DataHistory", "dataHistory");
      // Порядок пары сохраняется и тогда, когда обоих свойств ещё нет.
      int at = owner.children.stream().filter(node -> after.contains(node.local)).mapToInt(node -> node.start)
        .findFirst().orElse(owner.closeStart);
      insertBefore(at, body, edits);
    }

    private void insertBefore(int at, String body, List<XmlGranularPatch.Replacement> edits) {
      int pos = at - XmlGranularPatch.currentLineIndent(xml, at).length();
      edits.add(new XmlGranularPatch.Replacement(pos, pos, body));
    }

    private String indentOfProperties() {
      return XmlGranularPatch.currentLineIndent(xml, owner.start) + indent;
    }

    private String lines(List<String> rows, String offset) {
      var out = new StringBuilder();
      for (String row : rows) {
        if (row.indexOf('\n') >= 0) {
          out.append(offset).append(row);
        } else {
          String formatted = XmlGranularPatch.formatInsertion(xml, offset, row);
          out.append(edt ? formatted.replace("\t", "  ") : formatted);
        }
        out.append(eol);
      }
      return out.toString();
    }

    private String linkMarkup(Link link) {
      if (edt) {
        return "<choiceParameterLinks>" + text("name", link.name())
          + (link.mode().equals("DontChange") ? text("changeMode", link.mode()) : "")
          + text("field", link.dataPath()) + "</choiceParameterLinks>";
      }
      return "<xr:Link xmlns:xr=\"" + XR + "\">" + text("xr:Name", link.name())
        + "<xr:DataPath xmlns:xs=\"" + XS + "\" xmlns:xsi=\"" + XSI + "\" xsi:type=\"xs:string\">"
        + escape(link.dataPath()) + "</xr:DataPath>" + text("xr:ValueChange", link.mode()) + "</xr:Link>";
    }

    private String valueMarkup(String tag, Value value, int depth) {
      if (depth > 8 || value == null || value.kind() == null || value.text() == null || value.items() == null) {
        throw new IllegalArgumentException("Некорректное типизированное значение.");
      }
      String text = value.text();
      String tagName = tag.startsWith("app:") ? tag + " xmlns:app=\"" + APP + "\"" : tag;
      String declarations = " xmlns:xsi=\"" + XSI + "\"";
      if (value.kind().equals("undefined") && !edt) {
        return "<" + tagName + declarations + " xsi:nil=\"true\"/>";
      }
      String type;
      String ns;
      String prefix;
      if (edt) {
        prefix = "core";
        ns = EDT_CORE;
        type = switch (value.kind()) {
          case "undefined" -> "UndefinedValue";
          case "string" -> "StringValue";
          case "number" -> "NumberValue";
          case "boolean" -> "BooleanValue";
          case "date" -> "DateValue";
          case "reference" -> "ReferenceValue";
          case "array" -> "FixedArrayValue";
          default -> throw badValue();
        };
      } else if (value.kind().equals("reference") || value.kind().equals("array")) {
        prefix = value.kind().equals("reference") ? "xr" : "v8";
        ns = value.kind().equals("reference") ? XR : CORE;
        type = value.kind().equals("reference") ? "DesignTimeRef" : "FixedArray";
      } else {
        prefix = "xs";
        ns = XS;
        type = switch (value.kind()) {
          case "string" -> "string";
          case "number" -> "decimal";
          case "boolean" -> "boolean";
          case "date" -> "dateTime";
          default -> throw badValue();
        };
      }

      String body;
      if (value.kind().equals("array")) {
        var entries = new StringBuilder();
        for (Value item : value.items()) {
          entries.append(valueMarkup(edt ? "values" : "v8:Value", item, depth + 1));
        }
        body = entries.toString();
        if (!edt) {
          declarations += " xmlns:v8=\"" + CORE + "\"";
        }
      } else {
        validateScalar(value);
        body = value.kind().equals("undefined") ? "" : edt ? text("value", text) : escape(text);
      }
      if (tag.startsWith("v8:") && !prefix.equals("v8")) {
        declarations += " xmlns:v8=\"" + CORE + "\"";
      }
      if (!value.kind().equals("array") || edt) {
        declarations += " xmlns:" + prefix + "=\"" + ns + "\"";
      }
      return "<" + tagName + declarations + " xsi:type=\"" + prefix + ":" + type + "\""
        + (body.isEmpty() ? "/>" : ">" + body + "</" + tag + ">");
    }

    private static void validateScalar(Value value) {
      String text = value.text();
      boolean valid = switch (value.kind()) {
        case "undefined", "string" -> true;
        case "number" -> NUMBER.matcher(text).matches();
        case "boolean" -> Set.of("true", "false").contains(text);
        case "date" -> isDateTime(text);
        case "reference" -> REFERENCE.matcher(text).matches();
        default -> false;
      };
      if (!valid || !value.items().isEmpty()) {
        throw badValue();
      }
    }

    private static boolean isDateTime(String text) {
      try {
        return DatatypeConstants.DATETIME.equals(DatatypeFactory.newDefaultInstance().newXMLGregorianCalendar(text)
          .getXMLSchemaType());
      } catch (IllegalArgumentException | IllegalStateException e) {
        return false;
      }
    }

    private static IllegalArgumentException badValue() {
      return new IllegalArgumentException("Значение не соответствует указанному типу.");
    }
  }

  private static boolean booleanValue(String text) {
    return "true".equals(text) || "1".equals(text);
  }

  private static String text(String tag, String value) {
    return "<" + tag + ">" + escape(value) + "</" + tag + ">";
  }

  private static String attribute(String value) {
    return escape(value).replace("\"", "&quot;");
  }

  private static String escape(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
      .replace("\r", "&#13;").replace("\n", "&#10;").replace("\t", "&#9;");
  }
}
