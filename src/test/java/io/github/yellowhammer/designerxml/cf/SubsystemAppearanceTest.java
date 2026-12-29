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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.Ssl31SubmodulePaths;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectProperties;
import io.github.yellowhammer.edt.EdtObjectWriter;
import io.github.yellowhammer.edt.EdtSubsystemCommandInterface;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

class SubsystemAppearanceTest {

  @TempDir Path temp;

  private List<Path> sources(String dir) throws Exception {
    try (var files = Files.list(Ssl31SubmodulePaths.projectRoot().resolve("src/cf").resolve(dir))) {
      return files.filter(file -> file.toString().endsWith(".xml")).sorted().toList();
    }
  }

  private List<Path> copies(Path file) throws Exception {
    String name = file.getFileName().toString().replaceFirst("\\.xml$", "");
    Path edt = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src")
      .resolve(file.getParent().getFileName()).resolve(name).resolve(name + ".mdo");
    Path dir = Files.createDirectories(temp.resolve(name));
    return List.of(Files.copy(file, dir.resolve(file.getFileName())), Files.copy(edt, dir.resolve(edt.getFileName())));
  }

  private MdObjectPropertiesDto read(Path file) throws Exception {
    return file.toString().endsWith(".xml") ? MdObjectPropertiesEdit.readDto(file, SchemaVersion.V2_20)
      : EdtObjectProperties.readDto(file, EdtModel.bundled());
  }

  private void write(Path file, MdObjectPropertiesDto dto) throws Exception {
    if (file.toString().endsWith(".xml")) {
      MdObjectPropertiesEdit.writeDto(file, SchemaVersion.V2_20, dto);
    } else {
      EdtObjectWriter.writeDto(file, dto, EdtModel.bundled());
    }
  }

  @Test
  void changeAndClearPictureAndOneTranslationWithoutChangingContent() throws Exception {
    var pictures = new ArrayList<String>();
    Path source = null;
    Path empty = null;
    for (Path file : sources("Subsystems")) {
      var dto = read(file);
      if (dto.picture.isEmpty()) {
        empty = file;
      } else {
        pictures.add(dto.picture);
        if (!dto.explanations.isEmpty()) {
          source = file;
        }
      }
    }
    assertThat(source).isNotNull();
    assertThat(empty).isNotNull();
    for (Path original : List.of(source, empty)) {
      for (Path file : copies(original)) {
        var dto = read(file);
        var refs = List.copyOf(dto.contentRefs);
        String before = dto.picture;
        String next = pictures.stream().filter(picture -> !picture.equals(before)).findFirst().orElseThrow();
        String text = dto.synonym + " & < >";
        String code = dto.languageCode;
        String other = code.equals("en") ? "ru" : "en";
        dto.explanations = Map.of(code, text, other, dto.synonym);
        dto.picture = next;
        write(file, dto);
        var changed = read(file);
        assertThat(changed.picture).isEqualTo(next);
        assertThat(changed.explanations).containsEntry(code, text).containsEntry(other, dto.synonym);
        var stored = Files.readAllBytes(file);
        write(file, changed);
        assertThat(Files.readAllBytes(file)).isEqualTo(stored);
        changed.explanations = Map.of(code, "");
        changed.picture = "";
        write(file, changed);
        var cleared = read(file);
        assertThat(cleared.picture).isEmpty();
        assertThat(cleared.explanations).doesNotContainKey(code).containsEntry(other, dto.synonym);
        assertThat(cleared.contentRefs).isEqualTo(refs);
        var saved = Files.readAllBytes(file);
        cleared.picture = "../" + next;
        assertThatThrownBy(() -> write(file, cleared)).isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.readAllBytes(file)).isEqualTo(saved);
      }
    }
  }

  @Test
  void commonAttributeInputChoicesPersistTogether() throws Exception {
    for (Path file : copies(sources("CommonAttributes").getFirst())) {
      var dto = read(file);
      var attr = dto.commonAttribute;
      assertThat(List.of(attr.quickChoice, attr.createOnInput, attr.choiceHistoryOnInput)).containsOnly("AUTO");
      attr.quickChoice = "USE";
      attr.createOnInput = "DONT_USE";
      attr.choiceHistoryOnInput = "DONT_USE";
      write(file, dto);
      var actual = read(file).commonAttribute;
      assertThat(actual.quickChoice).isEqualTo(attr.quickChoice);
      assertThat(actual.createOnInput).isEqualTo(attr.createOnInput);
      assertThat(actual.choiceHistoryOnInput).isEqualTo(attr.choiceHistoryOnInput);
    }
  }

  @Test
  void edtKeepsVisibilityForMultipleRolesOnOneCommand() throws Exception {
    for (Path file : sources("Subsystems")) {
      if (!Files.isRegularFile(SubsystemCommandInterfaceFile.interfacePath(file))) {
        continue;
      }
      Path edt = copies(file).getLast();
      var dto = SubsystemCommandInterfaceFile.read(file);
      if (dto.visibility.isEmpty()) {
        continue;
      }
      var roles = SubsystemCommandInterfaceFileTest.formRoleVisibility();
      assertThat(roles.size()).isGreaterThan(1);
      dto.visibility.getFirst().roles = roles;
      EdtSubsystemCommandInterface.write(edt, dto);
      assertThat(EdtSubsystemCommandInterface.read(edt).visibility.getFirst().roles)
        .usingRecursiveFieldByFieldElementComparator().isEqualTo(roles);
      return;
    }
    throw new AssertionError("Нет подсистемы с настройками видимости");
  }
}
