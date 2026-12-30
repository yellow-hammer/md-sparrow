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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Содержимое управляемой формы: дерево элементов и данные формы.
 */
public final class FormContentDto {

  /** У формы расширения есть сохранённый снимок BaseForm. */
  public Boolean adopted;

  /** Заголовок формы на языке конфигурации. */
  public String title;

  /**
   * Свойства самой формы, записанные в корне файла: имя узла XML -> значение.
   *
   * <p>Отдаются отдельно от свойств элементов: положение командной панели, автозаголовок, режим
   * сохранения данных и прочее записаны у корня {@code Form}, а не у какого-либо элемента.
   */
  public Map<String, String> properties = new LinkedHashMap<>();

  /** Записанные значения цветов, шрифтов и картинок. */
  public Map<String, FormStructuredProperty> structuredProperties = new LinkedHashMap<>();

  /** Поля составных свойств в порядке записи. */
  public java.util.Map<String, List<FormNestedProperty.Field>> nestedProperties = new java.util.LinkedHashMap<>();

  /** Команды, исключённые из состава формы ({@code CommandSet/ExcludedCommand}). */
  public List<String> excludedCommands = new ArrayList<>();

  /** Настройки команд панели навигации и командной панели. */
  public List<FormCommandInterface.Item> commandInterface = new ArrayList<>();

  /** Дерево элементов формы в порядке файла. */
  public List<FormItemDto> items = new ArrayList<>();

  /** Пути с проверкой заполнения для предпросмотра в канале read-json. */
  public Set<String> requiredPaths;

  /** Реквизиты формы. */
  public List<FormAttributeDto> attributes = new ArrayList<>();

  /** Команды формы. */
  public List<FormCommandDto> commands = new ArrayList<>();

  /** Параметры формы. */
  public List<FormParameterDto> parameters = new ArrayList<>();

  /** Обработчики событий формы. */
  public List<FormEventDto> events = new ArrayList<>();

  /**
   * Отмечает унаследованные записи по снимку, даже если исходный проект недоступен.
   * Элемент можно переместить в другую группу, его идентификатор при этом сохраняется.
   *
   * @param base сохранённое состояние формы в расширении
   */
  public void markBorrowed(FormContentDto base) {
    adopted = true;
    Set<String> ids = new java.util.HashSet<>();
    collectIds(base.items, ids);
    markItems(items, ids);
    markAttributes(attributes, base.attributes);
    var commandNames = names(base.commands, entry -> entry.name);
    var parameterNames = names(base.parameters, entry -> entry.name);
    commands.stream().filter(entry -> entry.name != null && commandNames.contains(entry.name))
        .forEach(entry -> entry.borrowed = true);
    parameters.stream().filter(entry -> entry.name != null && parameterNames.contains(entry.name))
        .forEach(entry -> entry.borrowed = true);
  }

  private static <T> Set<String> names(List<T> entries, Function<T, String> name) {
    var names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    entries.stream().map(name).filter(java.util.Objects::nonNull).forEach(names::add);
    return names;
  }

  private static void collectIds(List<FormItemDto> items, Set<String> ids) {
    for (FormItemDto item : items) {
      if (item.id != null && !item.id.isEmpty()) {
        ids.add(item.id);
      }
      collectIds(item.items, ids);
    }
  }

  private static void markItems(List<FormItemDto> items, Set<String> ids) {
    for (FormItemDto item : items) {
      if (ids.contains(item.id)) {
        item.borrowed = true;
      }
      markItems(item.items, ids);
    }
  }

  private static void markAttributes(List<FormAttributeDto> entries, List<FormAttributeDto> base) {
    for (var entry : entries) {
      if (entry.name != null) {
        base.stream().filter(other -> entry.name.equalsIgnoreCase(other.name)).findFirst().ifPresent(other -> {
          entry.borrowed = true;
          markAttributes(entry.columns, other.columns);
        });
      }
    }
  }
}
