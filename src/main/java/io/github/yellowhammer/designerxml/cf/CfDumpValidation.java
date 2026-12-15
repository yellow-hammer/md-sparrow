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
import io.github.yellowhammer.designerxml.SchemaVersion;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Проверка целостности выгрузки: состав, ссылки, версии формата.
 *
 * <p>Проверяется то, что можно установить по самой выгрузке, без запуска платформы: объявленный
 * состав против файлов на диске, ссылки на объекты, единая версия формата и соответствие
 * {@code ConfigDumpInfo.xml} составу. Порядок объектов внутри типа не проверяется: конфигуратор
 * сортирует имена своим сравнением, которое не совпадает с обычным алфавитным.
 */
public final class CfDumpValidation {

  /** Каталог не похож на выгрузку: нет {@code Configuration.xml}. */
  public static final String KIND_CONFIGURATION_MISSING = "configuration-missing";
  /** Версия формата выгрузки не поддерживается md-sparrow. */
  public static final String KIND_VERSION_UNSUPPORTED = "version-unsupported";
  /** Объект объявлен в составе, файла нет. */
  public static final String KIND_MISSING_FILE = "missing-file";
  /** Файл объекта есть, в составе не объявлен. */
  public static final String KIND_ORPHAN_FILE = "orphan-file";
  /** Объект объявлен в составе дважды. */
  public static final String KIND_DUPLICATE_ENTRY = "duplicate-entry";
  /** Несколько объектов одной выгрузки с одним идентификатором. */
  public static final String KIND_DUPLICATE_UUID = "duplicate-uuid";
  /** В описании объекта нет корректного идентификатора. */
  public static final String KIND_INVALID_UUID = "invalid-uuid";
  /** Описание не соответствует объявлению объекта. */
  public static final String KIND_OBJECT_MISMATCH = "object-mismatch";
  /** Тип объекта неизвестен формату выгрузки. */
  public static final String KIND_UNKNOWN_TYPE = "unknown-type";
  /** Типы в составе идут не в том порядке, что задан схемой. */
  public static final String KIND_CHILD_OBJECTS_ORDER = "child-objects-order";
  /** Версия формата у объекта отличается от версии конфигурации. */
  public static final String KIND_VERSION_MISMATCH = "version-mismatch";
  /** Ссылка ведёт на объект, которого нет. */
  public static final String KIND_DANGLING_REFERENCE = "dangling-reference";
  /** При проверке связей не удалось прочитать XML объекта. */
  public static final String KIND_INVALID_XML = "invalid-xml";
  /** У журнала не заданы регистрируемые документы. */
  public static final String KIND_EMPTY_JOURNAL = "empty-journal";
  /** У регистра сведений нет ни измерений, ни ресурсов, ни реквизитов. */
  public static final String KIND_EMPTY_REGISTER = "empty-register";
  /** У регистра накопления нет ресурсов. */
  public static final String KIND_MISSING_RESOURCE = "missing-resource";
  /** Регистр требует регистратора, но ни один документ движений по нему не делает. */
  public static final String KIND_MISSING_RECORDER = "missing-recorder";
  /** Версия формата в {@code ConfigDumpInfo.xml} отличается от версии конфигурации. */
  public static final String KIND_DUMP_INFO_VERSION = "dump-info-version";
  /** В {@code ConfigDumpInfo.xml} записан объект, которого в выгрузке нет. */
  public static final String KIND_DUMP_INFO_EXTRA = "dump-info-extra";
  /** У файла объекта не читается версия формата: файл не похож на выгрузку объекта. */
  public static final String KIND_VERSION_UNREADABLE = "version-unreadable";

  /** Версия формата в {@code ConfigDumpInfo.xml}: корень там не {@code MetaDataObject}. */
  private static final Pattern DUMP_INFO_VERSION =
    Pattern.compile("<ConfigDumpInfo\\b[^>]*\\sversion=\"([^\"]+)\"");
  private static final Pattern OBJECT_REFERENCE = Pattern.compile(">([A-Za-z][A-Za-z0-9]*)\\.([^<>\\s\"]+)<");
  private static final Pattern DUMP_INFO_NAME = Pattern.compile("<Metadata name=\"([^\"]+)\"");

  private CfDumpValidation() {
  }

  /**
   * Проверяет выгрузку конфигурации или расширения.
   *
   * @param cfRoot каталог выгрузки, где лежит {@code Configuration.xml}
   * @return находки в порядке проверок; пустой список - выгрузка цела
   */
  public static List<CfDumpFinding> validate(Path cfRoot) throws IOException {
    List<CfDumpFinding> findings = new ArrayList<>();
    Path configurationXml = cfRoot.resolve(CfLayout.CONFIGURATION_XML);
    if (!Files.isRegularFile(configurationXml)) {
      findings.add(CfDumpFinding.of(
        CfLayout.CONFIGURATION_XML,
        KIND_CONFIGURATION_MISSING,
        "нет " + CfLayout.CONFIGURATION_XML + ": каталог не похож на выгрузку"));
      return findings;
    }

    String configurationText = Files.readString(configurationXml, StandardCharsets.UTF_8);
    String versionAttribute = metaDataObjectVersion(configurationXml).orElse("");
    Optional<SchemaVersion> version = SchemaVersion.byVersionAttribute(versionAttribute);
    if (version.isEmpty()) {
      findings.add(CfDumpFinding.of(
        CfLayout.CONFIGURATION_XML,
        KIND_VERSION_UNSUPPORTED,
        "версия формата выгрузки " + (versionAttribute.isEmpty() ? "не указана" : versionAttribute)
          + " не поддерживается"));
      return findings;
    }

    List<ChildObjectEntry> declared = readDeclared(XmlTextRegions.parse(configurationText).child("Configuration"));
    checkTypes(declared, version.get(), findings);
    Set<String> declaredKeys = checkDuplicates(declared, findings);
    Map<UUID, String> paths = new HashMap<>();
    checkDeclaredFiles(cfRoot, declared, versionAttribute, paths, findings);
    checkOrphanFiles(cfRoot, declared, findings);
    checkReferences(cfRoot, configurationText, declaredKeys, paths, findings);
    checkDumpInfo(cfRoot, declaredKeys, versionAttribute, findings);
    boolean extension = ScaffoldPropertyEdit.leaf(configurationText, "ConfigurationExtensionPurpose").isPresent();
    CfDocumentValidation.check(cfRoot, declared, extension, findings);
    return findings;
  }

  /** JAXB возвращает объекты в порядке схемы и пропускает неизвестные элементы. */
  private static List<ChildObjectEntry> readDeclared(XmlTextRegions.Element owner) {
    var children = owner == null ? null : owner.child("ChildObjects");
    if (children == null) {
      return List.of();
    }
    List<ChildObjectEntry> declared = new ArrayList<>();
    for (var child : children.children) {
      String name = child.value().trim();
      if (!name.isEmpty()) {
        declared.add(new ChildObjectEntry(child.local, name));
      }
    }
    return declared;
  }

  /** Неизвестные формату типы и нарушенный порядок типов в составе. */
  private static void checkTypes(List<ChildObjectEntry> declared, SchemaVersion version, List<CfDumpFinding> findings) {
    List<String> order = ConfigurationChildObjectsOrder.tagOrder(version);
    String previousType = null;
    int previousIndex = -1;
    Set<String> reportedUnknown = new HashSet<>();
    for (ChildObjectEntry entry : declared) {
      int index = order.indexOf(entry.objectType());
      if (index < 0) {
        if (reportedUnknown.add(entry.objectType())) {
          findings.add(CfDumpFinding.ofObject(
            CfLayout.CONFIGURATION_XML, entry.objectType(), entry.name(), KIND_UNKNOWN_TYPE,
            "тип объекта " + entry.objectType() + " неизвестен формату "
              + version.metadataObjectVersionAttribute()));
        }
        continue;
      }
      if (entry.objectType().equals(previousType)) {
        continue;
      }
      if (index < previousIndex) {
        findings.add(CfDumpFinding.ofObject(
          CfLayout.CONFIGURATION_XML, entry.objectType(), entry.name(), KIND_CHILD_OBJECTS_ORDER,
          "тип " + entry.objectType() + " стоит после " + previousType
            + ", а в выгрузке формата должен идти раньше"));
      }
      previousType = entry.objectType();
      previousIndex = index;
    }
  }

  /**
   * Повторы в составе.
   *
   * @return ключи объявленных объектов вида {@code Catalog.Валюты}
   */
  private static Set<String> checkDuplicates(List<ChildObjectEntry> declared, List<CfDumpFinding> findings) {
    Set<String> keys = new LinkedHashSet<>();
    for (ChildObjectEntry entry : declared) {
      String key = entry.objectType() + "." + entry.name();
      if (!keys.add(key)) {
        findings.add(CfDumpFinding.ofObject(
          CfLayout.CONFIGURATION_XML, entry.objectType(), entry.name(), KIND_DUPLICATE_ENTRY,
          "объект объявлен в составе дважды: " + key));
      }
    }
    return keys;
  }

  /** Сверяем объявление, идентификатор и версию за одно чтение заголовка. */
  private static void checkDeclaredFiles(
    Path cfRoot, List<ChildObjectEntry> declared, String expectedVersion,
    Map<UUID, String> paths, List<CfDumpFinding> findings) {
    for (ChildObjectEntry entry : declared) {
      Cancellation.checkpoint();
      String type = entry.objectType();
      String name = entry.name();
      String subdir = CfObjectPathResolver.subdirsByType().get(type);
      String path = subdir == null ? "" : subdir + "/" + name + ".xml";
      Path file = cfRoot.resolve(path);
      if (!Files.isRegularFile(file)) {
        findings.add(CfDumpFinding.ofObject(path, type, name, KIND_MISSING_FILE,
          "объект объявлен в составе, файла нет: " + type + "." + name));
        continue;
      }
      MetaDataObjectHeadReader.Header head;
      try {
        head = MetaDataObjectHeadReader.readObject(file);
      } catch (IOException e) {
        findings.add(CfDumpFinding.ofObject(path, type, name, KIND_VERSION_UNREADABLE,
          "у файла объекта не читается версия формата"));
        continue;
      }
      if (!expectedVersion.equals(head.version())) {
        findings.add(CfDumpFinding.ofObject(path, type, name, KIND_VERSION_MISMATCH,
          "версия формата " + head.version() + " не совпадает с версией конфигурации " + expectedVersion));
      }
      if (!type.equals(head.type()) || !name.equals(head.name())) {
        String actual = head.type() == null ? "нет описания объекта" : head.type() + "." + head.name();
        findings.add(CfDumpFinding.ofObject(path, type, name, KIND_OBJECT_MISMATCH,
          "в составе " + type + "." + name + ", в файле " + actual));
      }
      if (head.type() != null) {
        checkUuid(path, entry, head.uuid(), paths, findings);
      }
    }
  }

  private static void checkUuid(
    String path, ChildObjectEntry entry, String value, Map<UUID, String> paths, List<CfDumpFinding> findings) {
    UUID uuid;
    try {
      uuid = UUID.fromString(value == null ? "" : value);
    } catch (IllegalArgumentException e) {
      uuid = null;
    }
    if (uuid == null || !uuid.toString().equalsIgnoreCase(value) || uuid.equals(new UUID(0, 0))) {
      findings.add(CfDumpFinding.ofObject(path, entry.objectType(), entry.name(), KIND_INVALID_UUID,
        "отсутствует или неверно указан UUID объекта"));
      return;
    }
    String first = paths.putIfAbsent(uuid, path);
    if (first != null && !first.equals(path)) {
      findings.add(CfDumpFinding.ofObject(path, entry.objectType(), entry.name(), KIND_DUPLICATE_UUID,
        "одинаковый UUID " + uuid + " в файлах " + first + " и " + path));
    }
  }

  /** Файлы объектов, не объявленные в составе. */
  private static void checkOrphanFiles(Path cfRoot, List<ChildObjectEntry> declared, List<CfDumpFinding> findings)
    throws IOException {
    Map<String, Set<String>> namesByType = new HashMap<>();
    for (ChildObjectEntry entry : declared) {
      namesByType.computeIfAbsent(entry.objectType(), type -> new HashSet<>()).add(entry.name());
    }
    for (Map.Entry<String, String> type : new TreeMap<>(CfObjectPathResolver.subdirsByType()).entrySet()) {
      Path dir = cfRoot.resolve(type.getValue());
      if (!Files.isDirectory(dir)) {
        continue;
      }
      Set<String> declaredNames = namesByType.getOrDefault(type.getKey(), Set.of());
      for (String name : xmlNamesIn(dir)) {
        if (declaredNames.contains(name)) {
          continue;
        }
        findings.add(CfDumpFinding.ofObject(
          type.getValue() + "/" + name + ".xml", type.getKey(), name, KIND_ORPHAN_FILE,
          "файл объекта есть, в составе не объявлен: " + type.getKey() + "." + name));
      }
    }
  }

  /**
   * Ссылки на объекты из {@code Configuration.xml} и составов подсистем.
   *
   * <p>Ссылка вида {@code Role.ПолныеПрава} считается целой, если объект есть на диске: вложенные
   * подсистемы в состав конфигурации не входят, но ссылаться на них можно.
   */
  private static void checkReferences(
    Path cfRoot, String configurationText, Set<String> declaredKeys,
    Map<UUID, String> paths, List<CfDumpFinding> findings) throws IOException {
    Map<String, Boolean> resolved = new HashMap<>();
    checkReferencesIn(cfRoot, CfLayout.CONFIGURATION_XML, configurationText, declaredKeys, resolved, findings);
    Path subsystems = cfRoot.resolve("Subsystems");
    if (!Files.isDirectory(subsystems)) {
      return;
    }
    List<Path> files;
    try (Stream<Path> walk = Files.walk(subsystems)) {
      files = walk
        .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".xml"))
        .sorted()
        .toList();
    }
    for (Path file : files) {
      Cancellation.checkpoint();
      String text = Files.readString(file, StandardCharsets.UTF_8);
      String path = relative(cfRoot, file);
      checkReferencesIn(cfRoot, path, text, declaredKeys, resolved, findings);
      if ("Subsystems".equals(file.getParent().getFileName().toString())) {
        var subsystem = XmlTextRegions.parse(text).child("Subsystem");
        Path directory = CfLayout.objectDirectory(file);
        if (subsystem != null && !file.getParent().equals(subsystems)) {
          var entry = new ChildObjectEntry("Subsystem", directory.getFileName().toString());
          checkUuid(path, entry, subsystem.attributes.get("uuid"), paths, findings);
        }
        Path children = directory.resolve("Subsystems");
        for (ChildObjectEntry child : readDeclared(subsystem)) {
          if ("Subsystem".equals(child.objectType()) && !Files.isRegularFile(children.resolve(child.name() + ".xml"))) {
            findings.add(CfDumpFinding.ofObject(path, child.objectType(), child.name(), KIND_MISSING_FILE,
              "нет файла вложенной подсистемы " + child.name()));
          }
        }
      }
    }
  }

  private static void checkReferencesIn(
    Path cfRoot,
    String path,
    String text,
    Set<String> declaredKeys,
    Map<String, Boolean> resolved,
    List<CfDumpFinding> findings) throws IOException {
    Set<String> seen = new LinkedHashSet<>();
    Matcher matcher = OBJECT_REFERENCE.matcher(text);
    while (matcher.find()) {
      String type = matcher.group(1);
      if (!CfObjectPathResolver.subdirsByType().containsKey(type)) {
        continue;
      }
      String name = matcher.group(2).split("\\.", 2)[0];
      String key = type + "." + name;
      if (!seen.add(key) || declaredKeys.contains(key)) {
        continue;
      }
      Boolean exists = resolved.get(key);
      if (exists == null) {
        exists = CfObjectPathResolver.objectXml(cfRoot, type, name).isPresent();
        resolved.put(key, exists);
      }
      if (!exists) {
        findings.add(CfDumpFinding.ofObject(
          path, type, name, KIND_DANGLING_REFERENCE, "ссылка ведёт на объект, которого нет: " + key));
      }
    }
  }

  /** Версия и состав {@code ConfigDumpInfo.xml}. */
  private static void checkDumpInfo(
    Path cfRoot, Set<String> declaredKeys, String expectedVersion, List<CfDumpFinding> findings) throws IOException {
    Path dumpInfo = cfRoot.resolve(CfLayout.CONFIG_DUMP_INFO_XML);
    if (!Files.isRegularFile(dumpInfo)) {
      return;
    }
    String text = Files.readString(dumpInfo, StandardCharsets.UTF_8);
    dumpInfoVersion(text)
      .filter(version -> !version.equals(expectedVersion))
      .ifPresent(version -> findings.add(CfDumpFinding.of(
        CfLayout.CONFIG_DUMP_INFO_XML, KIND_DUMP_INFO_VERSION,
        "версия формата " + version + " не совпадает с версией конфигурации " + expectedVersion)));

    Set<String> seen = new LinkedHashSet<>();
    Matcher matcher = DUMP_INFO_NAME.matcher(text);
    while (matcher.find()) {
      String name = matcher.group(1);
      String[] parts = name.split("\\.");
      if (parts.length != 2 || !CfObjectPathResolver.subdirsByType().containsKey(parts[0])) {
        continue;
      }
      if (declaredKeys.contains(name) || !seen.add(name)) {
        continue;
      }
      if (CfObjectPathResolver.objectXml(cfRoot, parts[0], parts[1]).isEmpty()) {
        findings.add(CfDumpFinding.ofObject(
          CfLayout.CONFIG_DUMP_INFO_XML, parts[0], parts[1], KIND_DUMP_INFO_EXTRA,
          "в " + CfLayout.CONFIG_DUMP_INFO_XML + " записан объект, которого в выгрузке нет: " + name));
      }
    }
  }

  private static List<String> xmlNamesIn(Path dir) throws IOException {
    try (Stream<Path> entries = Files.list(dir)) {
      return entries
        .filter(Files::isRegularFile)
        .map(p -> p.getFileName().toString())
        .filter(fileName -> fileName.endsWith(".xml"))
        .map(fileName -> fileName.substring(0, fileName.length() - ".xml".length()))
        .sorted()
        .toList();
    }
  }

  /** Версия формата у корневого {@code MetaDataObject}; пусто, если файл на выгрузку не похож. */
  private static Optional<String> metaDataObjectVersion(Path file) {
    try {
      return Optional.of(MetaDataObjectHeadReader.readMetaDataObjectVersion(file));
    } catch (IOException e) {
      return Optional.empty();
    }
  }

  private static Optional<String> dumpInfoVersion(String xml) {
    Matcher matcher = DUMP_INFO_VERSION.matcher(xml);
    return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
  }

  private static String relative(Path cfRoot, Path file) {
    return cfRoot.relativize(file).toString().replace('\\', '/');
  }
}
