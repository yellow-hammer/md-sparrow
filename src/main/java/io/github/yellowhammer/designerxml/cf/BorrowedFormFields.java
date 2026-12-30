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

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Контролируемые поля владельца, на которые указывают элементы заимствованной формы. */
final class BorrowedFormFields {
  final List<Element> types = new ArrayList<>();
  final String result;
  private final String source;
  private final String xml;
  private final boolean edt;
  private final boolean mapping;
  private final String eol;
  private final String unit;
  private final String attribute;
  private final String section;
  private final Set<String> used = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
  private final List<Insertion> insertions = new ArrayList<>();

  private record Insertion(int position, String block) { }

  BorrowedFormFields(String source, String xml, boolean edt, boolean mapping, Set<String> paths, boolean query) throws IOException {
    this.source = source;
    this.xml = xml;
    this.edt = edt;
    this.mapping = mapping;
    eol = XmlLines.newline(xml);
    unit = edt ? "  " : "\t";
    attribute = edt ? "attributes" : "Attribute";
    section = edt ? "tabularSections" : "TabularSection";
    for (String path : paths) {
      String[] parts = path.split("\\.");
      if (parts.length > 1) {
        used.add(parts[1]);
      }
      if (parts.length > 2) {
        used.add(parts[1] + "." + parts[2]);
      }
    }
    Element original = object(source);
    Element local = object(xml);
    if (!"Adopted".equals(edt ? local.value("objectBelonging") : local.child("Properties").value("ObjectBelonging"))) {
      throw new IllegalArgumentException("Владелец формы не заимствован.");
    }
    if (local.local.equals("InformationRegister")) {
      checkProperties(original, local, List.of("InformationRegisterPeriodicity", "WriteMode"));
    }
    if (used.contains("Number") || used.contains("Номер")) {
      checkProperties(original, local, List.of("NumberType", "NumberLength", "NumberAllowedLength"));
    }
    if (used.contains("Code") || used.contains("Код")) {
      checkProperties(original, local, List.of("CodeType", "CodeLength", "CodeAllowedLength"));
    }
    if (used.contains("Description") || used.contains("Наименование")) {
      checkProperties(original, local, List.of("DescriptionLength"));
    }
    Element from = edt ? original : original.child("ChildObjects");
    Element to = edt ? local : local.child("ChildObjects");
    String pad = unit.repeat(edt ? 1 : 3);
    String attributes = fields(from, to, "", pad);
    Element before = to.children.stream().filter(n -> Set.of("Form", "forms", "Template", "templates",
      "Command", "commands", section).contains(n.local)).findFirst().orElse(null);
    if (to.empty() && !attributes.isEmpty()) {
      String expanded = xml.substring(0, to.openEnd - 2) + ">" + eol + attributes
        + XmlLines.indentAt(xml, to.start) + "</" + to.name + ">" + xml.substring(to.end);
      // Свойства регистра расположены перед составом, поэтому их смещения не меняются.
      result = apply(expanded);
      return;
    }
    insert(before == null ? to.closeStart : before.start, attributes);
    StringBuilder tables = new StringBuilder();
    for (Element table : from.children(section)) {
      String name = name(table);
      if (!used.contains(name)) {
        continue;
      }
      if (query) {
        used.add(name + ".*");
      }
      Element existing = existing(to, table);
      Element children = edt ? table : table.child("ChildObjects");
      if (existing != null) {
        Element nested = edt ? existing : existing.child("ChildObjects");
        String extra = fields(children, nested, name + ".", pad + unit.repeat(edt ? 1 : 2));
        if (!extra.isEmpty() && nested.empty()) {
          throw new IllegalArgumentException("Не удалось дополнить пустую табличную часть " + name + ".");
        }
        insert(nested.closeStart, extra);
      } else {
        String body = fields(children, null, name + ".", pad + unit.repeat(edt ? 1 : 2));
        tables.append(project(table, null, pad, body));
      }
    }
    insert(to.closeStart, tables.toString());
    result = apply(xml);
  }

  private String apply(String text) throws IOException {
    StringBuilder updated = new StringBuilder(text);
    for (Insertion insertion : insertions.reversed().stream()
        .sorted(java.util.Comparator.comparingInt(Insertion::position).reversed()).toList()) {
      updated.insert(insertion.position, insertion.block);
    }
    XmlTextRegions.parse(updated.toString());
    return updated.toString();
  }

  private void insert(int tag, String block) {
    if (!block.isEmpty()) {
      insertions.add(new Insertion(xml.lastIndexOf('\n', tag - 1) + 1, block));
    }
  }

  private Element object(String text) throws IOException {
    Element root = XmlTextRegions.parse(text);
    return edt ? root : root.children.getFirst();
  }

  private void checkProperties(Element original, Element local, List<String> properties) {
    Element from = edt ? original : original.child("Properties");
    Element to = edt ? local : local.child("Properties");
    StringBuilder flags = new StringBuilder();
    StringBuilder values = new StringBuilder();
    for (String property : properties) {
      String key = edt ? Character.toLowerCase(property.charAt(0)) + property.substring(1) : property;
      Element node = from.child(key);
      if (edt && to.child("extension").child(key) != null) {
        continue;
      }
      if (edt && node == null && (key.equals("informationRegisterPeriodicity") || key.equals("writeMode"))) {
        flags.append("    <").append(key).append(">Checked</").append(key).append(">").append(eol);
      }
      if (node != null && to.child(key) == null) {
        flags.append("    <").append(key).append(">Checked</").append(key).append(">").append(eol);
        values.append(edt ? unit : unit.repeat(3)).append(source, node.start, node.end).append(eol);
      }
    }
    if (values.isEmpty() && flags.isEmpty()) {
      return;
    }
    if (edt) {
      Element extension = to.child("extension");
      if (extension.empty()) {
        throw new IllegalArgumentException("Нельзя записать контролируемые свойства в пустое описание расширения.");
      }
      insert(extension.closeStart, flags.toString());
      if (!values.isEmpty()) {
        insertions.add(new Insertion(extension.end, eol + values.substring(0, values.length() - eol.length())));
      }
    } else {
      Element records = to.child("RegisterRecords");
      insert(records == null ? to.closeStart : records.start, values.toString());
    }
  }

  private String name(Element node) {
    return edt ? node.value("name") : node.child("Properties").value("Name");
  }

  private Element existing(Element parent, Element field) {
    if (parent == null) {
      return null;
    }
    for (Element node : parent.children(field.local)) {
      if (name(node).equalsIgnoreCase(name(field))) {
        String belonging = edt ? node.value("objectBelonging") : node.child("Properties").value("ObjectBelonging");
        if (!"Adopted".equals(belonging)) {
          throw new IllegalArgumentException("В расширении уже есть собственное поле " + name(field) + ".");
        }
        return node;
      }
    }
    return null;
  }

  private String fields(Element from, Element to, String prefix, String pad) {
    StringBuilder result = new StringBuilder();
    Set<String> fields = Set.of(attribute, edt ? "dimensions" : "Dimension", edt ? "resources" : "Resource");
    for (Element field : from.children) {
      if (!fields.contains(field.local) || !used.contains(prefix + "*") && !used.contains(prefix + name(field))
          || existing(to, field) != null) {
        continue;
      }
      Element type = edt ? field.child("type") : field.child("Properties").child("Type");
      types.add(type);
      result.append(project(field, type, pad, null));
    }
    return result.toString();
  }

  private String project(Element field, Element type, String pad, String children) {
    String id = field.attributes.get("uuid");
    String seed = "borrow|" + id;
    String uuid = DistinctUuidRewrite.remapDeterministic(id, seed);
    Element generated = field.child(edt ? "producedTypes" : "InternalInfo");
    String info = generated == null ? (edt ? "" : pad + unit + "<InternalInfo/>" + eol) : pad + unit
      + DistinctUuidRewrite.remapDeterministic(source.substring(generated.start, generated.end), seed) + eol;
    String start = pad + "<" + field.name + " uuid=\"" + uuid + "\"";
    String line = eol + pad + unit;
    String end = pad + "</" + field.name + ">" + eol;
    if (edt) {
      String flags = mapping ? pad + "    <extendedConfigurationObject>Checked</extendedConfigurationObject>" + eol : "";
      if (type != null) {
        flags += typeExtension(source, type, pad + "    ", eol);
      }
      String kind = type == null ? "MdObjectExtension" : "BasicFeatureExtension";
      return start + (mapping ? " extendedConfigurationObject=\"" + id + "\"" : "") + ">" + eol
        + info + pad + "  <name>" + name(field) + "</name>" + line + "<objectBelonging>Adopted</objectBelonging>"
        + line + "<extension xsi:type=\"mdclassExtension:" + kind + "\""
        + (flags.isEmpty() ? "/>" : ">" + eol + flags + pad + "  </extension>") + eol
        + (children == null ? "" : children) + end;
    }
    String inner = line + unit;
    String content = type == null ? "" : inner + source.substring(type.start, type.end);
    return start + ">" + eol + info + pad + "\t<Properties>" + inner + "<ObjectBelonging>Adopted</ObjectBelonging>"
      + inner + "<Name>" + name(field) + "</Name>" + inner + "<Comment/>"
      + (mapping ? inner + "<ExtendedConfigurationObject>" + id + "</ExtendedConfigurationObject>" : "")
      + content + line + "</Properties>" + eol
      + (children == null ? "" : pad + "\t<ChildObjects>" + eol + children + pad + "\t</ChildObjects>" + eol) + end;
  }

  static String typeExtension(String xml, Element type, String pad, String eol) {
    StringBuilder result = new StringBuilder(pad + "<typeExtension>" + eol);
    String line = eol + pad + "  ";
    for (Element child : type.children) {
      if (child.local.equals("types")) {
        result.append(pad + "  <types>" + line + "  <state>Checked</state>" + line + "  <type>"
          + child.value() + "</type>" + line + "</types>" + eol);
      } else {
        String oldPad = XmlLines.indentAt(xml, child.start);
        result.append(pad).append("  ").append(xml.substring(child.start, child.end)
          .replace("\r\n", "\n").replace("\n" + oldPad, line)).append(eol);
      }
    }
    return result.append(pad).append("</typeExtension>").append(eol).toString();
  }
}
