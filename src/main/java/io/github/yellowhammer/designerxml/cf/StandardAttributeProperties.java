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
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtSupportRules;
import jakarta.xml.bind.JAXBException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Переопределения стандартных реквизитов основной таблицы объекта. */
public final class StandardAttributeProperties {
  private static final String XR = "http://v8.1c.ru/8.3/xcf/readable";
  private static final String CORE = "http://v8.1c.ru/8.1/data/core";
  private static final String XSI = "http://www.w3.org/2001/XMLSchema-instance";
  private static final String XS = "http://www.w3.org/2001/XMLSchema";
  private static final Set<String> FILL = Set.of("", "DontCheck", "ShowError");
  private static final Set<String> QUICK = Set.of("", "Auto", "Use", "DontUse");
  private static final Set<String> CHANGE = Set.of("", "Clear", "DontChange");

  private StandardAttributeProperties() {
  }

  public record Properties(String synonym, String comment, String toolTip, String fillChecking, String quickChoice,
                           String choiceForm, List<Link> links) {
  }

  public record Link(String name, String dataPath, String valueChange) {
  }

  public record Entry(String name, String label, Properties properties) {
  }

  public record Data(String generation, List<Entry> attributes) {
  }

  public record Change(String generation, Map<String, Properties> edits) {
  }

  public static Data read(Path object, SchemaVersion version) throws IOException, JAXBException {
    return new Source(object, version).data();
  }

  public static void write(Path object, SchemaVersion version, Change change) throws IOException, JAXBException {
    var source = new Source(object, version);
    if (source.edt) {
      EdtSupportRules.ensureEditable(object);
    } else {
      SupportRules.ensureEditable(object);
    }
    if (change == null || change.edits() == null || !source.generation().equals(change.generation())) {
      throw new IllegalArgumentException("Стандартные реквизиты изменились на диске. Перечитайте объект.");
    }
    String updated = source.apply(change.edits());
    if (!source.xml.equals(updated)) {
      XmlTextRegions.parse(updated);
      Files.writeString(object, updated);
    }
  }

  private static final class Source {
    final boolean edt;
    final String xml;
    final String indent;
    final String eol;
    final String language;
    final Element owner;
    final Element wrapper;
    final Map<String, String> labels;
    final Map<String, Element> stored = new LinkedHashMap<>();

    Source(Path file, SchemaVersion version) throws IOException, JAXBException {
      edt = EdtLayout.isObjectFile(file);
      xml = Files.readString(file);
      eol = XmlGranularPatch.fileEol(xml);
      indent = edt ? "  " : "\t";
      language = ConfigurationLanguage.codeOf(file);
      Element root = XmlTextRegions.parse(xml);
      Element object = edt ? root : root.children.stream().filter(element ->
        MdObjectXmlRegions.MD_CLASSES.equals(element.namespace)).findFirst().orElseThrow(
          () -> new IOException("В файле нет объекта метаданных."));
      owner = edt ? object : object.child("Properties");
      if (owner == null) {
        throw new IOException("В файле нет свойств объекта.");
      }
      wrapper = edt ? null : owner.child("StandardAttributes");
      List<Element> rows = edt ? owner.children("standardAttributes")
        : wrapper == null ? List.of() : wrapper.children("StandardAttribute");
      for (Element row : rows) {
        String name = edt ? row.value("name") : row.attributes.get("name");
        if (name != null && !name.isBlank()) {
          stored.put(name, row);
        }
      }
      labels = available(file, version, object.local);
    }

    String generation() {
      var fields = new StringBuilder();
      stored.values().forEach(row -> fields.append(xml, row.start, row.end));
      return XmlTextRegions.generation(fields.toString());
    }

    Data data() {
      return new Data(generation(), labels.entrySet().stream().map(entry ->
        new Entry(entry.getKey(), entry.getValue(), properties(stored.get(entry.getKey())))).toList());
    }

    private Properties properties(Element row) {
      return new Properties(localString(row, "Synonym"), property(row, "Comment"), localString(row, "ToolTip"),
        property(row, "FillChecking"), property(row, "QuickChoice"), property(row, "ChoiceForm"), links(row));
    }

    private String property(Element row, String name) {
      return row == null ? "" : row.value(tag(name));
    }

    private String localString(Element row, String name) {
      Element entry = translation(row, name);
      return entry == null ? "" : entry.value(edt ? "value" : "content");
    }

    private Element translation(Element row, String name) {
      if (row == null) {
        return null;
      }
      List<Element> entries = edt ? row.children(tag(name))
        : row.child(name) == null ? List.of() : row.child(name).children("item");
      return entries.stream().filter(node -> language.equals(node.value(edt ? "key" : "lang"))).findFirst().orElse(null);
    }

    private List<Link> links(Element row) {
      if (row == null) {
        return List.of();
      }
      Element group = row.child("ChoiceParameterLinks");
      List<Element> entries = edt ? row.children("choiceParameterLinks")
        : group == null ? List.of() : group.children("Link");
      return entries.stream().map(link -> new Link(link.value(tag("Name")),
        link.value(tag("DataPath")), link.value(tag("ValueChange")))).toList();
    }

    String apply(Map<String, Properties> edits) {
      var reps = new ArrayList<XmlGranularPatch.Replacement>();
      var additions = new StringBuilder();
      Element parent = edt || wrapper == null ? owner : wrapper;
      String offset = leading(parent.start) + indent;
      for (var entry : edits.entrySet()) {
        if (!labels.containsKey(entry.getKey())) {
          throw new IllegalArgumentException("Стандартный реквизит недоступен: " + entry.getKey());
        }
        Properties next = entry.getValue();
        validate(next);
        Element row = stored.get(entry.getKey());
        Properties before = properties(row);
        if (before.equals(next)) {
          continue;
        }
        if (row == null) {
          additions.append(newRow(entry.getKey(), next, offset + (!edt && wrapper == null ? indent : "")));
        } else {
          patch(row, before, next, reps);
        }
      }
      if (!additions.isEmpty()) {
        if (!edt && wrapper == null) {
          additions.insert(0, offset + "<StandardAttributes>" + eol).append(offset).append("</StandardAttributes>").append(eol);
        }
        append(parent, additions.toString(), reps);
      }
      return XmlGranularPatch.apply(xml, reps);
    }

    private void patch(Element row, Properties before, Properties after, List<XmlGranularPatch.Replacement> reps) {
      String offset = leading(row.start) + indent;
      var additions = new StringBuilder();
      localized(row, "Synonym", before.synonym(), after.synonym(), offset, additions, reps);
      scalar(row, "Comment", before.comment(), after.comment(), offset, additions, reps);
      localized(row, "ToolTip", before.toolTip(), after.toolTip(), offset, additions, reps);
      scalar(row, "FillChecking", before.fillChecking(), after.fillChecking(), offset, additions, reps);
      scalar(row, "QuickChoice", before.quickChoice(), after.quickChoice(), offset, additions, reps);
      scalar(row, "ChoiceForm", before.choiceForm(), after.choiceForm(), offset, additions, reps);
      if (!before.links().equals(after.links())) {
        String markup = linksMarkup(after.links(), offset);
        List<Element> old = row.children(tag("ChoiceParameterLinks"));
        if (old.isEmpty()) {
          additions.append(markup);
        } else {
          var first = removal(old.getFirst());
          reps.add(new XmlGranularPatch.Replacement(first.start(), first.end(), markup));
          old.stream().skip(1).map(this::removal).forEach(reps::add);
        }
      }
      if (!additions.isEmpty()) {
        append(row, additions.toString(), reps);
      }
    }

    private void localized(Element row, String name, String before, String next, String offset, StringBuilder additions,
                           List<XmlGranularPatch.Replacement> reps) {
      if (before.equals(next)) {
        return;
      }
      Element entry = translation(row, name);
      if (entry != null) {
        if (next.isEmpty()) {
          reps.add(removal(entry));
        } else {
          Element value = entry.child(edt ? "value" : "content");
          if (value == null) {
            append(entry, offset + indent + text(edt ? "value" : "v8:content", next) + eol, reps);
          } else {
            reps.add(value.empty() ? new XmlGranularPatch.Replacement(value.openEnd - 2, value.end,
              ">" + escape(next) + "</" + value.name + ">")
              : new XmlGranularPatch.Replacement(value.openEnd, value.closeStart, escape(next)));
          }
        }
        return;
      }
      Element group = edt ? null : row.child(name);
      if (group == null) {
        additions.append(localMarkup(name, next, offset));
      } else {
        append(group, translationMarkup(next, offset + indent), reps);
      }
    }

    private void scalar(Element row, String name, String before, String next, String offset, StringBuilder additions,
                        List<XmlGranularPatch.Replacement> reps) {
      if (before.equals(next)) {
        return;
      }
      Element old = row.child(tag(name));
      if (old == null) {
        additions.append(scalarMarkup(name, next, offset));
      } else if (next.isEmpty()) {
        reps.add(removal(old));
      } else if (old.empty()) {
        reps.add(new XmlGranularPatch.Replacement(old.openEnd - 2, old.end,
          ">" + escape(next) + "</" + old.name + ">"));
      } else {
        reps.add(new XmlGranularPatch.Replacement(old.openEnd, old.closeStart, escape(next)));
      }
    }

    private String newRow(String name, Properties p, String offset) {
      String inner = offset + indent;
      String open = edt ? "<standardAttributes>" : "<xr:StandardAttribute xmlns:xr=\"" + XR + "\" name=\"" + name + "\">";
      String close = edt ? "</standardAttributes>" : "</xr:StandardAttribute>";
      return offset + open + eol + (edt ? inner + text("name", name) + eol : "")
        + localMarkup("Synonym", p.synonym(), inner) + scalarMarkup("Comment", p.comment(), inner)
        + localMarkup("ToolTip", p.toolTip(), inner) + scalarMarkup("FillChecking", p.fillChecking(), inner)
        + scalarMarkup("QuickChoice", p.quickChoice(), inner) + scalarMarkup("ChoiceForm", p.choiceForm(), inner)
        + linksMarkup(p.links(), inner) + offset + close + eol;
    }

    private String scalarMarkup(String name, String value, String offset) {
      return value.isEmpty() ? "" : offset + (edt ? text(tag(name), value)
        : "<xr:" + name + " xmlns:xr=\"" + XR + "\">" + escape(value) + "</xr:" + name + ">") + eol;
    }

    private String localMarkup(String name, String value, String offset) {
      if (value.isEmpty()) {
        return "";
      }
      if (edt) {
        return offset + "<" + tag(name) + ">" + eol + offset + indent + text("key", language) + eol
          + offset + indent + text("value", value) + eol + offset + "</" + tag(name) + ">" + eol;
      }
      return offset + "<xr:" + name + " xmlns:xr=\"" + XR + "\">" + eol + translationMarkup(value, offset + indent)
        + offset + "</xr:" + name + ">" + eol;
    }

    private String translationMarkup(String value, String offset) {
      return offset + "<v8:item xmlns:v8=\"" + CORE + "\">" + eol + offset + indent + text("v8:lang", language)
        + eol + offset + indent + text("v8:content", value) + eol + offset + "</v8:item>" + eol;
    }

    private String linksMarkup(List<Link> links, String offset) {
      if (links.isEmpty()) {
        return "";
      }
      StringBuilder result = new StringBuilder();
      String inner = offset + indent;
      if (!edt) {
        result.append(offset).append("<xr:ChoiceParameterLinks xmlns:xr=\"").append(XR).append("\">").append(eol);
      }
      for (Link link : links) {
        if (edt) {
          result.append(offset).append("<choiceParameterLinks>").append(eol)
            .append(inner).append(text("name", link.name())).append(eol)
            .append(inner).append(text("dataPath", link.dataPath())).append(eol);
          if (!link.valueChange().isEmpty()) {
            result.append(inner).append(text("valueChange", link.valueChange())).append(eol);
          }
          result.append(offset).append("</choiceParameterLinks>").append(eol);
        } else {
          String fieldOffset = inner + indent;
          result.append(inner).append("<xr:Link>").append(eol)
            .append(fieldOffset).append(text("xr:Name", link.name())).append(eol)
            .append(fieldOffset).append("<xr:DataPath xmlns:xsi=\"").append(XSI)
            .append("\" xmlns:xs=\"").append(XS).append("\" xsi:type=\"xs:string\">")
            .append(escape(link.dataPath())).append("</xr:DataPath>").append(eol);
          if (!link.valueChange().isEmpty()) {
            result.append(fieldOffset).append(text("xr:ValueChange", link.valueChange())).append(eol);
          }
          result.append(inner).append("</xr:Link>").append(eol);
        }
      }
      return edt ? result.toString() : result.append(offset).append("</xr:ChoiceParameterLinks>").append(eol).toString();
    }

    private String tag(String name) {
      return edt ? Character.toLowerCase(name.charAt(0)) + name.substring(1) : name;
    }

    private void append(Element parent, String content, List<XmlGranularPatch.Replacement> reps) {
      if (parent.empty()) {
        reps.add(new XmlGranularPatch.Replacement(parent.openEnd - 2, parent.end,
          ">" + eol + content + leading(parent.start) + "</" + parent.name + ">"));
        return;
      }
      int at = parent.closeStart - leading(parent.closeStart).length();
      String insert = at == parent.closeStart && xml.charAt(at - 1) != '\n'
        ? eol + content + leading(parent.start) : content;
      reps.add(new XmlGranularPatch.Replacement(at, at, insert));
    }

    private XmlGranularPatch.Replacement removal(Element row) {
      int start = row.start - leading(row.start).length();
      int end = xml.indexOf('\n', row.end);
      return end >= 0 && xml.substring(row.end, end).isBlank()
        ? new XmlGranularPatch.Replacement(start, end + 1, "")
        : new XmlGranularPatch.Replacement(start, row.end, "");
    }

    private String leading(int at) {
      String prefix = xml.substring(xml.lastIndexOf('\n', at - 1) + 1, at);
      return prefix.isBlank() ? prefix : "";
    }
  }

  private static Map<String, String> available(Path file, SchemaVersion version, String kind)
    throws IOException, JAXBException {
    Map<String, String> canonical = StandardAttributeLabels.ofObject(kind);
    if (canonical.isEmpty()) {
      return canonical;
    }
    Map<String, Object> tables = MdQueryTables.read(file, version, "en");
    var result = new LinkedHashMap<String, String>();
    if (tables.get("tables") instanceof List<?> list && !list.isEmpty() && list.getFirst() instanceof Map<?, ?> table
      && table.get("fields") instanceof List<?> fields) {
      for (Object entry : fields) {
        if (entry instanceof Map<?, ?> field && "standard".equals(field.get("kind"))
          && field.get("name") instanceof String name && canonical.containsKey(name)) {
          result.put(name, canonical.get(name));
        }
      }
    }
    return result;
  }

  private static void validate(Properties p) {
    if (p == null || p.synonym() == null || p.comment() == null || p.toolTip() == null || p.choiceForm() == null
      || p.fillChecking() == null || !FILL.contains(p.fillChecking())
      || p.quickChoice() == null || !QUICK.contains(p.quickChoice()) || p.links() == null) {
      throw new IllegalArgumentException("Некорректные свойства стандартного реквизита.");
    }
    if (!p.choiceForm().isEmpty() && !p.choiceForm().matches("[\\p{L}\\p{Nd}_.]+")) {
      throw new IllegalArgumentException("Некорректная ссылка на форму выбора.");
    }
    for (Link link : p.links()) {
      if (link == null || link.name() == null || link.name().isBlank() || link.dataPath() == null
        || link.dataPath().isBlank() || link.valueChange() == null || !CHANGE.contains(link.valueChange())) {
        throw new IllegalArgumentException("Заполните имя и путь связи параметра выбора.");
      }
    }
  }

  private static String text(String tag, String value) {
    return "<" + tag + ">" + escape(value) + "</" + tag + ">";
  }

  private static String escape(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\r", "&#13;");
  }
}
