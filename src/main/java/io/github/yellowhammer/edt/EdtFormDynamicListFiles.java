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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import io.github.yellowhammer.designerxml.cf.CatalogNameConstraints;
import io.github.yellowhammer.designerxml.cf.FormDynamicListSettings;

/** Хранение внешних настроек реквизита EDT рядом с Form.form. */
final class EdtFormDynamicListFiles {

  private EdtFormDynamicListFiles() {
  }

  /** Создание, перенос или удаление файла вслед за его реквизитом. */
  record Change(String before, String after) {

    void apply(Path form) throws IOException {
      Path source = before == null ? null : settings(form, before);
      Path target = after == null ? null : settings(form, after);
      boolean sourceExists = source != null && Files.exists(source, LinkOption.NOFOLLOW_LINKS);
      if (sourceExists && !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
        throw new IOException("Недоступен файл настроек динамического списка " + before + ".");
      }
      if (target != null && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
        if (sourceExists && source.equals(target)) {
          // На регистронезависимой файловой системе путь к настройкам уже указывает на этот файл.
          return;
        }
        throw new IOException("Настройки динамического списка " + after + " уже существуют.");
      }
      if (source == null) {
        if (target == null) {
          throw new IllegalArgumentException("Не указан реквизит динамического списка.");
        }
        Files.createDirectories(target.getParent());
        Files.writeString(target, FormDynamicListSettings.edtFile(), StandardOpenOption.CREATE_NEW);
      } else if (sourceExists) {
        if (target == null) {
          Files.delete(source);
        } else {
          Files.createDirectories(target.getParent());
          Files.move(source, target);
        }
        removeEmpty(source.getParent());
        removeEmpty(source.getParent().getParent());
      }
    }
  }

  private static Path settings(Path form, String name) throws IOException {
    CatalogNameConstraints.check(name);
    Path attributes = form.resolveSibling("Attributes");
    Path folder = attributes.resolve(name);
    Path info = folder.resolve("ExtInfo");
    for (Path directory : new Path[] {attributes, folder, info}) {
      if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)
          && !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
        throw new IOException("Недоступна папка настроек динамического списка " + name + ".");
      }
    }
    return info.resolve("ListSettings.dcss");
  }

  private static void removeEmpty(Path directory) throws IOException {
    try (var entries = Files.newDirectoryStream(directory)) {
      if (entries.iterator().hasNext()) {
        return;
      }
    }
    try {
      Files.delete(directory);
    } catch (java.nio.file.DirectoryNotEmptyException ignored) {
      // Не удаляем другие файлы, добавленные в папку одновременно.
    }
  }
}
