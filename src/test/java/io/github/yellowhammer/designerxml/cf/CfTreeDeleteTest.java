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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Очистка каталога выгрузки. */
class CfTreeDeleteTest {

  @TempDir
  Path workspace;

  @Test
  void каталогВыгрузкиОчищаетсяЦеликом() throws Exception {
    Path dump = workspace.resolve("cf");
    Files.createDirectories(dump.resolve("Catalogs"));
    Files.writeString(dump.resolve("Configuration.xml"), "<x/>");
    Files.writeString(dump.resolve("Catalogs").resolve("Товары.xml"), "<x/>");

    CfTreeDelete.deleteAllContents(dump);

    assertThat(dump).isEmptyDirectory();
  }

  @Test
  void вКорнеВыгрузкиСохраняютсяФайлыПроектаИТесты() throws Exception {
    var keep = List.of(".git/HEAD", ".gitignore", ".gitattributes", ".vscode/settings.json",
      "packagedef", "README.md", "README", "tests/cfe/test.txt");
    for (String name : keep) {
      Path file = workspace.resolve(name);
      Files.createDirectories(file.getParent());
      Files.writeString(file, name);
    }
    Files.createFile(workspace.resolve("other.txt"));
    Files.createDirectories(workspace.resolve("Catalogs/tests"));

    CfTreeDelete.deleteAllContents(workspace);

    for (String name : keep) {
      assertThat(Files.readString(workspace.resolve(name))).isEqualTo(name);
    }
    assertThat(workspace.resolve("other.txt")).doesNotExist();
    assertThat(workspace.resolve("Catalogs")).doesNotExist();
  }

  @Test
  void файлGitВРабочемДеревеСохраняется() throws Exception {
    Path git = Files.createFile(workspace.resolve(".git"));
    CfTreeDelete.deleteAllContents(workspace);
    assertThat(git).isRegularFile();
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void очисткаНеЗаходитВТестыПоСсылке() throws Exception {
    Path tests = Files.createDirectory(workspace.resolve("tests"));
    Path file = Files.createFile(tests.resolve("keep.txt"));
    Files.createSymbolicLink(workspace.resolve("link"), tests);
    CfTreeDelete.deleteAllContents(workspace);
    assertThat(file).isRegularFile();
  }

  @Test
  void исходникиПроектаEdtНеОчищаются() throws Exception {
    Path project = workspace.resolve("Проект");
    Path source = project.resolve("src");
    Files.createDirectories(source.resolve("Configuration"));
    Files.writeString(source.resolve("Configuration").resolve("Configuration.mdo"), "<x/>");

    assertThatThrownBy(() -> CfTreeDelete.deleteAllContents(source))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("1С:EDT");
    assertThat(source.resolve("Configuration").resolve("Configuration.mdo")).exists();
  }

  @Test
  void каталогПроектаEdtНеОчищается() throws Exception {
    Path project = workspace.resolve("Проект");
    Files.createDirectories(project.resolve("DT-INF"));
    Files.writeString(project.resolve(".project"), "<projectDescription/>");
    Files.writeString(project.resolve("DT-INF").resolve("PROJECT.PMF"), "Manifest-Version: 1.0");

    assertThatThrownBy(() -> CfTreeDelete.deleteAllContents(project))
      .isInstanceOf(IllegalArgumentException.class);
    assertThat(project.resolve(".project")).exists();
  }
}
