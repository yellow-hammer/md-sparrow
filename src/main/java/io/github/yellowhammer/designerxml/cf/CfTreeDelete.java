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
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Удаление дерева файлов внутри каталога выгрузки без удаления самого корня.
 */
public final class CfTreeDelete {

  private static final Set<String> PROJECT_ENTRIES = Set.of(
    ".git", ".gitignore", ".gitattributes", ".vscode", "packagedef", "readme", "readme.md", "tests");

  private CfTreeDelete() {
  }

  /**
   * Очищает каталог выгрузки, сохраняя служебные файлы проекта и тесты в его корне.
   *
   * @param cfRoot каталог выгрузки; если отсутствует или не каталог — без действия / {@link IllegalArgumentException}
   */
  public static void deleteAllContents(Path cfRoot) throws IOException {
    Objects.requireNonNull(cfRoot, "cfRoot");
    if (!Files.exists(cfRoot)) {
      return;
    }
    if (!Files.isDirectory(cfRoot)) {
      throw new IllegalArgumentException("Ожидается каталог выгрузки: " + cfRoot);
    }
    if (belongsToEdtProject(cfRoot)) {
      throw new IllegalArgumentException(
        "Каталог принадлежит проекту 1С:EDT, выгрузка конфигуратора туда не пишется: " + cfRoot);
    }
    try (Stream<Path> stream = Files.list(cfRoot)) {
      for (Path child : stream.toList()) {
        if (PROJECT_ENTRIES.contains(child.getFileName().toString().toLowerCase(Locale.ROOT))) {
          continue;
        }
        deleteRecursively(child);
      }
    }
  }

  /**
   * Каталог проекта 1С:EDT или его {@code src}: у выгрузки конфигуратора ни описания
   * {@code Configuration/Configuration.mdo}, ни файлов проекта не бывает.
   */
  private static boolean belongsToEdtProject(Path directory) {
    Path parent = directory.getParent();
    return Files.isRegularFile(directory.resolve("Configuration").resolve("Configuration.mdo"))
      || Files.isRegularFile(directory.resolve(".project"))
      || (parent != null && Files.isRegularFile(parent.resolve(".project")));
  }

  private static void deleteRecursively(Path path) throws IOException {
    // Ссылка или точка соединения Windows может вести обратно в tests или .git.
    var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    if (attributes.isSymbolicLink() || attributes.isOther()) {
      return;
    }
    if (attributes.isDirectory()) {
      try (Stream<Path> stream = Files.list(path)) {
        for (Path child : stream.toList()) {
          deleteRecursively(child);
        }
      }
    }
    Files.delete(path);
  }
}
