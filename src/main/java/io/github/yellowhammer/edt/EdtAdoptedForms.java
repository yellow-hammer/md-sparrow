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
import java.nio.file.Path;
import java.util.List;

import io.github.yellowhammer.edt.EdtObjectReader.EdtNode;

/** Сохранённая базовая форма, с которой платформа сравнивает редактируемую форму расширения. */
final class EdtAdoptedForms {
  private static final String BASE_FORM = "BaseForm";
  private static final String FORM_FILE = "Form.form";

  private EdtAdoptedForms() {
  }

  static void ensureEditable(Path formFile) {
    Path directory = formFile.toAbsolutePath().normalize().getParent();
    if (Path.of(BASE_FORM).equals(directory.getFileName())
        && Files.isRegularFile(directory.resolveSibling(FORM_FILE))) {
      throw new IllegalArgumentException("Сохранённая форма BaseForm доступна только для чтения.");
    }
  }

  private static Path baseFile(Path formFile) {
    return formFile.resolveSibling(BASE_FORM).resolve(FORM_FILE);
  }

  static EdtFormTree itemTree(Path formFile) throws IOException {
    Path base = baseFile(formFile);
    return Files.isRegularFile(base) ? EdtFormTree.parse(Files.readString(base)) : null;
  }

  static EdtNode readBase(Path formFile) throws IOException {
    Path base = baseFile(formFile);
    return Files.isRegularFile(base) ? EdtObjectReader.read(base) : null;
  }

  static void ensureRemovable(EdtFormTree base, EdtFormTree.Node node) {
    if (base != null) {
      for (EdtFormTree.Node child : node.subtree()) {
        if (child.id != null && base.item(child.id) != null) {
          throw new IllegalArgumentException("Нельзя удалить заимствованный элемент " + child.name
              + ". Чтобы скрыть элемент, измените его доступность.");
        }
      }
    }
  }

  static void ensureOwnEntry(List<EdtNode> base, String id, String name) {
    if (base.stream().anyMatch(candidate -> sameEntry(candidate, id, name))) {
      throw new IllegalArgumentException("Нельзя удалить или переименовать заимствованную запись " + name + ".");
    }
  }

  static boolean sameEntry(EdtNode candidate, String id, String name) {
    String baseId = candidate.property("id");
    return id == null || baseId.isEmpty() ? name.equals(candidate.name()) : id.equals(baseId);
  }
}
