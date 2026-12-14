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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Изменения состава и граф журналов, ссылающихся на документ или его реквизит. */
final class DocumentJournalReferences {

  private final String target;
  private final String replacement;
  private final Map<Path, String> updates = new LinkedHashMap<>();

  private DocumentJournalReferences(String target, String replacement) {
    this.target = target;
    this.replacement = replacement;
  }

  /** При удалении нельзя молча убрать документ из журнала или оставить графу без источника. */
  static void ensureUnused(Path objectXml, String attribute) throws IOException {
    prepare(objectXml, attribute, null);
  }

  /** Проверяем все затронутые журналы до изменения самого документа. */
  static DocumentJournalReferences prepare(Path objectXml, String attribute, String newName) throws IOException {
    String document = CfLayout.objectDirectory(objectXml).getFileName().toString();
    String prefix = attribute == null ? "Document." : "Document." + document + ".Attribute.";
    var plan = new DocumentJournalReferences(prefix + (attribute == null ? document : attribute),
      newName == null ? null : prefix + newName);
    Path directory = objectXml.toAbsolutePath().getParent();
    Path journals = directory.resolveSibling("DocumentJournals");
    if (directory.endsWith("Documents") && Files.isDirectory(journals)) {
      try (var files = Files.newDirectoryStream(journals, "*.xml")) {
        for (Path file : files) {
          plan.read(file);
        }
      }
    }
    return plan;
  }

  private void read(Path file) throws IOException {
    String xml = Files.readString(file);
    var journal = XmlTextRegions.parse(xml).child("DocumentJournal");
    if (journal == null) {
      return;
    }
    String name = CfLayout.objectDirectory(file).getFileName().toString();
    List<XmlGranularPatch.Replacement> changes = new ArrayList<>();
    collect(journal.child("Properties"), "RegisteredDocuments", name, changes);
    var children = journal.child("ChildObjects");
    if (children != null) {
      for (var column : children.children("Column")) {
        var properties = column.child("Properties");
        if (properties == null) {
          continue;
        }
        String owner = name + "." + properties.value("Name");
        if (collect(properties, "References", owner, changes) && SupportRules.isEnforced()) {
          var rules = SupportRules.rulesFor(file);
          if (rules != null && "locked".equals(rules.effectiveState(column.attributes.get("uuid")))) {
            throw new IllegalStateException("Графа журнала " + owner + " на поддержке без возможности изменения.");
          }
        }
      }
    }
    if (!changes.isEmpty()) {
      SupportRules.ensureEditable(file);
      updates.put(file, XmlGranularPatch.apply(xml, changes));
    }
  }

  private boolean collect(XmlTextRegions.Element properties, String list, String owner,
                          List<XmlGranularPatch.Replacement> changes) {
    var references = properties == null ? null : properties.child(list);
    if (references == null) {
      return false;
    }
    int before = changes.size();
    for (var item : references.children("Item")) {
      String value = item.value().trim();
      if (!"MDObjectRef".equals(item.type) || !value.equals(target) && !value.startsWith(target + ".")) {
        continue;
      }
      if (replacement == null) {
        throw new IllegalArgumentException("На " + target + " ссылается журнал документов " + owner + ".");
      }
      changes.add(new XmlGranularPatch.Replacement(item.openEnd, item.closeStart,
        replacement + value.substring(target.length())));
    }
    return changes.size() != before;
  }

  void write() throws IOException {
    for (var entry : updates.entrySet()) {
      Files.writeString(entry.getKey(), entry.getValue());
    }
  }
}
