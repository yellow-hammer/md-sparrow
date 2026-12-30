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

/**
 * Команда формы.
 */
public final class FormCommandDto {

  /** Запись есть и в сохранённой форме расширения. */
  public Boolean borrowed;

  public String name;

  /** Заголовок на языке конфигурации. */
  public String title;

  /** Подсказка команды на языке конфигурации. */
  public String toolTip;

  /** Картинка команды, которую наследуют кнопки без собственной картинки. */
  public FormStructuredProperty picture;

  /** Процедура-обработчик команды в модуле формы. */
  public String action;
}
