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
import io.github.yellowhammer.edt.EdtBorrow;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtSupportRules;
import jakarta.xml.bind.JAXBException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Зависимости заимствованных реквизитов формы, функциональных опций и констант. */
public final class BorrowDependencies {
  private final Path configuration;
  private final Path source;
  private final Path target;
  private final SchemaVersion version;
  private final boolean edt;
  private final boolean mapping;
  private final Set<String> registered = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

  BorrowDependencies(Path configuration, Path source, Path target, SchemaVersion version, boolean edt)
      throws IOException {
    this.configuration = configuration;
    this.source = source;
    this.target = target;
    this.version = version;
    this.edt = edt;
    Element config = XmlTextRegions.parse(Files.readString(configuration));
    if (edt) {
      if (config.child("extension") == null) {
        throw new IllegalArgumentException("Укажите проект расширения.");
      }
      mapping = Boolean.parseBoolean(config.value("keepMappingToExtendedConfigurationObjectsByIDs"));
    } else {
      Element root = config.child("Configuration");
      if (root == null || !"Adopted".equals(root.child("Properties").value("ObjectBelonging"))) {
        throw new IllegalArgumentException("Укажите конфигурацию расширения.");
      }
      mapping = Boolean.parseBoolean(root.child("Properties").value("KeepMappingToExtendedConfigurationObjectsByIDs"));
    }
    loadReferences(config);
  }

  private void loadReferences(Element config) {
    Element objects = edt ? config : config.child("Configuration").child("ChildObjects");
    for (Element child : objects.children) {
      registered.add(edt ? child.value() : child.local + "." + child.value());
    }
  }

  static void afterBorrow(String kind, Path original, Path created, Path configuration, SchemaVersion version,
                          boolean edt) throws IOException, JAXBException {
    if (!"FunctionalOption".equals(kind) && !"Constant".equals(kind)) {
      return;
    }
    Path source = original.getParent().getParent();
    var dependencies = new BorrowDependencies(configuration, edt ? source.getParent() : source,
      edt ? configuration.getParent().getParent() : configuration.getParent(), version, edt);
    if ("Constant".equals(kind)) {
      dependencies.controlType(original, created, kind);
    } else {
      dependencies.includeLocation(original, created);
    }
  }

  /**
   * Переносит хранение опции или тип константы после регистрации объекта в расширении 1C:EDT.
   *
   * @param kind вид объекта
   * @param original описание объекта в основном проекте
   * @param created созданное описание заимствованного объекта
   * @param configuration описание конфигурации расширения
   * @throws IOException при ошибке чтения или записи
   */
  public static void afterEdtBorrow(String kind, Path original, Path created, Path configuration) throws IOException {
    try {
      afterBorrow(kind, original, created, configuration, null, true);
    } catch (JAXBException e) {
      throw new IOException("Не удалось заимствовать зависимости объекта.", e);
    }
  }

  private record ListSources(boolean custom, Map<String, Set<String>> sources) { }

  private ListSources listSources(Element attribute, Set<String> paths) {
    Element settings = attribute.child(edt ? "extInfo" : "Settings");
    if (settings == null || !("DynamicList".equals(settings.type) || "DynamicListExtInfo".equals(settings.type))) {
      return new ListSources(false, Map.of());
    }
    boolean custom = Boolean.parseBoolean(settings.value(edt ? "customQuery" : "ManualQuery"));
    return new ListSources(custom, custom ? DcsQueryModel.listSources(settings.value(edt ? "queryText" : "QueryText"))
      : Map.of(settings.value(edt ? "mainTable" : "MainTable"), paths));
  }

  /** Только существующие описания, в которых может понадобиться дополнить состав полей. */
  Set<Path> relatedFiles(Element attribute) throws IOException {
    Set<Path> result = new java.util.LinkedHashSet<>();
    for (String table : listSources(attribute, Set.of()).sources.keySet()) {
      addExisting(result, table);
    }
    for (Element options : attribute.children(edt ? "functionalOptions" : "FunctionalOptions")) {
      for (String option : optionNames(options)) {
        if (registered.contains(option)) {
          continue;
        }
        Path path = relativeObject((edt ? "" : "cfg:") + option);
        if (path != null) {
          String[] parts = location(source.resolve(path)).split("\\.");
          if (parts.length == 4) {
            addExisting(result, parts[0] + "." + parts[1]);
          }
        }
      }
    }
    return result;
  }

  private void addExisting(Set<Path> result, String table) {
    Path file = relativeObject((edt ? "" : "cfg:") + table);
    if (file != null && Files.isRegularFile(target.resolve(file))) {
      result.add(file);
    }
  }

  void include(Element attribute, Path form, Set<String> paths) throws IOException, JAXBException {
    Element type = attribute.child(edt ? "valueType" : "Type");
    includeDependencies(attribute);
    var list = listSources(attribute, paths);
    for (var entry : list.sources.entrySet()) {
      String reference = (edt ? "" : "cfg:") + entry.getKey();
      Path dependency = includeReference(reference);
      if (dependency == null || !Files.isRegularFile(target.resolve(dependency))) {
        throw new IllegalArgumentException("Для заимствования списка откройте его в Конфигураторе. Таблица " + entry.getKey());
      }
      includeFields(dependency, entry.getValue(), list.custom);
    }
    if (type == null || paths.isEmpty()) {
      return;
    }
    for (Element value : type.children) {
      if (!value.value().contains("Object.") && !value.value().contains("RecordSet.")) {
        continue;
      }
      Path owner = relativeObject(value.value());
      if (owner == null || !owner.getName(0).equals(form.getName(0))
          || !owner.getFileName().toString().equals(form.getName(1) + (edt ? ".mdo" : ".xml"))) {
        continue;
      }
      includeFields(owner, paths, false);
    }
  }

  private void includeFields(Path owner, Set<String> paths, boolean query) throws IOException, JAXBException {
    Path file = target.resolve(owner);
    if (edt) {
      EdtSupportRules.ensureEditable(file);
    } else {
      SupportRules.ensureEditable(file);
    }
    String original = Files.readString(source.resolve(owner));
    String current = Files.readString(file);
    var patch = new BorrowedFormFields(original, current, edt, mapping, paths, query);
    for (Element fieldType : patch.types) {
      includeDependencies(fieldType);
    }
    if (!current.equals(patch.result)) {
      Files.writeString(file, patch.result);
    }
  }

  private void includeDependencies(Element node) throws IOException, JAXBException {
    if (node.local.equals(edt ? "types" : "Type") || !edt && node.local.equals("TypeSet")) {
      includeReference(node.value());
    }
    for (Element child : node.children) {
      if (child.local.equals(edt ? "functionalOptions" : "FunctionalOptions")) {
        for (String option : optionNames(child)) {
          includeReference((edt ? "" : "cfg:") + option);
        }
      } else {
        includeDependencies(child);
      }
    }
  }

  private java.util.List<String> optionNames(Element node) {
    return (edt ? java.util.List.of(node) : node.children("Item")).stream()
      .map(option -> option.value().trim()).filter(value -> value.startsWith("FunctionalOption.")).toList();
  }

  private Path includeReference(String type) throws IOException, JAXBException {
    Path object = relativeObject(type);
    if (object == null) {
      return null;
    }
    String kind = kind(type);
    String name = type.substring(type.indexOf('.') + 1);
    if (!registered.add(kind + "." + name)) {
      return object;
    }
    Path original = source.resolve(object);
    Path created = edt ? EdtBorrow.borrowObject(original, configuration, EdtModel.bundled())
      : CfeBorrow.borrowObject(original, configuration, version);
    switch (kind) {
      // Заимствование могло зарегистрировать хранение опции и зависимости типа константы.
      case "FunctionalOption", "Constant" -> loadReferences(XmlTextRegions.parse(Files.readString(configuration)));
      case "DefinedType" -> controlType(original, created, kind);
      default -> { }
    }
    return object;
  }

  private String location(Path original) throws IOException {
    Element root = XmlTextRegions.parse(Files.readString(original));
    Element properties = edt ? root : root.child("FunctionalOption").child("Properties");
    return properties.value(edt ? "location" : "Location").trim();
  }

  private void includeLocation(Path original, Path created) throws IOException, JAXBException {
    String location = location(original);
    if (location.isEmpty()) {
      return;
    }
    String[] parts = location.split("\\.");
    String prefix = edt ? "" : "cfg:";
    if (parts.length == 2 && parts[0].equals("Constant")) {
      includeReference(prefix + location);
    } else if (parts.length == 4 && (parts[0].equals("Catalog") && parts[2].equals("Attribute")
        || parts[0].equals("InformationRegister") && parts[2].equals("Resource"))) {
      Path owner = includeReference(prefix + parts[0] + "." + parts[1]);
      if (owner == null || !Files.isRegularFile(target.resolve(owner))) {
        throw new IllegalArgumentException("Для заимствования источника функциональной опции используйте Конфигуратор.");
      }
      includeFields(owner, Set.of(parts[1] + "." + parts[3]), false);
    } else {
      throw new IllegalArgumentException("Не удалось определить хранение функциональной опции " + location + ".");
    }
    String adopted = Files.readString(created);
    String eol = XmlLines.newline(adopted);
    if (edt) {
      adopted = appendControl(adopted, "    <location>Checked</location>" + eol);
      int at = XmlTextRegions.parse(adopted).child("extension").end;
      adopted = adopted.substring(0, at) + eol + "  <location>" + location + "</location>" + adopted.substring(at);
    } else {
      adopted = appendProperty(adopted, "FunctionalOption", "<Location>" + location + "</Location>");
    }
    Files.writeString(created, adopted);
  }

  private void controlType(Path original, Path created, String kind) throws IOException, JAXBException {
    String xml = Files.readString(original);
    Element root = XmlTextRegions.parse(xml);
    Element type = edt ? root.child("type") : root.child(kind).child("Properties").child("Type");
    if (type == null) {
      return;
    }
    boolean constant = "Constant".equals(kind);
    // Набор ссылок в определяемом типе контролируется без разворачивания всех конфигурационных объектов.
    boolean references = !constant && type.children.stream().anyMatch(t -> t.value().contains("."));
    if (references && !edt) {
      return;
    }
    if (constant) {
      includeDependencies(type);
    }
    String adopted = Files.readString(created);
    String eol = XmlLines.newline(adopted);
    if (edt) {
      String body = references ? "    <typeExtension/>" + eol : BorrowedFormFields.typeExtension(xml, type, "    ", eol);
      adopted = appendControl(adopted, body);
    } else {
      String body = xml.substring(type.start, type.end).replace("\r\n", "\n").replace("\n", eol);
      adopted = constant ? appendProperty(adopted, kind, body) : adopted.replace("<Type/>", body);
    }
    Files.writeString(created, adopted);
  }

  private static String appendProperty(String xml, String kind, String body) throws IOException {
    Element properties = XmlTextRegions.parse(xml).child(kind).child("Properties");
    Element action = properties.child("ActionOnConfigurationExtensionChangeError");
    int at = xml.lastIndexOf('\n', (action == null ? properties.closeStart : action.start) - 1) + 1;
    return xml.substring(0, at) + "\t\t\t" + body + XmlLines.newline(xml) + xml.substring(at);
  }

  private static String appendControl(String xml, String body) throws IOException {
    Element extension = XmlTextRegions.parse(xml).child("extension");
    int at = extension.empty() ? extension.end - 2 : extension.closeStart - 2;
    String prefix = extension.empty() ? ">" + XmlLines.newline(xml) : "";
    return xml.substring(0, at) + prefix + body + "  </extension>" + xml.substring(extension.end);
  }

  private static String kind(String type) {
    return type.substring(0, type.indexOf('.')).replaceFirst("^cfg:", "")
      .replaceFirst("(Ref|Object|RecordSet|RecordManager|Manager|List|Selection)$", "");
  }

  private Path relativeObject(String type) {
    int dot = type.indexOf('.');
    if (dot <= 0 || !edt && !type.startsWith("cfg:")) {
      return null;
    }
    String directory = CfObjectPathResolver.subdirsByType().get(kind(type));
    if (directory == null) {
      return null;
    }
    String name = type.substring(dot + 1);
    CatalogNameConstraints.check(name);
    return edt ? target.getFileSystem().getPath(directory, name, name + ".mdo")
      : target.getFileSystem().getPath(directory, name + ".xml");
  }
}
