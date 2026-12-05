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

import io.github.yellowhammer.designerxml.SchemaVersion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Виды создаваемых элементов и правила вложенности управляемой формы. */
public record FormItemKind(String type, String label, String name, Family family, String edtType, String edtInfo) {

  public enum Family {
    FIELD, DECORATION, GROUP, BUTTON, TABLE, ADDITION
  }

  private static final Map<String, FormItemKind> KINDS = new LinkedHashMap<>();
  private static final Map<String, String> ADDITION_TYPES = Map.of(
    "SearchStringAddition", "SearchStringRepresentation",
    "ViewStatusAddition", "ViewStatusRepresentation",
    "SearchControlAddition", "SearchControl");
  private static final Set<String> TABLE_PANELS = Set.of("RowActionsPanel", "SelectedItemsActionsPanel");
  private static final Set<String> COMMAND_CONTAINERS = Set.of(
    "AutoCommandBar", "ContextMenu", "CommandBar", "ButtonGroup", "Popup", "RowActionsPanel",
    "SelectedItemsActionsPanel");
  private static final List<String> CONTAINERS = List.of(
    "Form", "UsualGroup", "Pages", "Page", "Table", "ColumnGroup", "AutoCommandBar", "ContextMenu",
    "CommandBar", "ButtonGroup", "Popup", "RowActionsPanel", "SelectedItemsActionsPanel");

  static {
    field("InputField", "Поле ввода", "Поле");
    field("CheckBoxField", "Поле флажка", "Флажок");
    field("RadioButtonField", "Поле переключателя", "Переключатель", "RadioButtonField", "RadioButtonsFieldExtInfo");
    field("LabelField", "Поле надписи", "ПолеНадписи");
    field("PictureField", "Поле картинки", "ПолеКартинки", "PictureField", "ImageFieldExtInfo");
    field("CalendarField", "Поле календаря", "Календарь");
    field("PeriodField", "Поле периода", "Период");
    field("ProgressBarField", "Поле индикатора", "Индикатор");
    field("TrackBarField", "Поле полосы прокрутки", "ПолосаПрокрутки");
    field("ChartField", "Поле диаграммы", "Диаграмма");
    field("GanttChartField", "Поле диаграммы Ганта", "ДиаграммаГанта");
    field("DendrogramField", "Поле дендрограммы", "Дендрограмма");
    field("GraphicalSchemaField", "Поле графической схемы", "ГрафическаяСхема", "GraphicalSchemaField",
      "FlowchartFieldExtInfo");
    field("GeographicalSchemaField", "Поле географической схемы", "ГеографическаяСхема", "GeographicalSchemaField",
      "GeographicalMapFieldExtInfo");
    field("PlannerField", "Поле планировщика", "Планировщик");
    field("TextDocumentField", "Поле текстового документа", "ТекстовыйДокумент", "TextDocumentField",
      "TextDocFieldExtInfo");
    field("FormattedDocumentField", "Поле форматированного документа", "ФорматированныйДокумент",
      "FormattedDocumentField", "FormattedDocFieldExtInfo");
    field("SpreadSheetDocumentField", "Поле табличного документа", "ТабличныйДокумент",
      "SpreadsheetDocumentField", "SpreadSheetDocFieldExtInfo");
    field("HTMLDocumentField", "Поле HTML-документа", "HTMLДокумент", "HTMLDocumentField", "HtmlFieldExtInfo");
    field("PDFDocumentField", "Поле PDF-документа", "PDFДокумент");
    field("RepresentableDocumentField", "Поле отображаемого документа", "ОтображаемыйДокумент", null, null);
    register("LabelDecoration", "Декорация «Надпись»", "Надпись", Family.DECORATION, "Label", "LabelDecorationExtInfo");
    register("PictureDecoration", "Декорация «Картинка»", "Картинка", Family.DECORATION, "Picture",
      "PictureDecorationExtInfo");
    register("Button", "Кнопка", "Кнопка", Family.BUTTON, "Button", null);
    register("Table", "Таблица", "Таблица", Family.TABLE, "Table", null);
    group("UsualGroup", "Группа", "Группа", "UsualGroupExtInfo");
    group("Pages", "Страницы", "Страницы", "PagesGroupExtInfo");
    group("Page", "Страница", "Страница", "PageGroupExtInfo");
    group("ColumnGroup", "Группа колонок", "ГруппаКолонок", "ColumnGroupExtInfo");
    group("CommandBar", "Командная панель", "КоманднаяПанель", "CommandBarExtInfo");
    group("ButtonGroup", "Группа кнопок", "ГруппаКнопок", "ButtonGroupExtInfo");
    group("Popup", "Подменю", "Подменю", "PopupGroupExtInfo");
    group("RowActionsPanel", "Панель действий строки", "ПанельДействийСтроки", null);
    group("SelectedItemsActionsPanel", "Панель действий множественного выделения", "ПанельДействийВыделенныхСтрок", null);
    addition("SearchStringAddition", "Дополнение «Строка поиска»", "СтрокаПоиска");
    addition("ViewStatusAddition", "Дополнение «Состояние просмотра»", "СостояниеПросмотра");
    addition("SearchControlAddition", "Дополнение «Управление поиском»", "УправлениеПоиском");
  }

  private static void field(String type, String label, String name) {
    field(type, label, name, type, type + "ExtInfo");
  }

  private static void field(String type, String label, String name, String edtType, String extInfo) {
    register(type, label, name, Family.FIELD, edtType, extInfo);
  }

  private static void group(String type, String label, String name, String extInfo) {
    register(type, label, name, Family.GROUP, type, extInfo);
  }

  private static void addition(String type, String label, String name) {
    register(type, label, name, Family.ADDITION, type, type + "ExtInfo");
  }

  private static void register(String type, String label, String name, Family family, String edtType, String extInfo) {
    KINDS.put(type, new FormItemKind(type, label, name, family, edtType, extInfo));
  }

  public static FormItemKind require(String type) {
    FormItemKind kind = KINDS.get(type);
    if (kind == null) {
      throw new IllegalArgumentException("Этот вид элемента нельзя создать: " + type + ".");
    }
    return kind;
  }

  public static List<Option> available(SchemaVersion version, Set<String> edtKinds) {
    Set<String> schema = FormItemPropertyDictionary.itemKinds(version);
    List<Option> options = new ArrayList<>();
    for (FormItemKind kind : KINDS.values()) {
      if (schema.contains(kind.type()) && (edtKinds == null || supportsEdt(edtKinds, kind))) {
        var parents = CONTAINERS.stream().filter(parent -> fits(kind.type(), parent)).toList();
        options.add(new Option(kind.type(), kind.label(), kind.name(), parents, kind.family() == Family.ADDITION));
      }
    }
    return List.copyOf(options);
  }

  public static boolean supportsEdt(Set<String> edtKinds, FormItemKind kind) {
    if (kind.edtType() == null) {
      return false;
    }
    String key = kind.family() == Family.DECORATION ? kind.type() : kind.edtType();
    return edtKinds.contains(key);
  }

  public static boolean container(String type) {
    return type != null && CONTAINERS.contains(type);
  }

  /** Группы страниц, колонки и командные панели принимают элементы разных семейств. */
  public static boolean fits(String type, String parent) {
    String owner = parent == null ? "Form" : parent;
    if (type != null && TABLE_PANELS.contains(type)) {
      return "Table".equals(owner);
    }
    if ("Pages".equals(owner) || "Page".equals(type)) {
      return "Pages".equals(owner) && "Page".equals(type);
    }
    if ("Table".equals(owner) || "ColumnGroup".equals(owner)) {
      return "ColumnGroup".equals(type) || type != null && type.endsWith("Field");
    }
    if ("ColumnGroup".equals(type)) {
      return false;
    }
    if (COMMAND_CONTAINERS.contains(owner)) {
      return Set.of("Button", "ButtonGroup", "Popup", "LabelDecoration", "PictureDecoration",
        "SearchStringAddition", "SearchControlAddition", "ViewStatusAddition").contains(type);
    }
    return true;
  }

  public static boolean commandContainer(String type) {
    return type != null && COMMAND_CONTAINERS.contains(type);
  }

  public static boolean tableActionPanel(String type) {
    return type != null && TABLE_PANELS.contains(type);
  }

  public static String additionType(String type) {
    return type == null ? null : ADDITION_TYPES.get(type);
  }

  public record Option(String type, String label, String name, List<String> parents, boolean requiresSourceTable) {
  }
}
