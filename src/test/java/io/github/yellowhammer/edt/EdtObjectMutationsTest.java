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
package io.github.yellowhammer.edt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.yellowhammer.designerxml.cf.ChildObjectEntry;
import io.github.yellowhammer.designerxml.cf.MdObjectAddType;

/** Операции над объектом метаданных 1С:EDT целиком. */
class EdtObjectMutationsTest {

  private static EdtModel model;
  private static Path fixture;

  @TempDir
  Path workDir;

  @BeforeAll
  static void locate() throws Exception {
    model = EdtModel.bundled();
    fixture = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src");
    assertThat(fixture).exists();
  }

  /**
   * Небольшой срез конфигурации: копия всей библиотеки на каждый тест занимала
   * бы сотни мегабайт.
   */
  private Path source() throws IOException {
    Path root = workDir.resolve("src");
    Files.createDirectories(root.resolve("Catalogs"));
    copy(fixture.resolve("Configuration"), root.resolve("Configuration"));
    copy(fixture.resolve("Catalogs/Валюты"), root.resolve("Catalogs/Валюты"));
    return root;
  }

  private static void copy(Path from, Path to) throws IOException {
    try (Stream<Path> files = Files.walk(from)) {
      for (Path file : files.toList()) {
        Path target = to.resolve(from.relativize(file).toString());
        if (Files.isDirectory(file)) {
          Files.createDirectories(target);
        } else {
          Files.createDirectories(target.getParent());
          Files.copy(file, target);
        }
      }
    }
  }

  @Test
  void protectsJournalReferences() throws Exception {
    Path root = source();
    String document = "_ДемоПеремещениеТоваров";
    String attribute = "Организация";
    copy(fixture.resolve("DocumentJournals"), root.resolve("DocumentJournals"));
    copy(fixture.resolve("Documents/" + document), root.resolve("Documents/" + document));
    Path file = root.resolve("Documents/" + document + "/" + document + ".mdo");
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    Path journal = root.resolve("DocumentJournals/_ДемоСкладскиеДокументы/_ДемоСкладскиеДокументы.mdo");
    String original = Files.readString(journal);
    String reference = "Document." + document + ".Attribute." + attribute;
    assertThat(original).contains(reference);
    String contents = Files.readString(configuration);
    assertThatThrownBy(() -> EdtObjectMutations.delete(configuration, file, "Document", document))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> EdtChildMutations.delete(file, null, null, "attributes", attribute))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readString(configuration)).isEqualTo(contents);
    assertThat(Files.readString(journal)).isEqualTo(original);
    assertThatThrownBy(() -> EdtChildMutations.rename(file, null, null, "attributes", attribute, attribute + "Новая"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(Files.readString(journal)).isEqualTo(original);
    EdtSupportRules.removeSupport(configuration, EdtSupportRules.read(configuration).generationId);
    EdtChildMutations.rename(file, null, null, "attributes", attribute, attribute + "Новая");
    assertThat(Files.readString(journal)).isEqualTo(original.replace(reference, reference + "Новая"));
    EdtObjectMutations.rename(configuration, file, "Document", document, document + "Новый");
    assertThat(Files.readString(journal)).isEqualTo(original.replace(reference, reference + "Новая")
        .replace("Document." + document, "Document." + document + "Новый"));
  }

  private static List<String> catalogs(Path root) throws IOException {
    return EdtConfigurationLists.names(root.resolve("Configuration/Configuration.mdo"), model, "Catalog");
  }

  @Test
  void переименовываетОбъектВместеСКаталогом() throws Exception {
    Path root = source();
    Path file = root.resolve("Catalogs/Валюты/Валюты.mdo");
    var dto = EdtObjectProperties.readDto(file, model);
    String literal = "Catalog." + dto.internalName;
    dto.comment = literal;
    dto.synonym = literal;
    EdtObjectWriter.writeDto(file, dto, model);

    EdtObjectMutations.rename(
        root.resolve("Configuration/Configuration.mdo"),
        file,
        "Catalog",
        "Валюты",
        "ДенежныеЕдиницы");

    assertThat(root.resolve("Catalogs/ДенежныеЕдиницы/ДенежныеЕдиницы.mdo")).exists();
    assertThat(root.resolve("Catalogs/Валюты")).doesNotExist();
    var renamed = EdtObjectProperties.readDto(root.resolve("Catalogs/ДенежныеЕдиницы/ДенежныеЕдиницы.mdo"), model);
    assertThat(renamed.internalName).isEqualTo("ДенежныеЕдиницы");
    assertThat(renamed.comment).isEqualTo(literal);
    assertThat(renamed.synonym).isEqualTo(literal);
    assertThat(catalogs(root)).contains("ДенежныеЕдиницы").doesNotContain("Валюты");
    // Содержимое объекта переезжает целиком
    assertThat(Files.readString(root.resolve("Catalogs/ДенежныеЕдиницы/Forms/ФормаСписка/Form.form")))
        .contains("Catalog." + renamed.internalName + "<", "Справочник." + renamed.internalName + " КАК " + dto.internalName);
  }

  @Test
  void копияПолучаетСвоиИдентификаторы() throws Exception {
    Path root = source();

    EdtObjectMutations.duplicate(
        root.resolve("Configuration/Configuration.mdo"),
        root.resolve("Catalogs/Валюты/Валюты.mdo"),
        "Catalog",
        "Валюты",
        "ВалютыКопия");

    Path copy = root.resolve("Catalogs/ВалютыКопия/ВалютыКопия.mdo");
    Path origin = root.resolve("Catalogs/Валюты/Валюты.mdo");
    assertThat(copy).exists();
    assertThat(origin).exists();
    assertThat(catalogs(root)).contains("Валюты", "ВалютыКопия");

    EdtObjectReader.EdtNode original = EdtObjectReader.read(origin);
    EdtObjectReader.EdtNode duplicate = EdtObjectReader.read(copy);
    assertThat(duplicate.name()).isEqualTo("ВалютыКопия");
    assertThat(duplicate.uuid()).isNotEqualTo(original.uuid());
    assertThat(duplicate.list("attributes")).extracting(EdtObjectReader.EdtNode::uuid)
        .doesNotContainAnyElementsOf(original.list("attributes").stream()
            .map(EdtObjectReader.EdtNode::uuid).toList());
    // Порождаемые типы у копии тоже свои
    String copyXml = Files.readString(copy, StandardCharsets.UTF_8);
    assertThat(typeIds(copyXml))
        .doesNotContainAnyElementsOf(typeIds(Files.readString(origin, StandardCharsets.UTF_8)));
    assertThat(copyXml).contains("Catalog.ВалютыКопия.Form.ФормаСписка");
    assertThat(copyXml).doesNotContain("Catalog.Валюты.");
    assertThat(copyXml).doesNotContain("CatalogRef.Валюты<");
    assertThat(Files.readString(copy.getParent().resolve("Forms/ФормаЭлемента/Form.form")))
        .contains("CatalogObject." + duplicate.name() + "<");
    assertThat(Files.readString(origin.getParent().resolve("Forms/ФормаЭлемента/Form.form")))
        .contains("CatalogObject." + original.name() + "<");
  }

  @Test
  void переименованиеСохраняетИдентификаторыТиповАПовторноеСозданиеБерётНовые() throws Exception {
    Path root = source();
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    String initialName = EdtObjectScaffold.addWithNextAvailableName(configuration, model, MdObjectAddType.CATALOG);
    Path initialMdo = root.resolve("Catalogs").resolve(initialName).resolve(initialName + ".mdo");
    String before = Files.readString(initialMdo, StandardCharsets.UTF_8);
    Set<String> typeIds = attributeValues(before, "typeId");
    Set<String> valueIds = attributeValues(before, "valueTypeId");
    String objectUuid = rootUuid(before);
    String golden = EdtObjectScaffold.golden("Catalogs/Справочник1/Справочник1.mdo");

    EdtObjectMutations.rename(configuration, initialMdo, "Catalog", initialName, "Склады");

    Path renamedMdo = root.resolve("Catalogs/Склады/Склады.mdo");
    String renamed = Files.readString(renamedMdo, StandardCharsets.UTF_8);
    assertThat(attributeValues(renamed, "typeId")).isEqualTo(typeIds);
    assertThat(attributeValues(renamed, "valueTypeId")).isEqualTo(valueIds);
    assertThat(rootUuid(renamed)).isEqualTo(objectUuid);
    assertThat(renamed).contains("<name>Склады</name>");
    assertThat(renamed).contains("<inputByString>Catalog.Склады.StandardAttribute.Description</inputByString>");
    assertThat(renamed).contains("<value>" + initialName + "</value>");
    assertThat(renamed).doesNotContain(rootUuid(golden));
    assertThat(typeIds).doesNotContainAnyElementsOf(attributeValues(golden, "typeId"));

    String repeatedName = EdtObjectScaffold.addWithNextAvailableName(configuration, model, MdObjectAddType.CATALOG);
    String repeated = Files.readString(
        root.resolve("Catalogs").resolve(repeatedName).resolve(repeatedName + ".mdo"), StandardCharsets.UTF_8);
    assertThat(repeatedName).isEqualTo(initialName);
    assertThat(attributeValues(repeated, "typeId")).doesNotContainAnyElementsOf(typeIds);
    assertThat(attributeValues(repeated, "valueTypeId")).doesNotContainAnyElementsOf(valueIds);
    assertThat(rootUuid(repeated)).isNotEqualTo(objectUuid);
    assertThat(repeated).doesNotContain(rootUuid(golden));
  }

  private static List<String> typeIds(String xml) {
    return Pattern.compile("typeId=\"([0-9a-f-]{36})\"").matcher(xml).results()
        .map(match -> match.group(1)).toList();
  }

  private static Set<String> attributeValues(String xml, String attribute) {
    Set<String> values = new LinkedHashSet<>();
    Matcher matcher = Pattern.compile(attribute + "=\"([0-9a-fA-F-]{36})\"").matcher(xml);
    while (matcher.find()) {
      values.add(matcher.group(1));
    }
    return values;
  }

  private static String rootUuid(String xml) {
    Matcher matcher = Pattern.compile("uuid=\"([0-9a-fA-F-]{36})\"").matcher(xml);
    assertThat(matcher.find()).isTrue();
    return matcher.group(1);
  }

  @Test
  void удаляетОбъектВместеСКаталогом() throws Exception {
    Path root = source();

    EdtObjectMutations.delete(
        root.resolve("Configuration/Configuration.mdo"),
        root.resolve("Catalogs/Валюты/Валюты.mdo"),
        "Catalog",
        "Валюты");

    assertThat(root.resolve("Catalogs/Валюты")).doesNotExist();
    assertThat(catalogs(root)).doesNotContain("Валюты");
  }

  @Test
  void составКонфигурацииМеняетсяТочечно() throws Exception {
    Path root = source();
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    String before = Files.readString(configuration, StandardCharsets.UTF_8);

    EdtObjectMutations.rename(
        configuration, root.resolve("Catalogs/Валюты/Валюты.mdo"), "Catalog", "Валюты", "ДенежныеЕдиницы");

    String after = Files.readString(configuration, StandardCharsets.UTF_8);
    assertThat(after.lines().count()).isEqualTo(before.lines().count());
    assertThat(changedLines(before, after)).containsExactlyInAnyOrder(
        "<catalogs>Catalog.Валюты</catalogs>", "<catalogs>Catalog.ДенежныеЕдиницы</catalogs>");
  }

  private static List<String> changedLines(String before, String after) {
    List<String> beforeLines = List.of(before.split("\\r?\\n", -1));
    List<String> afterLines = List.of(after.split("\\r?\\n", -1));
    List<String> changed = new ArrayList<>();
    afterLines.stream().filter(line -> !beforeLines.contains(line)).map(String::trim).forEach(changed::add);
    beforeLines.stream().filter(line -> !afterLines.contains(line)).map(String::trim).forEach(changed::add);
    return changed;
  }

  @Test
  void занятоеИмяОтклоняется() throws Exception {
    Path root = source();
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    Path object = root.resolve("Catalogs/Валюты/Валюты.mdo");
    EdtObjectMutations.duplicate(configuration, object, "Catalog", "Валюты", "ВалютыКопия");

    assertThatThrownBy(
        () -> EdtObjectMutations.duplicate(configuration, object, "Catalog", "Валюты", "ВалютыКопия"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("ВалютыКопия");
  }

  /**
   * Неверные сведения об объекте: имя другого объекта состава, имя, которого в
   * составе нет, чужой вид и имя каталога вида вместо вида.
   */
  private static List<Target> mismatches(Path root, Path object, String type, String name) throws IOException {
    String other = catalogs(root).stream().filter(candidate -> !candidate.equals(name)).findFirst().orElseThrow();
    String absent = name.substring(0, name.length() - 1);
    assertThat(catalogs(root)).doesNotContain(absent);
    String otherType = EdtConfigurationReader.listChildObjects(root.resolve("Configuration/Configuration.mdo"), model)
        .stream().map(ChildObjectEntry::objectType).filter(candidate -> !candidate.equals(type))
        .findFirst().orElseThrow();
    return List.of(
        new Target(type, other),
        new Target(type, absent),
        new Target(otherType, name),
        new Target(object.getParent().getParent().getFileName().toString(), name));
  }

  private record Target(String type, String name) {
  }

  /** Содержимое всех файлов среза побайтно. */
  private static Map<String, String> snapshot(Path root) throws IOException {
    Map<String, String> files = new TreeMap<>();
    try (Stream<Path> walk = Files.walk(root)) {
      for (Path file : walk.filter(Files::isRegularFile).toList()) {
        files.put(root.relativize(file).toString(), HexFormat.of().formatHex(Files.readAllBytes(file)));
      }
    }
    return files;
  }

  /**
   * Опечатка в имени или виде отклоняется до первой записи: ответ «ошибка»
   * означает, что проект не тронут, а каталог объекта с модулями и формами
   * иначе пропал бы безвозвратно.
   */
  @Test
  void удалениеНеЗатрагиваетОдноимённыйОбъектДругогоПроекта() throws Exception {
    Path root = source();
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    Path object;
    try (var files = Files.walk(root.resolve(MdObjectAddType.CATALOG.cfSubdir()))) {
      object = files.filter(path -> path.getFileName().toString().endsWith(".mdo")).findFirst().orElseThrow();
    }
    var node = EdtObjectReader.read(object);
    Path other = workDir.resolve("other/src").resolve(root.relativize(object));
    Files.createDirectories(other.getParent());
    Files.copy(object, other);
    var before = snapshot(workDir);
    assertThatThrownBy(() -> EdtObjectMutations.delete(configuration, other, node.kind(), node.name()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(snapshot(workDir)).isEqualTo(before);
  }

  @Test
  void удалениеНеСовпадающегоОбъектаНичегоНеМеняет() throws Exception {
    Path root = source();
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    Path object = root.resolve("Catalogs/Валюты/Валюты.mdo");
    Map<String, String> before = snapshot(root);

    for (Target wrong : mismatches(root, object, "Catalog", "Валюты")) {
      assertThatThrownBy(() -> EdtObjectMutations.delete(configuration, object, wrong.type(), wrong.name()))
          .as(wrong.toString())
          .isInstanceOf(IllegalArgumentException.class);
      assertThat(snapshot(root)).as(wrong.toString()).isEqualTo(before);
    }
  }

  @Test
  void переименованиеНеСовпадающегоОбъектаНичегоНеМеняет() throws Exception {
    Path root = source();
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    Path object = root.resolve("Catalogs/Валюты/Валюты.mdo");
    Map<String, String> before = snapshot(root);

    for (Target wrong : mismatches(root, object, "Catalog", "Валюты")) {
      assertThatThrownBy(
          () -> EdtObjectMutations.rename(configuration, object, wrong.type(), wrong.name(), "ДенежныеЕдиницы"))
          .as(wrong.toString())
          .isInstanceOf(IllegalArgumentException.class);
      assertThat(snapshot(root)).as(wrong.toString()).isEqualTo(before);
    }
    // Новое имя - путь: объект ушёл бы из каталога своего вида
    assertThatThrownBy(
        () -> EdtObjectMutations.rename(configuration, object, "Catalog", "Валюты", "../ДенежныеЕдиницы"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(snapshot(root)).isEqualTo(before);
  }

  @Test
  void копированиеНеСовпадающегоОбъектаНичегоНеМеняет() throws Exception {
    Path root = source();
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    Path object = root.resolve("Catalogs/Валюты/Валюты.mdo");
    Map<String, String> before = snapshot(root);

    for (Target wrong : mismatches(root, object, "Catalog", "Валюты")) {
      assertThatThrownBy(
          () -> EdtObjectMutations.duplicate(configuration, object, wrong.type(), wrong.name(), "ВалютыКопия"))
          .as(wrong.toString())
          .isInstanceOf(IllegalArgumentException.class);
      assertThat(snapshot(root)).as(wrong.toString()).isEqualTo(before);
    }
  }

  /**
   * Ссылки на роли лежат и в составе, и среди ролей по умолчанию, которые идут
   * в файле раньше: правится состав.
   */
  @Test
  void рольПравитсяВСоставеАНеСредиРолейПоУмолчанию() throws Exception {
    Path root = source();
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    String role = EdtConfigurationLists.names(configuration, model, "Role").get(0);
    copy(fixture.resolve("Roles").resolve(role), root.resolve("Roles").resolve(role));
    String defaults = defaultRoles(configuration);

    EdtObjectMutations.duplicate(configuration, root.resolve("Roles").resolve(role).resolve(role + ".mdo"),
        "Role", role, role + "Копия");
    EdtObjectMutations.rename(configuration, root.resolve("Roles").resolve(role + "Копия").resolve(role + "Копия.mdo"),
        "Role", role + "Копия", role + "Новая");
    assertThat(EdtConfigurationLists.names(configuration, model, "Role")).contains(role, role + "Новая")
        .doesNotContain(role + "Копия");
    EdtObjectMutations.delete(configuration, root.resolve("Roles").resolve(role).resolve(role + ".mdo"), "Role", role);

    assertThat(EdtConfigurationLists.names(configuration, model, "Role")).contains(role + "Новая")
        .doesNotContain(role);
    assertThat(root.resolve("Roles").resolve(role)).doesNotExist();
    assertThat(defaultRoles(configuration)).isEqualTo(defaults);
  }

  private static String defaultRoles(Path configuration) throws IOException {
    return Files.readString(configuration, StandardCharsets.UTF_8).lines()
        .filter(line -> line.contains("<defaultRoles>")).reduce("", (all, line) -> all + line + "\n");
  }

  @Test
  void составОстальныхВидовНеТрогается() throws Exception {
    Path root = source();
    Path configuration = root.resolve("Configuration/Configuration.mdo");
    List<ChildObjectEntry> before = EdtConfigurationReader.listChildObjects(configuration, model);

    EdtObjectMutations.delete(
        configuration, root.resolve("Catalogs/Валюты/Валюты.mdo"), "Catalog", "Валюты");

    List<ChildObjectEntry> after = EdtConfigurationReader.listChildObjects(configuration, model);
    assertThat(after).hasSize(before.size() - 1);
    assertThat(after).noneMatch(entry -> entry.objectType().equals("Catalog") && entry.name().equals("Валюты"));
  }
}
