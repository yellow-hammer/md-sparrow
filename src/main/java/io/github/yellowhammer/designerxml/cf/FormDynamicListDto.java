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

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/** Источник данных динамического списка. В запросе на правку отсутствующие значения сохраняются. */
public record FormDynamicListDto(String mainTable, Boolean customQuery, String queryText, Boolean dynamicDataRead) {

  public static final String TYPE = "cfg:DynamicList";

  private static final Pattern MAIN_TABLE = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_]*(?:\\.[\\p{L}_][\\p{L}\\p{N}_]*)+");

  /** Тип реквизита включает динамический список. У реквизита этот тип должен быть единственным. */
  public static boolean in(MdTypeDescriptionDto type) {
    return type != null && type.types != null && type.types.contains(TYPE);
  }

  /** Динамический список применим только к отдельному реквизиту формы. */
  public static void checkType(MdTypeDescriptionDto type, boolean attribute) {
    if (!attribute) {
      throw new IllegalArgumentException("Тип «Динамический список» доступен только для реквизита формы.");
    }
    if (!List.of(TYPE).equals(type.types) || !empty(type.typeSets) || !empty(type.typeIds)) {
      throw new IllegalArgumentException("Динамический список не может входить в составной тип.");
    }
  }

  /** Пустой источник до выбора таблицы или ввода запроса. */
  public static FormDynamicListDto defaults() {
    return new FormDynamicListDto("", false, "", true);
  }

  /** Приводит запись проекта к виду, общему для Конфигуратора и EDT. */
  public static FormDynamicListDto read(String table, Boolean custom, String query, boolean dynamic) {
    return new FormDynamicListDto(Objects.toString(table, ""), Boolean.TRUE.equals(custom),
      Objects.toString(query, ""), dynamic);
  }

  /** Применяет переданные свойства и проверяет выбранный источник. */
  public FormDynamicListDto update(FormDynamicListDto patch) {
    if (patch == null) {
      return this;
    }
    String table = patch.mainTable != null ? patch.mainTable.trim() : mainTable;
    if (patch.mainTable != null && !table.isEmpty() && !MAIN_TABLE.matcher(table).matches()) {
      throw new IllegalArgumentException("Укажите основную таблицу в формате Вид.Имя.");
    }
    String query = patch.queryText == null ? queryText : patch.queryText.replace("\r\n", "\n").replace('\r', '\n');
    boolean custom = patch.customQuery == null ? customQuery : patch.customQuery;
    if (custom && query.isBlank()) {
      throw new IllegalArgumentException("Введите текст произвольного запроса.");
    }
    return new FormDynamicListDto(table, custom, custom ? query : "",
      patch.dynamicDataRead == null ? dynamicDataRead : patch.dynamicDataRead);
  }

  private static boolean empty(List<String> values) {
    return values == null || values.isEmpty();
  }
}
