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
package io.github.yellowhammer.onescript;

import com.google.gson.Gson;
import io.github.yellowhammer.designerxml.Ssl31SubmodulePaths;
import io.github.yellowhammer.designerxml.cli.DesignerXmlCli;
import io.github.yellowhammer.onescript.OneScriptLibrary.Input;
import io.github.yellowhammer.onescript.OneScriptLibrary.Member;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import static org.assertj.core.api.Assertions.assertThat;

class OneScriptLibraryTest {

  private static final Path LIBRARY = Ssl31SubmodulePaths.projectRoot().resolve("lib");
  private static final Path MANIFEST = LIBRARY.resolve("lib.config");
  private static final Path SCRIPT = LIBRARY.resolve("Калькулятор.os");

  @TempDir
  Path project;

  @Test
  void readsManifestAndUndeclaredClassesUnderIt() throws IOException {
    copy(MANIFEST, "lib/lib.config");
    copy(SCRIPT, "lib/Калькулятор.os");
    copy(SCRIPT, "lib/Классы/Помощник.os");

    var library = OneScriptLibrary.read(project);

    assertThat(library.members()).containsExactly(
      new Member("class", "Калькулятор", "lib/Калькулятор.os"),
      new Member("class", "Помощник", "lib/Классы/Помощник.os"));
    assertThat(library.inputs()).filteredOn(input -> input.file().equals("lib/lib.config"))
      .singleElement().extracting(Input::modified).as("от содержимого манифеста зависит состав").isNotNull();
  }

  @Test
  void manifestLineWithoutFileWaitsForIt() throws IOException {
    copy(MANIFEST, "lib/lib.config");

    var library = OneScriptLibrary.read(project);

    assertThat(library.members()).isEmpty();
    assertThat(library.inputs()).contains(new Input("lib/Калькулятор.os", "missing", null));
  }

  @Test
  void brokenManifestKeepsUndeclaredClasses() throws IOException {
    byte[] manifest = Files.readAllBytes(MANIFEST);
    Files.createDirectories(project.resolve("lib"));
    Files.write(project.resolve("lib/lib.config"), Arrays.copyOf(manifest, manifest.length / 2));
    copy(SCRIPT, "lib/Калькулятор.os");
    copy(SCRIPT, "lib/Классы/Помощник.os");

    assertThat(OneScriptLibrary.read(project).members())
      .containsExactly(new Member("class", "Помощник", "lib/Классы/Помощник.os"));
  }

  @Test
  void conventionLibraryTakesNestedClassesButNotItsScripts() throws IOException {
    copy(SCRIPT, "src/Классы/Калькулятор.os");
    copy(SCRIPT, "src/Модули/Расчеты.os");
    copy(SCRIPT, "src/Подсистема/Классы/Вложенный.os");
    copy(SCRIPT, "tests/Тест.os");

    assertThat(OneScriptLibrary.read(project).members()).containsExactly(
      new Member("class", "Калькулятор", "src/Классы/Калькулятор.os"),
      new Member("module", "Расчеты", "src/Модули/Расчеты.os"),
      new Member("class", "Вложенный", "src/Подсистема/Классы/Вложенный.os"));
  }

  @Test
  void flatRootLeavesSubdirectoriesToTheirOwnLibraries() throws IOException {
    copy(SCRIPT, "src/main.os");
    copy(SCRIPT, "src/Подсистема/Классы/Класс.os");
    copy(SCRIPT, "tests/Тест.os");

    assertThat(OneScriptLibrary.read(project).members()).containsExactly(
      new Member("module", "main", "src/main.os"),
      new Member("class", "Класс", "src/Подсистема/Классы/Класс.os"));
  }

  @Test
  void skipsInstalledPackagesAndHiddenDirectories() throws IOException {
    copy(SCRIPT, "src/Классы/Калькулятор.os");
    copy(MANIFEST, "oscript_modules/calculator/lib.config");
    copy(SCRIPT, "oscript_modules/calculator/Калькулятор.os");
    copy(SCRIPT, ".hidden/Классы/Скрытый.os");

    var library = OneScriptLibrary.read(project);

    assertThat(library.members()).containsExactly(new Member("class", "Калькулятор", "src/Классы/Калькулятор.os"));
    assertThat(library.inputs()).extracting(Input::file)
      .noneMatch(file -> file.startsWith("oscript_modules") || file.startsWith(".hidden"));
  }

  @Test
  void nestedProjectDoesNotAppearInParent() throws IOException {
    copy(SCRIPT, "src/Классы/Текущий.os");
    copy(Ssl31SubmodulePaths.projectRoot().resolve("packagedef"), "src/Подпроект/packagedef");
    copy(MANIFEST, "src/Подпроект/lib.config");
    copy(SCRIPT, "src/Подпроект/Калькулятор.os");
    copy(SCRIPT, "src/Подпроект/Классы/Чужой.os");

    assertThat(OneScriptLibrary.read(project).members())
      .containsExactly(new Member("class", "Текущий", "src/Классы/Текущий.os"));
  }

  @Test
  void winowConfigSelectsControllerScripts() throws IOException {
    copyWinow("autumn-properties.json", "autumn-properties.json");
    copyWinow("КонтролКорень.os", "src/Controls/Вложенный/КонтролКорень.os");
    copy(SCRIPT, "src/Controls/Калькулятор.os");
    copyWinow("КонтролКорень.os", "app/КонтролКорень.os");

    var library = OneScriptLibrary.read(project);

    assertThat(library.members()).filteredOn(member -> member.kind().equals("controller"))
      .containsExactly(new Member("controller", "КонтролКорень", "src/Controls/Вложенный/КонтролКорень.os"));
    assertThat(library.members()).noneMatch(member -> member.file().equals("src/Controls/Вложенный/КонтролКорень.os")
      && !member.kind().equals("controller"));
    assertThat(library.inputs()).filteredOn(input -> input.file().equals("src/Controls/Калькулятор.os"))
      .singleElement().extracting(Input::modified).isNotNull();
  }

  @Test
  void defaultAppDirectoryIsUsedForWinow() throws IOException {
    copyWinow("КонтролКорень.os", "app/КонтролКорень.os");
    assertThat(OneScriptLibrary.read(project).members())
      .containsExactly(new Member("controller", "КонтролКорень", "app/КонтролКорень.os"));
  }

  @Test
  void readJsonAnswersWithLibrary() throws IOException {
    copy(MANIFEST, "lib/lib.config");
    copy(SCRIPT, "lib/Калькулятор.os");
    copy(SCRIPT, "src/Проверки/Классы/Проверка.os");
    Path params = project.resolve("params.json");
    Files.writeString(params, new Gson().toJson(Map.of(
      "op", "onescript-library",
      "projectRoot", project.toString(),
      "oneScriptExcludedDirs", List.of("src/Проверки"))), StandardCharsets.UTF_8);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    PrintStream previous = System.out;
    int exit;
    try {
      System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
      exit = new CommandLine(new DesignerXmlCli()).execute("read-json", "--params", params.toString());
    } finally {
      System.setOut(previous);
    }

    assertThat(exit).isZero();
    assertThat(out.toString(StandardCharsets.UTF_8))
      .contains("\"members\":[{\"kind\":\"class\",\"name\":\"Калькулятор\",\"file\":\"lib/Калькулятор.os\"}]");
  }

  private void copyWinow(String source, String target) throws IOException {
    Path file = project.resolve(target);
    Files.createDirectories(file.getParent());
    try (var contents = OneScriptLibraryTest.class.getResourceAsStream("/onescript/winow/" + source)) {
      Files.copy(java.util.Objects.requireNonNull(contents, source), file);
    }
  }

  private void copy(Path source, String target) throws IOException {
    Path file = project.resolve(target);
    Files.createDirectories(file.getParent());
    Files.copy(source, file);
  }
}
