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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EStructuralFeature;

import io.github.yellowhammer.designerxml.cf.FormAttributeDto;
import io.github.yellowhammer.designerxml.cf.FormNestedProperty;
import io.github.yellowhammer.designerxml.cf.FormDynamicListDto;
import io.github.yellowhammer.designerxml.cf.FormCommandDto;
import io.github.yellowhammer.designerxml.cf.FormCommandInterface;
import io.github.yellowhammer.designerxml.cf.FormContentDto;
import io.github.yellowhammer.designerxml.cf.FormEventDto;
import io.github.yellowhammer.designerxml.cf.FormItemDto;
import io.github.yellowhammer.designerxml.cf.FormItemKind;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyDictionary;
import io.github.yellowhammer.designerxml.cf.FormStructuredProperty;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyDictionary.FormItemPropertyDto;
import io.github.yellowhammer.designerxml.cf.FormParameterDto;
import io.github.yellowhammer.designerxml.cf.MdTypeDescriptionDto;
import io.github.yellowhammer.edt.EdtObjectReader.EdtNode;

/**
 * Содержимое управляемой формы 1С:EDT.
 *
 * Форма лежит своим файлом {@code Form.form}, и разметка у неё другая: вид
 * элемента записан атрибутом {@code xsi:type}, а вложенные элементы, реквизиты и
 * команды - узлами того же файла. Контракт для панели общий с выгрузкой
 * конфигуратора.
 */
public final class EdtFormContent {

  /** Префикс вида элемента: {@code form:FormField} - это поле. */
  private static final String TYPE_PREFIX = "form:";

  /** Вид элемента, у которого свой вид записан отдельным свойством: поле, группа, дополнение. */
  private static final String KIND_PROPERTY = "type";

  /** Украшение схема зовёт по существу, конфигуратор - с видом: Label и LabelDecoration. */
  private static final String DECORATION = "Decoration";

  private static final String FORM_NAMESPACE = "http://g5.1c.ru/v8/dt/form";

  private EdtFormContent() {
  }

  /**
   * Читает содержимое формы.
   *
   * @param formFile файл {@code Form.form}
   * @param model метамодель EDT
   * @return элементы, реквизиты, команды, параметры и события формы
   * @throws IOException если файл не читается
   */
  public static FormContentDto read(Path formFile, EdtModel model) throws IOException {
    EdtOrdinaryForms.refuse(formFile);
    FormContentDto dto = read(EdtObjectReader.read(formFile), model);
    EdtNode base = EdtAdoptedForms.readBase(formFile);
    if (base != null) {
      dto.markBorrowed(read(base, model));
    }
    return dto;
  }

  /**
   * Читает содержимое формы из уже разобранной разметки.
   *
   * @param form корневой узел файла формы
   * @param model метамодель EDT
   */
  public static FormContentDto read(EdtNode form, EdtModel model) {
    FormContentDto dto = new FormContentDto();
    dto.title = EdtPropertyValues.localized(form, "title");
    dto.nestedProperties = FormNestedProperty.read(form, true);
    dto.properties = properties(form, FormItemPropertyDictionary.FORM_KIND, dto.structuredProperties);
    dto.properties.put("Customizable", Boolean.toString(Boolean.parseBoolean(form.property("allowFormCustomize"))));
    for (EdtNode command : form.list("excludedCommands")) {
      if (!command.value().isBlank()) {
        dto.excludedCommands.add(command.value());
      }
    }
    dto.items = items(form, model);
    dto.attributes = attributes(form, model);
    dto.commands = commands(form);
    dto.parameters = parameters(form, model);
    dto.events = events(form);
    dto.commandInterface = FormCommandInterface.readEdt(form);
    return dto;
  }

  /**
   * Свойства, записанные простым значением, под именами конфигуратора.
   *
   * Свойств, которых у конфигуратора нет, панель не показывает, поэтому и
   * читать их незачем.
   */
  private static java.util.Map<String, String> properties(EdtNode node, String kind,
      java.util.Map<String, FormStructuredProperty> structured) {
    java.util.Map<String, String> properties = new java.util.LinkedHashMap<>();
    collectProperties(node, kind, properties, structured);
    // Свойства вида элемента лежат в его описании, а конфигуратор пишет их вровень с остальными
    for (EdtNode info : node.list(EXT_INFO)) {
      collectProperties(info, kind, properties, structured);
      // В 1C:EDT выключенный флаг у таблицы динамического списка не записывается.
      if ((TYPE_PREFIX + "DynamicListTableExtInfo").equals(info.attributes().get("xsi:type"))) {
        properties.putIfAbsent("AllowGettingCurrentRowURL", "false");
        properties.put("ChangeRowSet", Boolean.toString(Boolean.parseBoolean(node.property("changeRowSet"))));
      }
    }
    return properties;
  }

  private static void collectProperties(EdtNode node, String kind, java.util.Map<String, String> properties,
      java.util.Map<String, FormStructuredProperty> structured) {
    for (EdtNode child : node.children()) {
      FormItemPropertyDto designer = EdtFormPropertyNames.property(kind, child.kind());
      if (designer == null) {
        continue;
      }
      if (FormStructuredProperty.supportedKind(designer.kind)) {
        FormStructuredProperty value = EdtFormAppearance.read(child);
        if (value == null && "picture".equals(designer.kind)) {
          value = FormStructuredProperty.picture(null);
        }
        if (value != null) {
          structured.putIfAbsent(designer.name, value);
        }
      } else if (isAuxiliaryDataPath(child)) {
        properties.putIfAbsent(designer.name, segments(child));
      } else if (!child.property("key").isEmpty()) {
        // Палитра читает значения из properties, в том числе переводы заголовков и подсказок.
        String localized = EdtPropertyValues.localized(node, child.kind());
        if (!localized.isEmpty()) {
          properties.putIfAbsent(designer.name, localized);
        }
      } else if (child.children().isEmpty() && !child.value().isEmpty()) {
        properties.putIfAbsent(designer.name, EdtFormPropertyNames.value(designer, child.value()));
      }
    }
  }

  /** Описание вида элемента: свойства, которые есть только у поля ввода, группы, украшения. */
  static final String EXT_INFO = "extInfo";

  /**
   * Служебные элементы, которые лежат своими узлами.
   *
   * Подсказка, контекстное меню и командная панель - такие же элементы формы,
   * как поля и группы: конфигуратор перечисляет их вместе с остальными.
   */
  static final List<String> ITEM_NODES = List.of(
      "items",
      "autoCommandBar",
      "commandBar",
      "extendedTooltip",
      "contextMenu",
      "searchStringAddition",
      "viewStatusAddition",
      "searchControlAddition",
      "selectedItemsActionsPanel",
      "rowActionsPanel");

  /** Элементы формы вместе с вложенными. */
  private static List<FormItemDto> items(EdtNode owner, EdtModel model) {
    List<FormItemDto> items = new ArrayList<>();
    for (String node : ITEM_NODES) {
      for (EdtNode child : owner.list(node)) {
        items.add(item(child, node, model));
      }
    }
    return items;
  }

  /** Один элемент формы. */
  private static FormItemDto item(EdtNode node, String container, EdtModel model) {
    FormItemDto item = new FormItemDto();
    item.type = kindOf(node, container, model);
    item.attached = !"items".equals(container);
    item.name = node.name();
    if ("Table".equals(item.type) || "SpreadsheetDocumentField".equals(item.type)) {
      for (EdtNode command : node.list("excludedCommands")) {
        if (!command.value().isBlank()) {
          item.excludedCommands.add(command.value());
        }
      }
    }
    item.id = node.property("id");
    item.title = EdtPropertyValues.localized(node, "title");
    item.dataPath = dataPath(node);
    if (FormItemKind.additionType(item.type) != null) {
      item.additionSource = node.property("source");
    }
    item.nestedProperties = FormNestedProperty.read(node, true);
    item.properties = properties(node, item.type, item.structuredProperties);
    item.group = item.properties.get("Group");
    item.showTitle = item.properties.get("ShowTitle");
    item.titleLocation = item.properties.get("TitleLocation");
    item.representation = item.properties.get("Representation");
    item.choicePresentation = node.list(EXT_INFO).stream()
        .flatMap(info -> info.list("choiceList").stream())
        .findFirst()
        .map(choice -> EdtPropertyValues.localized(choice, "presentation"))
        .filter(label -> !label.isEmpty())
        .orElse(null);
    item.visible = flag(node, "visible");
    // В пустом userVisible значение common по умолчанию равно false.
    item.userVisible = node.list("userVisible").stream().findFirst()
        .map(value -> Boolean.valueOf(value.property("common"))).orElse(null);
    item.enabled = flag(node, "enabled");
    item.readOnly = flag(node, "readOnly");
    item.width = item.properties.get("Width");
    item.height = item.properties.get("Height");
    item.horizontalStretch = item.properties.get("HorizontalStretch");
    item.verticalStretch = item.properties.get("VerticalStretch");
    item.events = events(node);
    item.items = items(node, model);
    return item;
  }

  /** Путь к данным: у EDT он записан сегментами во вложенном узле, конфигуратор пишет его строкой. */
  static boolean isAuxiliaryDataPath(EdtNode node) {
    return node.kind().endsWith("DataPath") && (TYPE_PREFIX + "DataPath").equals(node.attributes().get("xsi:type"))
        && node.children().stream().allMatch(child -> "segments".equals(child.kind()) && child.children().isEmpty());
  }

  static String segments(EdtNode node) {
    return String.join(".", node.list("segments").stream().map(EdtNode::value).toList());
  }

  private static String dataPath(EdtNode node) {
    for (EdtNode path : node.list("dataPath")) {
      if (!path.list("segments").isEmpty()) {
        return segments(path);
      }
    }
    return node.property("dataPath");
  }

  /**
   * Вид элемента формы.
   *
   * У поля он записан вместе с видом поля: {@code form:FormField} и
   * {@code InputField} рядом. Панель показывает вид поля, если он есть.
   */
  static String kindOf(EdtNode node, String container, EdtModel model) {
    // Прикреплённые элементы конфигуратор зовёт по узлу: контекстное меню, подсказка
    if (!container.equals("items")) {
      return EdtFormPropertyNames.capitalize(container);
    }
    String xsi = node.attributes().getOrDefault("xsi:type", "");
    String kind = xsi.startsWith(TYPE_PREFIX) ? xsi.substring(TYPE_PREFIX.length()) : xsi;
    if (EdtFormPropertyNames.knownKind(kind)) {
      return kind;
    }
    // У поля, группы, украшения и дополнения свой вид записан свойством, а
    // незаписанный вид схема подразумевает первым
    String type = node.property(KIND_PROPERTY);
    if (type.isEmpty()) {
      type = defaultKind(kind, model);
    }
    return kind.equals(DECORATION) ? type + DECORATION : type;
  }

  /** Вид элемента, который схема подразумевает без записи. */
  private static String defaultKind(String kind, EdtModel model) {
    EClass eClass = model.packageOf(FORM_NAMESPACE) == null
        ? null
        : model.packageOf(FORM_NAMESPACE).getEClassifier(kind) instanceof EClass found ? found : null;
    EStructuralFeature feature = eClass == null ? null : eClass.getEStructuralFeature(KIND_PROPERTY);
    Object fallback = feature instanceof EAttribute attribute ? attribute.getDefaultValue() : null;
    return fallback instanceof EEnumLiteral literal ? literal.getLiteral() : kind;
  }

  /** Логическое свойство: у формы они записаны словами. */
  private static Boolean flag(EdtNode node, String name) {
    String value = node.property(name);
    return value.isEmpty() ? null : Boolean.valueOf(value);
  }

  /** Реквизиты формы. */
  private static List<FormAttributeDto> attributes(EdtNode form, EdtModel model) {
    List<FormAttributeDto> attributes = new ArrayList<>();
    for (EdtNode node : form.list("attributes")) {
      FormAttributeDto attribute = new FormAttributeDto();
      attribute.name = node.name();
      attribute.required = "ShowError".equals(node.property("fillChecking"));
      attribute.type = type(node, model);
      attribute.title = title(node);
      // Колонки реквизита-таблицы лежат у него самого, как у конфигуратора
      for (EdtNode column : node.list("columns")) {
        FormAttributeDto dto = new FormAttributeDto();
        dto.name = column.name();
        dto.required = "ShowError".equals(column.property("fillChecking"));
        dto.title = title(column);
        dto.type = type(column, model);
        attribute.columns.add(dto);
      }
      attribute.main = Boolean.parseBoolean(node.property("main"));
      attribute.savedData = Boolean.parseBoolean(node.property("savedData"));
      if (FormDynamicListDto.in(attribute.type)) {
        attribute.dynamicList = node.list("extInfo").stream()
            .filter(info -> info.attributes().getOrDefault("xsi:type", "").endsWith(":DynamicListExtInfo"))
            .findFirst()
            .map(info -> FormDynamicListDto.read(info.property("mainTable"),
                flag(info, "customQuery"), info.property("queryText"), Boolean.TRUE.equals(flag(info, "dynamicDataRead"))))
            .orElseGet(FormDynamicListDto::defaults);
        attribute.mainTable = attribute.dynamicList.mainTable();
      }
      attributes.add(attribute);
    }
    return attributes;
  }

  /** Команды формы. */
  private static List<FormCommandDto> commands(EdtNode form) {
    List<FormCommandDto> commands = new ArrayList<>();
    for (EdtNode node : form.list("formCommands")) {
      FormCommandDto command = new FormCommandDto();
      command.name = node.name();
      command.title = EdtPropertyValues.localized(node, "title");
      command.toolTip = EdtPropertyValues.localized(node, "toolTip");
      command.picture = node.list("picture").stream().findFirst().map(EdtFormAppearance::read).orElse(null);
      command.action = action(node);
      commands.add(command);
    }
    return commands;
  }

  /** Параметры формы. */
  private static List<FormParameterDto> parameters(EdtNode form, EdtModel model) {
    List<FormParameterDto> parameters = new ArrayList<>();
    for (EdtNode node : form.list("parameters")) {
      FormParameterDto parameter = new FormParameterDto();
      parameter.name = node.name();
      parameter.type = type(node, model);
      parameter.key = Boolean.parseBoolean(node.property("keyParameter"));
      parameters.add(parameter);
    }
    return parameters;
  }

  /**
   * Обработчики событий.
   *
   * У формы и у её элементов они записаны одинаково: имя события и имя
   * процедуры модуля.
   */
  private static List<FormEventDto> events(EdtNode owner) {
    List<FormEventDto> events = new ArrayList<>();
    // События своего вида элемента (выбор у поля ввода, запись у формы объекта) лежат в описании вида
    List<EdtNode> handlers = new ArrayList<>(owner.list("handlers"));
    owner.list(EXT_INFO).forEach(info -> handlers.addAll(info.list("handlers")));
    for (EdtNode node : handlers) {
      FormEventDto event = new FormEventDto();
      event.name = node.property("event");
      event.handler = node.property("name");
      String callType = node.property("callType");
      if (callType.isEmpty()) {
        String type = node.attributes().getOrDefault("xsi:type", "").replaceFirst("^.*:", "");
        event.callType = "EventHandlerExtension".equals(type) ? "Before" : null;
      } else {
        event.callType = callType;
      }
      events.add(event);
    }
    return events;
  }

  /** Заголовок записи; незаписанный - {@code null}, как у чтения конфигуратора. */
  private static String title(EdtNode node) {
    String title = EdtPropertyValues.localized(node, "title");
    return title == null || title.isEmpty() ? null : title;
  }

  /** Процедура команды: у EDT она записана обработчиком внутри действия. */
  private static String action(EdtNode command) {
    for (EdtNode action : command.list("action")) {
      for (EdtNode handler : action.list("handler")) {
        return handler.property("name");
      }
    }
    return command.property("action");
  }

  /**
   * Тип значения в записи контракта.
   *
   * У реквизита формы тип назван {@code valueType}, у остальных узлов -
   * {@code type}.
   */
  private static MdTypeDescriptionDto type(EdtNode node, EdtModel model) {
    String feature = node.list("valueType").isEmpty() ? "type" : "valueType";
    return EdtTypeDescription.read(node, feature, model);
  }
}
