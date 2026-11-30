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
import io.github.yellowhammer.designerxml.cf.XmlTextRegions.Element;
import io.github.yellowhammer.edt.EdtConfigurationLists;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectStructure;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtSupportRules;

import jakarta.xml.bind.JAXBException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Источники видов и значений характеристик объекта метаданных. */
public final class ObjectCharacteristics {
  private static final Set<String> KINDS = Set.of("BusinessProcess", "Catalog", "ChartOfAccounts",
    "ChartOfCalculationTypes", "ChartOfCharacteristicTypes", "Document", "Enum", "ExchangePlan", "Task");
  private static final Pattern REF = Pattern.compile("[\\p{L}_][\\p{L}\\p{Nd}_]*(?:[.][\\p{L}_][\\p{L}\\p{Nd}_]*)+");
  private static final Pattern FROM = Pattern.compile("(\\sfrom\\s*=\\s*)(['\"])(.*?)\\2", Pattern.DOTALL);
  private static final String XR = "http://v8.1c.ru/8.3/xcf/readable";
  private static final String XSI = "http://www.w3.org/2001/XMLSchema-instance";

  private ObjectCharacteristics() {
  }

  public record Data(String generation, List<Setting> rows) {
  }

  public record EditorData(String generation, List<Setting> rows, List<Details> details,
                           Map<String, String> fieldLabels) {
  }

  public record Details(String filterField, String filterValue, String dataPathField,
                        String multipleValuesUseField, String multipleValuesKeyField, String multipleValuesOrderField) {
  }

  /** Индекс строки в прочитанном списке. Для добавляемой строки — -1. */
  public record Setting(int index, String types, String key, String values, String object, String type, String value) {
  }

  public record Option(String value, String label) {
  }

  private static final List<String> SOURCE_KINDS = List.of(
    "Catalog", "ChartOfCharacteristicTypes", "InformationRegister", "Document", "ChartOfAccounts");

  public static List<Option> options(Path object, SchemaVersion version, String ref, boolean fields)
    throws IOException, JAXBException {
    var target = ObjectRights.target(object);
    Path root = target.sourceRoot();
    var options = new ArrayList<Option>();
    if (ref == null || ref.isBlank()) {
      for (String kind : SOURCE_KINDS) {
        List<String> names = target.edt()
          ? EdtConfigurationLists.names(root.resolve(EdtLayout.CONFIGURATION_MDO), EdtModel.bundled(), kind)
          : ConfigurationChildObjectLister.listNames(root.resolve(CfLayout.CONFIGURATION_XML), version, kind);
        for (String name : names) {
          options.add(new Option(kind + "." + name, name));
        }
      }
      return options;
    }
    if (!REF.matcher(ref).matches()) {
      throw new IllegalArgumentException("Некорректный источник характеристики.");
    }
    String[] parts = ref.split("[.]");
    var source = target.edt() ? EdtLayout.objectMdo(root, parts[0], parts[1])
      : CfObjectPathResolver.objectXml(root, parts[0], parts[1]);
    Path file = source.orElseThrow(() -> new IllegalArgumentException("Источник не найден: " + ref));
    var structure = target.edt() ? EdtObjectStructure.read(file, EdtModel.bundled())
      : MdObjectStructureRead.read(file, version);
    if (!fields) {
      options.add(new Option(ref, "Основная таблица"));
      for (var table : structure.tabularSections) {
        options.add(new Option(ref + ".TabularSection." + table.name, label(table.synonym, table.name)));
      }
    } else if (parts.length == 4 && "TabularSection".equals(parts[2])) {
      for (var table : structure.tabularSections) {
        if (parts[3].equals(table.name)) {
          table.attributes.forEach(attribute -> options.add(new Option(ref + ".Attribute." + attribute.name,
            label(attribute.synonym, attribute.name))));
          var standard = new LinkedHashMap<String, String>();
          if (structure.standardAttributeSynonyms.containsKey("Ref")) {
            standard.put("Ref", structure.standardAttributeSynonyms.get("Ref"));
          }
          standard.putAll(table.standardAttributeSynonyms);
          table.standardAttributes.forEach(name -> standard.putIfAbsent(name, name));
          standard.forEach((name, caption) -> options.add(new Option(ref + ".StandardAttribute." + name, caption)));
        }
      }
    } else if (parts.length == 2) {
      structure.attributes.forEach(attribute -> options.add(new Option(ref + ".Attribute." + attribute.name,
        label(attribute.synonym, attribute.name))));
      structure.standardAttributes.forEach(name -> options.add(new Option(ref + ".StandardAttribute." + name,
        structure.standardAttributeSynonyms.getOrDefault(name, name))));
      structure.dimensions.forEach(name -> options.add(new Option(ref + ".Dimension." + name,
        structure.childSynonyms.getOrDefault(name, name))));
      structure.resources.forEach(name -> options.add(new Option(ref + ".Resource." + name,
        structure.childSynonyms.getOrDefault(name, name))));
    }
    return options;
  }

  private static String label(String synonym, String name) {
    return synonym == null || synonym.isBlank() ? name : synonym;
  }

  public static Data read(Path file) throws IOException {
    return new Source(file).data();
  }

  public static EditorData readForEditor(Path file, SchemaVersion version) throws IOException {
    var source = new Source(file);
    var data = source.data();
    var details = new ArrayList<Details>();
    var references = new LinkedHashSet<String>();
    var sources = new LinkedHashSet<String>();
    for (Setting row : data.rows()) {
      Details extra = source.details(source.nodes.get(row.index()));
      details.add(extra);
      sources.add(row.types());
      sources.add(row.values());
      references.addAll(List.of(row.key(), row.object(), row.type(), row.value(), extra.filterField(),
        extra.dataPathField(), extra.multipleValuesUseField(), extra.multipleValuesKeyField(), extra.multipleValuesOrderField()));
    }
    var labels = new LinkedHashMap<String, String>();
    sources.remove("");
    for (String ref : source.edt || version != null ? sources : Set.<String>of()) {
      try {
        for (Option option : options(file, version, ref, true)) {
          if (references.contains(option.value())) {
            labels.put(option.value(), option.label());
          }
        }
      } catch (IOException | JAXBException | IllegalArgumentException ignored) {
        // Сохранённые ссылки отображаются и тогда, когда источник отсутствует в выгрузке.
      }
    }
    return new EditorData(data.generation(), data.rows(), details, labels);
  }

  public static void write(Path file, Data change) throws IOException {
    var source = new Source(file);
    if (source.edt) {
      EdtSupportRules.ensureEditable(file);
    } else {
      SupportRules.ensureEditable(file);
    }
    if (change == null || change.rows() == null || !source.data().generation().equals(change.generation())) {
      throw new IllegalArgumentException("Настройки характеристик изменились на диске. Перечитайте объект.");
    }
    String written = source.apply(change.rows());
    if (!written.equals(source.xml)) {
      XmlTextRegions.parse(written);
      Files.writeString(file, written);
    }
  }

  private static final class Source {
    final boolean edt;
    final String xml;
    final String eol;
    final String indent;
    final Element properties;
    final Element wrapper;
    final List<Element> nodes;

    Source(Path file) throws IOException {
      edt = EdtLayout.isObjectFile(file);
      xml = Files.readString(file);
      eol = XmlGranularPatch.fileEol(xml);
      indent = edt ? "  " : "\t";
      Element root = XmlTextRegions.parse(xml);
      Element object = edt ? root : root.children.stream().filter(node ->
        MdObjectXmlRegions.MD_CLASSES.equals(node.namespace)).findFirst().orElseThrow(
          () -> new IOException("В файле нет объекта метаданных."));
      if (!KINDS.contains(object.local)) {
        throw new IllegalArgumentException("У этого вида объекта нет характеристик.");
      }
      properties = edt ? object : object.child("Properties");
      if (properties == null) {
        throw new IOException("В файле нет свойств объекта.");
      }
      wrapper = edt ? null : properties.child("Characteristics");
      nodes = edt ? properties.children("characteristics")
        : wrapper == null ? List.of() : wrapper.children("Characteristic");
    }

    Data data() throws IOException {
      var rows = new ArrayList<Setting>();
      var version = new StringBuilder();
      for (int i = 0; i < nodes.size(); i++) {
        Element row = nodes.get(i);
        rows.add(setting(i, row));
        version.append(xml, row.start, row.end);
      }
      return new Data(XmlTextRegions.generation(version.toString()), rows);
    }

    Setting setting(int index, Element row) throws IOException {
      if (edt) {
        return new Setting(index, row.value("characteristicTypes"), field(row.value("keyField")),
          row.value("characteristicValues"), field(row.value("objectField")), field(row.value("typeField")),
          field(row.value("valueField")));
      }
      Element types = group(row, "CharacteristicTypes");
      Element values = group(row, "CharacteristicValues");
      return new Setting(index, types.attributes.getOrDefault("from", ""), field(types.value("KeyField")),
        values.attributes.getOrDefault("from", ""), field(values.value("ObjectField")),
        field(values.value("TypeField")), field(values.value("ValueField")));
    }

    Details details(Element row) throws IOException {
      if (edt) {
        return new Details(field(row.value("typesFilterField")), filterValue(row.child("typesFilterValue")),
          field(row.value("dataPathField")), field(row.value("multipleValuesUseField")),
          field(row.value("multipleValuesKeyField")), field(row.value("multipleValuesOrderField")));
      }
      Element types = group(row, "CharacteristicTypes");
      Element values = group(row, "CharacteristicValues");
      return new Details(field(types.value("TypesFilterField")), filterValue(types.child("TypesFilterValue")),
        field(types.value("DataPathField")), field(types.value("MultipleValuesUseField")),
        field(values.value("MultipleValuesKeyField")), field(values.value("MultipleValuesOrderField")));
    }

    private static String filterValue(Element element) {
      if (element == null) {
        return "";
      }
      Element value = element.child("value");
      if (value != null) {
        return value.value();
      }
      return element.children.isEmpty() ? element.value() : element.value().strip();
    }

    private static Element group(Element row, String name) throws IOException {
      Element node = row.child(name);
      if (node == null) {
        throw new IOException("У характеристики отсутствует группа " + name);
      }
      return node;
    }

    String apply(List<Setting> rows) throws IOException {
      var changed = new HashMap<Integer, Setting>();
      var added = new ArrayList<Setting>();
      for (Setting row : rows) {
        if (row == null || row.index() < -1 || row.index() >= nodes.size()) {
          throw new IllegalArgumentException("Некорректная строка характеристик.");
        }
        if (row.index() == -1) {
          validate(row);
          added.add(row);
        } else if (changed.putIfAbsent(row.index(), row) != null) {
          throw new IllegalArgumentException("Строка характеристик указана дважды.");
        }
      }
      var reps = new ArrayList<XmlGranularPatch.Replacement>();
      for (int i = 0; i < nodes.size(); i++) {
        Element node = nodes.get(i);
        Setting before = setting(i, node);
        Setting after = changed.get(i);
        if (after == null) {
          reps.add(remove(node));
        } else if (!before.equals(after)) {
          validate(after);
          patch(node, before, after, reps);
        }
      }
      if (!added.isEmpty()) {
        append(added, reps);
      }
      return XmlGranularPatch.apply(xml, reps);
    }

    void patch(Element node, Setting before, Setting after, List<XmlGranularPatch.Replacement> reps)
      throws IOException {
      if (edt) {
        value(node, "characteristicTypes", before.types(), after.types(), reps);
        value(node, "keyField", before.key(), wire(after.key()), reps);
        value(node, "characteristicValues", before.values(), after.values(), reps);
        value(node, "objectField", before.object(), wire(after.object()), reps);
        value(node, "typeField", before.type(), wire(after.type()), reps);
        value(node, "valueField", before.value(), wire(after.value()), reps);
        if (!before.types().equals(after.types())) {
          resetEdt(node, List.of("typesFilterField", "typesFilterValue", "dataPathField", "multipleValuesUseField"), reps);
        }
        if (!before.values().equals(after.values())) {
          resetEdt(node, List.of("multipleValuesKeyField", "multipleValuesOrderField"), reps);
        }
        return;
      }
      Element t = group(node, "CharacteristicTypes");
      Element v = group(node, "CharacteristicValues");
      from(t, before.types(), after.types(), reps);
      from(v, before.values(), after.values(), reps);
      value(t, "KeyField", before.key(), wire(after.key()), reps);
      value(v, "ObjectField", before.object(), wire(after.object()), reps);
      value(v, "TypeField", before.type(), wire(after.type()), reps);
      value(v, "ValueField", before.value(), wire(after.value()), reps);
      if (!before.types().equals(after.types())) {
        resetFields(t, List.of("TypesFilterField", "DataPathField", "MultipleValuesUseField"), reps);
        Element filter = t.child("TypesFilterValue");
        if (filter != null && !filter.empty()) {
          reps.add(new XmlGranularPatch.Replacement(filter.start, filter.end,
            "<" + filter.name + " xmlns:xsi=\"" + XSI + "\" xsi:nil=\"true\"/>"));
        }
      }
      if (!before.values().equals(after.values())) {
        resetFields(v, List.of("MultipleValuesKeyField", "MultipleValuesOrderField"), reps);
      }
    }

    private void resetEdt(Element node, List<String> tags, List<XmlGranularPatch.Replacement> reps) {
      for (String tag : tags) {
        Element element = node.child(tag);
        if (element != null) {
          reps.add(remove(element));
        }
      }
    }

    private void resetFields(Element node, List<String> tags, List<XmlGranularPatch.Replacement> reps) {
      for (String tag : tags) {
        value(node, tag, node.value(tag), "-1", reps);
      }
    }

    private void value(Element node, String name, String before, String after, List<XmlGranularPatch.Replacement> reps) {
      if (wire(before).equals(after)) {
        return;
      }
      Element old = node.child(name);
      if (old == null) {
        String prefix = edt ? "" : "xr:";
        String declaration = edt ? "" : " xmlns:xr=\"" + XR + "\"";
        String text = "<" + prefix + name + declaration + ">" + escape(after) + "</" + prefix + name + ">";
        reps.add(insertBeforeClose(node, leading(node.start) + indent + text + eol));
      } else if (old.empty()) {
        reps.add(new XmlGranularPatch.Replacement(old.openEnd - 2, old.end,
          ">" + escape(after) + "</" + old.name + ">"));
      } else {
        reps.add(new XmlGranularPatch.Replacement(old.openEnd, old.closeStart, escape(after)));
      }
    }

    private void from(Element node, String before, String after, List<XmlGranularPatch.Replacement> reps) {
      if (before.equals(after)) {
        return;
      }
      String opening = xml.substring(node.start, node.openEnd);
      Matcher match = FROM.matcher(opening);
      String updated = match.find()
        ? opening.substring(0, match.start(3)) + escape(after) + opening.substring(match.end(3))
        : opening.substring(0, opening.length() - 1) + " from=\"" + escape(after) + "\">";
      reps.add(new XmlGranularPatch.Replacement(node.start, node.openEnd, updated));
    }

    private void append(List<Setting> rows, List<XmlGranularPatch.Replacement> reps) {
      Element parent = edt || wrapper == null ? properties : wrapper;
      String outer = leading(parent.start);
      String rowIndent = outer + indent + (!edt && wrapper == null ? indent : "");
      var text = new StringBuilder();
      if (!edt && wrapper == null) {
        text.append(outer).append(indent).append("<Characteristics>").append(eol);
      }
      for (Setting row : rows) {
        text.append(markup(row, rowIndent));
      }
      if (!edt && wrapper == null) {
        text.append(outer).append(indent).append("</Characteristics>").append(eol);
      }
      if (parent.empty()) {
        reps.add(new XmlGranularPatch.Replacement(parent.openEnd - 2, parent.end,
          ">" + eol + text + outer + "</" + parent.name + ">"));
      } else {
        reps.add(insertBeforeClose(parent, text.toString()));
      }
    }

    private String markup(Setting row, String offset) {
      String inner = offset + indent;
      String nested = inner + indent;
      if (edt) {
        return line(offset, "<characteristics>") + line(inner, text("characteristicTypes", row.types()))
          + line(inner, text("keyField", wire(row.key()))) + line(inner, text("characteristicValues", row.values()))
          + line(inner, text("objectField", wire(row.object()))) + line(inner, text("typeField", wire(row.type())))
          + line(inner, text("valueField", wire(row.value()))) + line(offset, "</characteristics>");
      }
      return line(offset, "<xr:Characteristic xmlns:xr=\"" + XR + "\" xmlns:xsi=\"" + XSI + "\">")
        + line(inner, "<xr:CharacteristicTypes from=\"" + escape(row.types()) + "\">")
        + line(nested, text("xr:KeyField", wire(row.key()))) + line(nested, text("xr:TypesFilterField", "-1"))
        + line(nested, "<xr:TypesFilterValue xsi:nil=\"true\"/>")
        + line(nested, text("xr:DataPathField", "-1")) + line(nested, text("xr:MultipleValuesUseField", "-1"))
        + line(inner, "</xr:CharacteristicTypes>")
        + line(inner, "<xr:CharacteristicValues from=\"" + escape(row.values()) + "\">")
        + line(nested, text("xr:ObjectField", wire(row.object()))) + line(nested, text("xr:TypeField", wire(row.type())))
        + line(nested, text("xr:ValueField", wire(row.value()))) + line(nested, text("xr:MultipleValuesKeyField", "-1"))
        + line(nested, text("xr:MultipleValuesOrderField", "-1"))
        + line(inner, "</xr:CharacteristicValues>") + line(offset, "</xr:Characteristic>");
    }

    private String line(String offset, String text) {
      return offset + text + eol;
    }

    private XmlGranularPatch.Replacement insertBeforeClose(Element node, String content) {
      int at = node.closeStart - leading(node.closeStart).length();
      return new XmlGranularPatch.Replacement(at, at, at == node.closeStart && xml.charAt(at - 1) != '\n'
        ? eol + content + leading(node.start) : content);
    }

    private XmlGranularPatch.Replacement remove(Element node) {
      int at = node.start - leading(node.start).length();
      int end = xml.indexOf('\n', node.end);
      if (end >= 0 && xml.substring(node.end, end).isBlank()) {
        return new XmlGranularPatch.Replacement(at, end + 1, "");
      }
      return new XmlGranularPatch.Replacement(at, node.end, "");
    }

    private String leading(int pos) {
      String prefix = xml.substring(xml.lastIndexOf('\n', pos - 1) + 1, pos);
      return prefix.isBlank() ? prefix : "";
    }
  }

  private static void validate(Setting row) {
    if (row.types() == null || row.values() == null || !REF.matcher(row.types()).matches()
      || !REF.matcher(row.values()).matches()) {
      throw new IllegalArgumentException("Выберите источники видов и значений характеристик.");
    }
    checkField(row.types(), row.key());
    checkField(row.values(), row.object());
    checkField(row.values(), row.type());
    checkField(row.values(), row.value());
  }

  private static void checkField(String source, String value) {
    if (value == null || (!value.isEmpty() && (!value.startsWith(source + ".") || !REF.matcher(value).matches()))) {
      throw new IllegalArgumentException("Поле характеристики не относится к выбранному источнику: " + value);
    }
  }

  private static String field(String value) {
    return "-1".equals(value) ? "" : value;
  }

  private static String wire(String value) {
    return value.isEmpty() ? "-1" : value;
  }

  private static String text(String tag, String value) {
    return "<" + tag + ">" + escape(value) + "</" + tag + ">";
  }

  private static String escape(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }
}
