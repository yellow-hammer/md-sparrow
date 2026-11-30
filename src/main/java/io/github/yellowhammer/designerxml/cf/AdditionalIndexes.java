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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Дополнительные индексы таблиц в выгрузке конфигуратора и в EDT. */
public final class AdditionalIndexes {

  private static final String DESIGNER_NS = "http://v8.1c.ru/8.3/xcf/extrnprops";
  private static final String EDT_NS = "http://g5.1c.ru/v8/dt/md/aindex";
  private static final Set<String> KINDS = Set.of(
    "AccountingRegister", "AccumulationRegister", "BusinessProcess", "CalculationRegister", "Catalog",
    "ChartOfAccounts", "ChartOfCalculationTypes", "ChartOfCharacteristicTypes", "DocumentJournal", "Document",
    "ExchangePlan", "InformationRegister", "Sequence", "Task");
  private static final Pattern NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{Nd}_]*");

  private AdditionalIndexes() {
  }

  public record Data(String generation, List<Index> indexes) {
  }

  public record Index(String id, String name, String table, List<String> indexedFields, List<String> additionalFields) {
  }

  public static Data read(Path object, SchemaVersion version) throws IOException {
    return new Source(object, version).data();
  }

  public static void write(Path object, SchemaVersion version, Data change) throws IOException {
    Source source = new Source(object, version);
    if (source.edt) {
      EdtSupportRules.ensureEditable(object);
    } else {
      SupportRules.ensureEditable(object);
    }
    if (change == null || change.indexes() == null || !source.data().generation().equals(change.generation())) {
      throw new IllegalArgumentException("Дополнительные индексы изменились на диске. Перечитайте объект.");
    }
    source.write(change.indexes());
  }

  private static final class Source {
    private final boolean edt;
    private final SchemaVersion version;
    private final Path file;
    private final String objectRef;
    private final String xml;
    private final String eol;
    private final String indent;
    private final Element root;
    private final Map<String, Index> indexes = new LinkedHashMap<>();

    Source(Path object, SchemaVersion version) throws IOException {
      this.version = version;
      edt = EdtLayout.isObjectFile(object);
      var target = ObjectRights.target(object);
      if (!KINDS.contains(target.kind()) || (!edt && version.compareTo(SchemaVersion.V2_19) < 0)) {
        throw new IllegalArgumentException("У этого объекта нет дополнительных индексов в выбранном формате.");
      }
      objectRef = target.object();
      file = edt ? object.resolveSibling("AdditionalIndexes.aindex")
        : CfLayout.objectDirectory(object).resolve("Ext").resolve("AdditionalIndexes.xml");
      boolean exists = Files.exists(file);
      xml = exists ? Files.readString(file) : "";
      eol = exists ? XmlGranularPatch.fileEol(xml) : edt ? "\n" : "\r\n";
      indent = edt ? "  " : "\t";
      root = exists ? XmlTextRegions.parse(xml) : null;
      if (root != null) {
        if (!"AdditionalIndexes".equals(root.local) || !(edt ? EDT_NS : DESIGNER_NS).equals(root.namespace)) {
          throw new IOException("Файл дополнительных индексов имеет неизвестный формат.");
        }
        for (Element node : root.children(itemTag())) {
          Index index = index(node);
          if (index.id() == null || index.id().isBlank() || indexes.putIfAbsent(index.id(), index) != null) {
            throw new IOException("Некорректный идентификатор дополнительного индекса.");
          }
        }
      }
    }

    Data data() {
      return new Data(XmlTextRegions.generation(xml), List.copyOf(indexes.values()));
    }

    void write(List<Index> next) throws IOException {
      if (List.copyOf(indexes.values()).equals(next)) {
        return;
      }
      Map<String, Index> changes = validate(next);
      if (next.isEmpty()) {
        Files.deleteIfExists(file);
        return;
      }
      if (root == null) {
        String head = edt ? "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + eol
            + "<aindex:AdditionalIndexes xmlns:aindex=\"" + EDT_NS + "\">"
          : "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + eol
            + "<AdditionalIndexes xmlns=\"" + DESIGNER_NS + "\" xmlns:v8=\"http://v8.1c.ru/8.1/data/core\""
            + " xmlns:xr=\"http://v8.1c.ru/8.3/xcf/readable\" xmlns:xs=\"http://www.w3.org/2001/XMLSchema\""
            + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" version=\""
            + version.metadataObjectVersionAttribute() + "\">";
        String close = edt ? "</aindex:AdditionalIndexes>" : "</AdditionalIndexes>";
        Files.createDirectories(file.getParent());
        Files.writeString(file, head + newItems(next) + eol + close + (edt ? eol : ""));
        return;
      }
      var replacements = new ArrayList<XmlGranularPatch.Replacement>();
      for (Element node : root.children(itemTag())) {
        Index before = index(node);
        Index after = changes.get(before.id());
        if (after == null) {
          replacements.add(remove(node));
        } else if (!before.equals(after)) {
          patchItem(node, before, after, replacements);
        }
      }
      String additions = newItems(next.stream().filter(index -> !indexes.containsKey(index.id())).toList());
      if (!additions.isEmpty()) {
        if (root.empty()) {
          replacements.add(new XmlGranularPatch.Replacement(root.openEnd - 2, root.end,
            ">" + additions + eol + "</" + root.name + ">"));
        } else {
          int at = root.closeStart;
          String insertion = xml.charAt(at - 1) == '\n' ? additions.substring(eol.length()) + eol : additions + eol;
          replacements.add(new XmlGranularPatch.Replacement(at, at, insertion));
        }
      }
      String written = XmlGranularPatch.apply(xml, replacements);
      XmlTextRegions.parse(written);
      Files.writeString(file, written);
    }

    private Map<String, Index> validate(List<Index> next) {
      Map<String, Index> result = new LinkedHashMap<>();
      Set<String> names = new HashSet<>();
      for (Index index : next) {
        if (index == null || index.id() == null || index.name() == null || index.table() == null
          || index.indexedFields() == null || index.additionalFields() == null) {
          throw new IllegalArgumentException("Не заполнены поля дополнительного индекса.");
        }
        if (!indexes.containsKey(index.id())) {
          UUID.fromString(index.id());
        }
        if (result.putIfAbsent(index.id(), index) != null || !names.add(index.name().toLowerCase(Locale.ROOT))) {
          throw new IllegalArgumentException("Повторяется имя или идентификатор индекса: " + index.name());
        }
        if (!NAME.matcher(index.name()).matches()) {
          throw new IllegalArgumentException("Некорректное имя индекса: " + index.name());
        }
        Index previous = indexes.get(index.id());
        String prefix = objectRef + ".TabularSection.";
        if (!objectRef.equals(index.table()) && !(index.table().startsWith(prefix)
          && NAME.matcher(index.table().substring(prefix.length())).matches())
          && (previous == null || !index.table().equals(previous.table()))) {
          throw new IllegalArgumentException("Таблица индекса не относится к объекту: " + index.table());
        }
        List<String> fields = new ArrayList<>(index.indexedFields());
        fields.addAll(index.additionalFields());
        if (index.indexedFields().isEmpty() || fields.size() > 16
          || fields.stream().anyMatch(field -> field == null || field.isBlank())
          || fields.stream().map(field -> field.toLowerCase(Locale.ROOT)).distinct().count() != fields.size()) {
          throw new IllegalArgumentException("У индекса должны быть ключевые поля, без повторов, всего до 16 полей.");
        }
      }
      return result;
    }

    private Index index(Element node) {
      return new Index(edt ? node.value("id") : node.id, node.value(tag("Name")), node.value(tag("Table")),
        fields(node, "IndexedFields"), fields(node, "AdditionalFields"));
    }

    private List<String> fields(Element node, String name) {
      List<Element> groups = node.children(tag(name));
      return groups.stream().flatMap(group -> edt ? java.util.stream.Stream.of(group.value("path"))
        : group.children("Field").stream().map(Element::value)).toList();
    }

    private String itemTag() {
      return edt ? "indexes" : "AdditionalIndex";
    }

    private String tag(String name) {
      return edt ? Character.toLowerCase(name.charAt(0)) + name.substring(1) : name;
    }

    private String newItems(List<Index> items) {
      String offset = indent.repeat(2);
      StringBuilder body = new StringBuilder();
      for (Index index : items) {
        body.append(eol).append(indent).append('<').append(itemTag())
          .append(edt ? ">" : " id=\"" + UUID.fromString(index.id()) + "\">");
        if (edt) {
          body.append(eol).append(offset).append(text("id", index.id()));
        }
        body.append(eol).append(offset).append(text(tag("Name"), index.name()));
        body.append(eol).append(offset).append(text(tag("Table"), index.table()));
        body.append(fieldsMarkup("IndexedFields", index.indexedFields(), offset));
        body.append(fieldsMarkup("AdditionalFields", index.additionalFields(), offset));
        body.append(eol).append(indent).append("</").append(itemTag()).append('>');
      }
      return body.toString();
    }

    private void patchItem(Element node, Index before, Index after, List<XmlGranularPatch.Replacement> reps)
      throws IOException {
      replaceText(node, tag("Name"), before.name(), after.name(), reps);
      replaceText(node, tag("Table"), before.table(), after.table(), reps);
      replaceFields(node, "IndexedFields", before.indexedFields(), after.indexedFields(), reps);
      replaceFields(node, "AdditionalFields", before.additionalFields(), after.additionalFields(), reps);
    }

    private void replaceText(Element node, String tag, String before, String after,
                             List<XmlGranularPatch.Replacement> reps) throws IOException {
      if (before.equals(after)) {
        return;
      }
      Element old = node.child(tag);
      if (old == null) {
        throw new IOException("В индексе отсутствует обязательное поле " + tag);
      }
      reps.add(old.empty() ? new XmlGranularPatch.Replacement(old.start, old.end, text(old.name, after))
        : new XmlGranularPatch.Replacement(old.openEnd, old.closeStart, escape(after)));
    }

    private void replaceFields(Element node, String key, List<String> before, List<String> after,
                               List<XmlGranularPatch.Replacement> reps) {
      if (before.equals(after)) {
        return;
      }
      List<Element> old = node.children(tag(key));
      String contents = fieldsMarkup(key, after, indent.repeat(2));
      int at = old.isEmpty() ? lineStartBefore(node.closeStart) : remove(old.getFirst()).start();
      String insertion = contents.isEmpty() ? "" : contents.substring(eol.length()) + eol;
      if (old.isEmpty()) {
        reps.add(new XmlGranularPatch.Replacement(at, at, insertion));
      } else {
        var first = remove(old.getFirst());
        reps.add(new XmlGranularPatch.Replacement(first.start(), first.end(), insertion));
        old.stream().skip(1).map(this::remove).forEach(reps::add);
      }
    }

    private String fieldsMarkup(String key, List<String> fields, String offset) {
      if (fields.isEmpty()) {
        return "";
      }
      String name = tag(key);
      String open = eol + offset + "<" + name + ">";
      String close = eol + offset + "</" + name + ">";
      StringBuilder result = new StringBuilder();
      if (!edt) {
        result.append(open);
      }
      for (String value : fields) {
        if (edt) {
          result.append(open);
        }
        result.append(eol).append(offset).append(indent).append(text(edt ? "path" : "Field", value));
        if (edt) {
          result.append(close);
        }
      }
      return edt ? result.toString() : result.append(close).toString();
    }

    private int lineStartBefore(int at) {
      int lineStart = xml.lastIndexOf('\n', at - 1) + 1;
      return xml.substring(lineStart, at).isBlank() ? lineStart : at;
    }

    private XmlGranularPatch.Replacement remove(Element node) {
      int at = lineStartBefore(node.start);
      int end = xml.indexOf('\n', node.end);
      if (end >= 0 && xml.substring(node.end, end).isBlank()) {
        return new XmlGranularPatch.Replacement(at, end + 1, "");
      }
      return new XmlGranularPatch.Replacement(at, node.end, "");
    }
  }

  private static String text(String tag, String value) {
    return "<" + tag + ">" + escape(value) + "</" + tag + ">";
  }

  private static String escape(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
