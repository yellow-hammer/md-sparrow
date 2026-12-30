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
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.yellowhammer.designerxml.SamplesSubmodulePaths;
import io.github.yellowhammer.designerxml.cf.ProjectMetadataTreeBuilder;
import io.github.yellowhammer.designerxml.cf.ProjectMetadataTreeDto;
import io.github.yellowhammer.designerxml.cf.ProjectSourceDirs;

/** Дерево метаданных рабочей области 1С:EDT. */
class EdtProjectMetadataTreeTest {

  private static Path workspace;
  private static ProjectMetadataTreeDto tree;

  @BeforeAll
  static void locate() throws Exception {
    workspace = Path.of(System.getProperty("fixtures.ssl31edt.root"));
    assertThat(workspace).exists();
    tree = ProjectMetadataTreeBuilder.build(workspace);
  }

  private static ProjectMetadataTreeDto.MetadataSourceDto source(String id) {
    return tree.sources().stream().filter(item -> item.id().equals(id)).findFirst().orElseThrow();
  }

  private static List<ProjectMetadataTreeDto.MetadataItemDto> items(
      ProjectMetadataTreeDto.MetadataSourceDto source,
      String groupId) {
    return source.groups().stream()
        .filter(group -> group.id().equals(groupId))
        .findFirst()
        .orElseThrow()
        .items();
  }

  @Test
  void rootSubsystemNeverUsesNestedNamesake(@TempDir Path root) throws Exception {
    var subsystems = source("main").groups().stream()
        .flatMap(group -> group.subgroups().stream()).flatMap(group -> group.items().stream())
        .filter(item -> item.objectType().equals("Subsystem")).toList();
    var item = subsystems.getLast();
    Path original = workspace.resolve(item.relativePath());
    Path directory = root.resolve("Subsystems");
    Path nested = directory.resolve(subsystems.getFirst().name()).resolve("Subsystems").resolve(item.name());
    Files.copy(original, Files.createDirectories(nested).resolve(original.getFileName()));
    assertThat(EdtLayout.objectMdo(root, item.objectType(), item.name())).isEmpty();
    Path direct = Files.createDirectories(directory.resolve(item.name())).resolve(original.getFileName());
    Files.copy(original, direct);
    assertThat(EdtLayout.objectMdo(root, item.objectType(), item.name())).contains(direct);
  }

  @Test
  void формаОпределяетсяПоФайлам() {
    // Каталогов выгрузки конфигуратора в рабочей области нет: формат виден сам
    assertThat(tree.projectRoot()).isEqualTo(workspace.toAbsolutePath().normalize().toString());
    assertThat(tree.mainSchemaVersion()).matches("[0-9]{4}[.][0-9]+");
  }

  @Test
  void источникПроектаБезВерсииСхемыНоСПоставкой() {
    ProjectMetadataTreeDto.MetadataSourceDto main = source("main");
    // Версию схем заменяет метамодель из сборки, а поставка читается из файла рядом с описанием
    assertThat(main.schemaSupported()).isTrue();
    assertThat(main.schemaVersion()).isEmpty();
    // Демо-конфигурация на полной поддержке: возможность изменения не включена
    assertThat(main.support()).isEqualTo("locked");
    assertThat(main.supportEditingEnabled()).isFalse();
    assertThat(main.supportGeneration()).hasSize(16);
    ProjectMetadataTreeDto.MetadataItemDto currency = main.groups().stream()
        .flatMap(group -> group.items().stream())
        .filter(item -> item.objectType().equals("Catalog") && item.name().equals("Валюты"))
        .findFirst().orElseThrow();
    assertThat(currency.support()).isEqualTo("locked");
    // Язык описан узлом конфигурации без своего файла, но правило поддержки у него своё
    ProjectMetadataTreeDto.MetadataItemDto language = main.groups().stream()
        .flatMap(group -> java.util.stream.Stream.concat(
            group.items().stream(), group.subgroups().stream().flatMap(sub -> sub.items().stream())))
        .filter(item -> item.objectType().equals("Language"))
        .findFirst().orElseThrow();
    assertThat(language.support()).isEqualTo("locked");
    // У расширения файла поставки нет
    ProjectMetadataTreeDto.MetadataSourceDto extension = source("ssl31._ДемоРасширение");
    assertThat(extension.support()).isNull();
    assertThat(extension.supportGeneration()).isNull();
  }

  @Test
  void конфигурацияИдётПередРасширениями() {
    assertThat(tree.sources()).extracting(ProjectMetadataTreeDto.MetadataSourceDto::kind)
        .startsWith("main")
        .contains("extension");
    assertThat(source("main").label()).isEqualTo("БиблиотекаСтандартныхПодсистемДемо");
    assertThat(source("main").version()).isEqualTo("3.1.11.392");
    assertThat(source("ssl31._ДемоРасширение").version()).isEqualTo("1.0.1.14");
    assertThat(source("ssl31._ДемоРасширение").kind()).isEqualTo("extension");
  }

  @Test
  void объектыСсылаютсяНаСвоиФайлы() {
    List<ProjectMetadataTreeDto.MetadataItemDto> catalogs = items(source("main"), "catalogs");

    ProjectMetadataTreeDto.MetadataItemDto currencies = catalogs.stream()
        .filter(item -> item.name().equals("Валюты"))
        .findFirst()
        .orElseThrow();
    assertThat(currencies.relativePath()).isEqualTo("ssl31/src/Catalogs/Валюты/Валюты.mdo");
    assertThat(workspace.resolve(currencies.relativePath())).exists();
    assertThat(catalogs).allSatisfy(item ->
        assertThat(Files.exists(workspace.resolve(item.relativePath()))).as(item.name()).isTrue());
  }

  @Test
  void общийМодульОткрываетсяМодулем() {
    ProjectMetadataTreeDto.MetadataItemDto module = source("main").groups().stream()
        .flatMap(group -> group.subgroups().stream())
        .flatMap(subgroup -> subgroup.items().stream())
        .filter(item -> item.objectType().equals("CommonModule") && item.name().equals("ОбщегоНазначения"))
        .findFirst()
        .orElseThrow();

    assertThat(module.open().action()).isEqualTo("module");
    assertThat(module.open().relativePath())
        .isEqualTo("ssl31/src/CommonModules/ОбщегоНазначения/Module.bsl");
    assertThat(workspace.resolve(module.open().relativePath())).exists();
  }

  @Test
  void заимствованныеОбъектыРасширенияПомечены() {
    List<ProjectMetadataTreeDto.MetadataItemDto> catalogs =
        items(source("ssl31._ДемоРасширение"), "catalogs");

    assertThat(catalogs).isNotEmpty();
    assertThat(catalogs).extracting(ProjectMetadataTreeDto.MetadataItemDto::objectBelonging)
        .contains("Adopted");
  }
  @Test
  void explicitConfigurationWithoutExtensionsStaysEdt() throws Exception {
    Path root = Path.of("src/test/resources/edt-extension");
    ProjectSourceDirs dirs = ProjectSourceDirs.fromNullable("Основа", null, null, null, List.of(), null, null);

    ProjectMetadataTreeDto dto = ProjectMetadataTreeBuilder.build(root, dirs);

    assertThat(dto.sources()).extracting(ProjectMetadataTreeDto.MetadataSourceDto::kind).containsExactly("main");
  }

  @Test
  void explicitProjectsReplaceDiscovery() throws Exception {
    Path root = Path.of("src/test/resources/edt-extension");
    ProjectSourceDirs dirs = ProjectSourceDirs.fromNullable("Основа", null, null, null, List.of("Основа.Надстройка"), null, null);

    ProjectMetadataTreeDto dto = ProjectMetadataTreeBuilder.build(root, dirs);

    assertThat(dto.sources()).extracting(ProjectMetadataTreeDto.MetadataSourceDto::kind).containsExactly("main", "extension");
    assertThat(dto.sources().get(1).metadataRootRelativePath()).startsWith("Основа.Надстройка");
  }

  @Test
  void brokenObjectIsNamedFromWorkspaceRoot(@TempDir Path root) throws Exception {
    SamplesSubmodulePaths.copy(Path.of("src/test/resources/edt-extension"), root);
    Path object;
    try (Stream<Path> files = Files.walk(root)) {
      object = files
          .filter(file -> file.getFileName().toString().endsWith(".mdo"))
          .filter(file -> !file.endsWith(EdtLayout.CONFIGURATION_MDO))
          .sorted()
          .findFirst()
          .orElseThrow();
    }
    List<String> lines = new ArrayList<>(Files.readAllLines(object, StandardCharsets.UTF_8));
    lines.add(lines.size() - 1, "<<<<<<< HEAD");
    Files.write(object, lines, StandardCharsets.UTF_8);
    String relative = root.relativize(object).toString().replace('\\', '/');

    assertThatThrownBy(() -> ProjectMetadataTreeBuilder.build(root))
        .isInstanceOf(IOException.class)
        .satisfies(error -> assertThat(error.getMessage().lines().toList()).satisfiesExactly(
            first -> assertThat(first).isEqualTo("Не удалось прочитать проект 1С:EDT"),
            second -> assertThat(second).startsWith(relative + ": строка " + (lines.size() - 1) + ", столбец ")));
  }
}
