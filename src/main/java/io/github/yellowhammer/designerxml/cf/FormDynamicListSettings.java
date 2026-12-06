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

/** Начальные настройки списка с идентификаторами штатных пользовательских настроек 1С. */
public final class FormDynamicListSettings {

  private FormDynamicListSettings() {
  }

  /** Тело настроек для встроенного узла Конфигуратора либо отдельного файла EDT. */
  public static String defaultSettings(String prefix) {
    return setting(prefix, "filter", "dfcece9d-5077-440b-b6b3-45a5cb4538eb")
      + setting(prefix, "order", "88619765-ccb3-46c6-ac52-38e9c992ebd4")
      + setting(prefix, "conditionalAppearance", "b75fecce-942b-4aed-abc9-e6a02e460fb3")
      + element(prefix, "itemsViewMode", "Normal")
      + element(prefix, "itemsUserSettingID", "911b6018-f537-43e8-a417-da56b22f9aec");
  }

  /** Штатные настройки нового динамического списка, которые EDT хранит рядом с формой. */
  public static String edtFile() {
    String header = """
        <?xml version="1.0" encoding="UTF-8"?>
        <Settings xmlns="http://v8.1c.ru/8.1/data-composition-system/settings" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:v8="http://v8.1c.ru/8.1/data/core" xmlns:v8ui="http://v8.1c.ru/8.1/data/ui" xmlns:style="http://v8.1c.ru/8.1/data/ui/style" xmlns:sys="http://v8.1c.ru/8.1/data/ui/fonts/system" xmlns:web="http://v8.1c.ru/8.1/data/ui/colors/web" xmlns:win="http://v8.1c.ru/8.1/data/ui/colors/windows" xmlns:dcscor="http://v8.1c.ru/8.1/data-composition-system/core">
        """;
    return header + XmlGranularPatch.formatInsertion(header, "\t", defaultSettings("")) + "\n</Settings>\n";
  }

  private static String setting(String prefix, String type, String id) {
    return element(prefix, type, element(prefix, "viewMode", "Normal") + element(prefix, "userSettingID", id));
  }

  private static String element(String prefix, String tag, String content) {
    return "<" + prefix + tag + ">" + content + "</" + prefix + tag + ">";
  }
}
