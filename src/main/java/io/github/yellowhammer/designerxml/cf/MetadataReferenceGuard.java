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

import io.github.yellowhammer.designerxml.Cancellation;
import io.github.yellowhammer.edt.EdtLayout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Ссылки, которые нельзя оставить при переименовании или удалении из дерева метаданных. */
public final class MetadataReferenceGuard {

  private static final int DISPLAY_LIMIT = 3;
  private final ObjectRights.Target owner;
  private final String target;
  private final Pattern candidate;
  private final Set<String> usages = new LinkedHashSet<>();

  private MetadataReferenceGuard(ObjectRights.Target owner, String childPath) {
    this.owner = owner;
    target = owner.object() + (childPath == null ? "" : "." + childPath);
    // В типе значения вместо Catalog указано CatalogRef. Имя объекта в обоих случаях идёт после точки.
    candidate = Pattern.compile(Pattern.quote(target.substring(target.indexOf('.'))),
      Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  }

  /**
   * Проверяет состав текущей конфигурации до первой записи. Состав других расширений не затрагивает.
   *
   * @param objectFile описание объекта в выгрузке или проекте EDT
   * @param childPath путь дочернего узла относительно владельца, null для самого объекта
   * @throws IOException если описание не удалось прочитать
   * @throws IllegalArgumentException если остаются ссылки на объект или узел
   */
  public static void ensureUnused(Path objectFile, String childPath) throws IOException {
    Path file = objectFile.toAbsolutePath().normalize();
    boolean edt = EdtLayout.isObjectFile(file);
    Path directory = edt ? file.getParent().getParent() : file.getParent();
    if (directory == null || directory.getParent() == null
        || !CfObjectPathResolver.subdirsByType().containsValue(directory.getFileName().toString())) {
      return;
    }
    Path configuration = directory.getParent().resolve(edt ? EdtLayout.CONFIGURATION_MDO : CfLayout.CONFIGURATION_XML);
    // Отдельное описание объекта и внешние обработки не имеют состава конфигурации.
    if (!Files.isRegularFile(configuration)) {
      return;
    }
    var guard = new MetadataReferenceGuard(ObjectRights.target(file), childPath);
    for (String source : ObjectRights.declaredObjects(configuration).values()) {
      Cancellation.checkpoint();
      if (!source.equalsIgnoreCase(guard.target)) {
        guard.inspect(configuration, source);
        if (guard.usages.size() > DISPLAY_LIMIT) {
          break;
        }
      }
    }
    if (!guard.usages.isEmpty()) {
      String action = guard.usages.size() == 1 ? " ссылается " : " ссылаются ";
      String names = String.join(", ", guard.usages.stream().limit(DISPLAY_LIMIT).toList());
      String rest = guard.usages.size() > DISPLAY_LIMIT ? " и другие" : "";
      throw new IllegalArgumentException("На " + guard.target + action + names + rest + ".");
    }
  }

  private void inspect(Path configuration, String source) throws IOException {
    int dot = source.indexOf('.');
    String kind = source.substring(0, dot);
    String name = source.substring(dot + 1);
    if ("Configuration".equals(kind)) {
      checkFile(configuration, source);
      return;
    }
    String directory = CfObjectPathResolver.subdirsByType().get(kind);
    if (directory == null) {
      return;
    }
    CatalogNameConstraints.check(name);
    Path folder = owner.sourceRoot().resolve(directory).resolve(name);
    Path description = owner.edt() ? folder.resolve(name + ".mdo") : folder.resolveSibling(name + ".xml");
    checkFile(description, source);
    if ("ExchangePlan".equals(kind) && !owner.edt()) {
      checkFile(folder.resolve("Ext/Content.xml"), source);
    } else if ("Role".equals(kind)) {
      checkFile(folder.resolve(owner.edt() ? "Rights.rights" : "Ext/Rights.xml"), source);
    } else if ("CalculationRegister".equals(kind) && !owner.edt()) {
      checkNested(folder.resolve("Recalculations"), source, "Recalculation");
    } else if ("Subsystem".equals(kind)) {
      checkNested(folder.resolve("Subsystems"), source, "Subsystem");
    }
  }

  private void checkNested(Path directory, String parent, String kind) throws IOException {
    if (!Files.isDirectory(directory)) {
      return;
    }
    try (var files = Files.newDirectoryStream(directory, owner.edt() ? "*" : "*.xml")) {
      for (Path entry : files) {
        if (usages.size() > DISPLAY_LIMIT) {
          break;
        }
        String fileName = entry.getFileName().toString();
        String name = owner.edt() ? fileName : fileName.substring(0, fileName.length() - 4);
        String source = parent + "." + kind + "." + name;
        checkFile(owner.edt() ? entry.resolve(name + ".mdo") : entry, source);
        if ("Subsystem".equals(kind)) {
          checkNested(directory.resolve(name).resolve("Subsystems"), source, kind);
        }
      }
    }
  }

  private void checkFile(Path file, String source) throws IOException {
    if (!Files.isRegularFile(file) || usages.contains(source)) {
      return;
    }
    String xml = Files.readString(file);
    if (candidate.matcher(xml).find() && references(XmlTextRegions.parse(xml), null, source)) {
      usages.add(source);
    }
  }

  private boolean references(XmlTextRegions.Element node, XmlTextRegions.Element parent, String source) {
    for (var child : node.children) {
      if (references(child, node, source)) {
        return true;
      }
    }
    if (!node.children.isEmpty() || parent == null || !referenceField(node, parent)) {
      return false;
    }
    String value = node.value().trim();
    if (value.isEmpty()) {
      return false;
    }
    if (source.startsWith("DocumentJournal.") && owner.kind().equals("Document")
        && (target.equals(owner.object()) || target.startsWith(owner.object() + ".Attribute."))
        && (node.local.equals("registeredDocuments") || node.local.equals("references")
          || parent.local.equals("RegisteredDocuments") || parent.local.equals("References"))) {
      // Эти ссылки переносит или проверяет DocumentJournalReferences.
      return false;
    }
    if (source.equals(owner.object()) && node.name.equals("xr:Field")
        && target.startsWith(owner.object() + ".Attribute.") && value.equals(target)) {
      // Собственные поля ввода и блокировки правит MdObjectChildMutations.
      return false;
    }
    if (value.equalsIgnoreCase(target) || value.regionMatches(true, 0, target + ".", 0, target.length() + 1)) {
      return true;
    }
    return target.equals(owner.object()) && MetadataRefParser.normalizeTypeRef(value)
      .filter(target::equalsIgnoreCase).isPresent();
  }

  private boolean referenceField(XmlTextRegions.Element node, XmlTextRegions.Element parent) {
    // В Configuration.mdo списки documents и subsystems задают состав. Его меняет сама операция.
    if (owner.edt() && parent.local.equals("Configuration")) {
      return node.local.startsWith("default");
    }
    if (ObjectSelfReferences.isReference(node, parent.type)) {
      return true;
    }
    return switch (node.local) {
      case "name" -> parent.local.equals("object");
      case "content" -> owner.edt();
      case "Object", "Metadata", "mdObject", "Location", "location", "TypeSet",
           "Addressing", "addressing", "AddressingDimension", "addressingDimension",
           "CurrentPerformer", "currentPerformer", "Schedule", "schedule", "ScheduleDate", "scheduleDate",
           "ScheduleValue", "scheduleValue", "RegisterDimension", "LeadingRegisterData",
           "ChartOfAccounts", "chartOfAccounts", "ChartOfCalculationTypes", "chartOfCalculationTypes",
           "Handler", "handler", "MethodName", "methodName", "Task", "task",
           "DefaultLanguage", "defaultLanguage", "defaultRoles", "documents", "registeredDocuments",
           "references", "registerRecords", "documentMap", "registerMap", "use" -> true;
      default -> false;
    };
  }
}
