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

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.Gson;
import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.Ssl31SubmodulePaths;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;

class FormGlobalCommandsTest {

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void partialProjectSkipsCommandsOfMissingOrMismatchedObjects(boolean edt, @TempDir Path temp) throws Exception {
    Path source = edt ? Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src")
      : Ssl31SubmodulePaths.projectRoot().resolve("src/cf");
    Path root = Files.createDirectories(temp.resolve("src"));
    String config = edt ? "Configuration/Configuration.mdo" : "Configuration.xml";
    String catalog = edt ? "Catalogs/Валюты/Валюты.mdo" : "Catalogs/Валюты.xml";
    String report = edt ? "Reports/_ДемоДинамикаИзмененийФайлов/_ДемоДинамикаИзмененийФайлов.mdo"
      : "Reports/_ДемоДинамикаИзмененийФайлов.xml";
    for (String path : java.util.List.of(config, catalog, report)) {
      Files.createDirectories(root.resolve(path).getParent());
      Files.copy(source.resolve(path.equals(report) ? catalog : path), root.resolve(path));
    }

    var commands = FormGlobalCommands.read(root.resolve(config), edt ? null : SchemaVersion.V2_20).commands();
    assertThat(commands).extracting(FormGlobalCommands.Command::name)
      .contains("Catalog.Валюты.StandardCommand.OpenList")
      .allMatch(name -> name.startsWith("Catalog.Валюты."));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void совпавшиеПодписиСохраняютОбаРаздела(boolean edt, @TempDir Path temp) throws Exception {
    Path source = edt ? Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src")
      : Ssl31SubmodulePaths.projectRoot().resolve("src/cf");
    Path root = Files.createDirectories(temp.resolve("src"));
    String config = edt ? "Configuration/Configuration.mdo" : "Configuration.xml";
    Files.createDirectories(root.resolve(config).getParent());
    Path file = Files.copy(source.resolve(config), root.resolve(config));
    String first = "_ДемоАнкетирование";
    String second = "_ДемоБизнесПроцессыИЗадачи";
    for (String name : java.util.List.of(first, second)) {
      String path = "Subsystems/" + name + (edt ? "/" + name + ".mdo" : ".xml");
      Files.createDirectories(root.resolve(path).getParent());
      String text = Files.readString(source.resolve(path));
      String tag = edt ? "value" : "v8:content";
      Files.writeString(root.resolve(path), text.replaceFirst("<" + tag + ">[^<]+</" + tag + ">",
        "<" + tag + ">" + second + "</" + tag + ">"));
    }
    var catalog = FormGlobalCommands.read(file, edt ? null : SchemaVersion.V2_20);
    assertThat(catalog.sections()).containsOnlyKeys("Subsystem." + first, "Subsystem." + second);
    assertThat(catalog.sectionTitles()).containsEntry("Subsystem." + first, second)
      .containsEntry("Subsystem." + second, second);
    assertThat(catalog.sections().values()).allMatch(refs -> !refs.isEmpty());
    assertThat(catalog.sectionPictures().keySet()).isSubsetOf(catalog.sections().keySet());
  }

  @Test
  void bothFormatsExposeTheSameCommandsAndParameterTypes() throws Exception {
    Path xml = Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Configuration.xml");
    Path edt = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src", "Configuration", "Configuration.mdo");
    var cfCatalog = FormGlobalCommands.read(xml, SchemaVersion.V2_20);
    var edtCatalog = FormGlobalCommands.read(edt, null);
    var json = new Gson();
    var cfJson = json.toJsonTree(cfCatalog).getAsJsonObject();
    var edtJson = json.toJsonTree(edtCatalog).getAsJsonObject();
    assertThat(cfJson.keySet()).containsExactlyInAnyOrder("commands", "placements", "sections",
      "sectionTitles", "sectionPictures", "defined", "hierarchical", "nonPosting");
    assertThat(edtJson.keySet()).isEqualTo(cfJson.keySet());
    for (String field : java.util.List.of("placements", "sections", "sectionTitles", "sectionPictures", "defined")) {
      var values = cfJson.getAsJsonObject(field);
      assertThat(values.keySet()).isNotEmpty();
      assertThat(edtJson.get(field)).isEqualTo(values);
    }
    for (String field : java.util.List.of("hierarchical", "nonPosting")) {
      assertThat(cfJson.getAsJsonArray(field).size()).isPositive();
      assertThat(edtJson.get(field)).isEqualTo(cfJson.get(field));
    }
    assertThat(edtCatalog.sections().keySet()).containsExactlyElementsOf(cfCatalog.sections().keySet());
    cfCatalog.placements().forEach((section, placement) ->
      assertThat(edtCatalog.placements().get(section).keySet()).containsExactlyElementsOf(placement.keySet()));
    var pictures = cfJson.getAsJsonObject("sectionPictures");
    assertThat(pictures.get("Subsystem._ДемоАнкетирование").getAsString()).isEqualTo("CommonPicture._ДемоРазделАнкетирование");
    var cfCommands = cfCatalog.commands();
    var edtCommands = edtCatalog.commands();
    assertThat(edtCommands).containsExactlyInAnyOrderElementsOf(cfCommands);
    for (var commands : java.util.List.of(cfCommands, edtCommands)) {
      assertThat(commands).anyMatch(item -> item.name().startsWith("Catalog.") && item.name().contains(".Command.")
        && item.types().stream().anyMatch(type -> type.startsWith("cfg:CatalogRef.")));
      assertThat(commands).anyMatch(item -> item.name().startsWith("CommonCommand.") && !item.types().isEmpty());
      assertThat(commands).anyMatch(item -> item.name().endsWith(".StandardCommand.OpenList") && item.types().isEmpty());
      assertThat(commands).anyMatch(item -> item.name().startsWith("Document.")
        && item.name().endsWith(".StandardCommand.Create") && item.types().isEmpty());
      assertThat(commands).extracting(FormGlobalCommands.Command::name)
        .contains("DataProcessor._ДемоВыборОбъектовМетаданных.StandardCommand.Open")
        .doesNotContain("DataProcessor._ДемоПечатьДоговораКуплиПродажи.StandardCommand.Open");
      assertThat(commands).noneMatch(item -> item.name().startsWith("Report.")
        && item.name().endsWith(".StandardCommand.Create"));
    }
  }
}
