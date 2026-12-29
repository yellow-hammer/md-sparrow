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

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import javax.xml.stream.XMLStreamException;

import io.github.yellowhammer.edt.EdtObjectRegions;
import io.github.yellowhammer.edt.EdtObjectRegions.Region;

/** Изменение состава команд формы, таблицы или поля табличного документа. */
public record FormCommandSelection(List<String> before, List<String> excluded) {

  /** Имена из другой версии платформы оставляем на месте. */
  public void check(FormItemPropertyChangeDto change, String type, List<String> current) {
    if (!"CommandSet".equals(change.property) || change.value != null || change.structuredValue != null
        || change.nestedValue != null || !current.equals(before) || excluded == null
        || new HashSet<>(excluded).size() != excluded.size()) {
      throw new IllegalArgumentException("Состав команд изменился или передан неверно");
    }
    var catalog = StandardCommandLabels.dto();
    Set<String> allowed = switch (type) {
      case "Form" -> catalog.labels.keySet();
      case "Table" -> catalog.tableLabels.keySet();
      case "SpreadSheetDocumentField", "SpreadsheetDocumentField" -> catalog.spreadsheetLabels.keySet();
      default -> throw new IllegalArgumentException("Для этого элемента нет состава команд");
    };
    var names = new HashSet<>(before);
    names.addAll(excluded);
    for (String name : names) {
      if (name == null || !name.matches("[A-Za-z][A-Za-z0-9_]*")
          || (!allowed.contains(name) && before.contains(name) != excluded.contains(name))) {
        throw new IllegalArgumentException("Недопустимая команда в составе команд");
      }
    }
  }

  /** Контейнер 1C:Конфигуратор заменяется только при известном составе его узлов. */
  String designer(String xml, MdObjectXmlRegions.Region current, String type, FormItemPropertyChangeDto change) {
    List<String> actual = List.of();
    if (current != null) {
      try {
        var children = EdtObjectRegions.children(xml, new Region(current.start(), current.end()));
        if (children.stream().anyMatch(child -> !"ExcludedCommand".equals(child.name()))) {
          throw new IllegalArgumentException("Состав команд содержит неизвестные настройки");
        }
        actual = children.stream().map(child -> EdtObjectRegions.text(xml, child.region())).toList();
      } catch (XMLStreamException error) {
        throw new IllegalArgumentException("Не удалось прочитать состав команд", error);
      }
    }
    check(change, type, actual);
    return excluded.stream().map(name -> "\t<ExcludedCommand>" + name + "</ExcludedCommand>")
        .collect(Collectors.joining("\n", "<CommandSet>\n", "\n</CommandSet>"));
  }

  /** Проверка результата до записи файла. */
  public void verify(List<String> written) {
    if (!excluded.equals(written)) {
      throw new IllegalStateException("После записи не совпал состав команд");
    }
  }
}
