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

import static io.github.yellowhammer.edt.EdtXmlText.escape;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamException;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import io.github.yellowhammer.designerxml.cf.CatalogNameConstraints;
import io.github.yellowhammer.designerxml.cf.ConfigurationLanguage;
import io.github.yellowhammer.designerxml.cf.FormAttributeDto;
import io.github.yellowhammer.designerxml.cf.FormCompositionEdit;
import io.github.yellowhammer.designerxml.cf.FormContentDto;
import io.github.yellowhammer.designerxml.cf.FormDynamicListDto;
import io.github.yellowhammer.designerxml.cf.FormCommandInterface;
import io.github.yellowhammer.designerxml.cf.FormEventDto;
import io.github.yellowhammer.designerxml.cf.FormItemDto;
import io.github.yellowhammer.designerxml.cf.FormStructuredProperty;
import io.github.yellowhammer.designerxml.cf.MdTypeDescriptionDto;
import io.github.yellowhammer.designerxml.staging.WriteSession;
import io.github.yellowhammer.edt.EdtObjectRegions.Region;

/**
 * Правка состава управляемой формы 1С:EDT: реквизиты с колонками, команды, параметры и обработчики
 * событий. Контракт тот же, что у формы конфигуратора ({@code FormCompositionEdit}): те же описания,
 * номера и отказы.
 *
 * <p>Правится текст {@code Form.form}, а при переименовании реквизита и
 * {@code ConditionalAppearance.dcssca} рядом с ним. Записи пишутся так, как их пишет 1С:EDT для
 * того же описания: шаблоны сверены с парами форм ssl31 и ssl31-edt. Обработчик события своего
 * вида элемента (выбор у поля ввода, запись у формы объекта) EDT держит в описании вида
 * {@code extInfo}, общий - у самого элемента; куда какое событие ложится, взято из ssl31-edt.
 */
public final class EdtFormCompositionEdit {

  private static final String FORM = "http://g5.1c.ru/v8/dt/form";
  private static final String INDENT = "  ";
  private static final String CONDITIONAL_APPEARANCE = "ConditionalAppearance.dcssca";
  private static final String EXT_INFO = "extInfo";
  private static final Pattern NAME = Pattern.compile("<name>([^<]*)</name>");
  private static final Pattern ID = Pattern.compile("<id>(-?\\d+)</id>");
  /** Ссылки на реквизит путём к данным: сегменты пути и узлы формы отчёта. */
  private static final Pattern PATH_REFERENCE = Pattern.compile(
      "<(segments|reportResult|detailsInformation|currentVariantPresentationField)>([^<]*)</\\1>");
  private static final Pattern APPEARANCE_FIELD = Pattern.compile(
      "<(left|right) xsi:type=\"dcscor:Field\">([^<]*)</\\1>");
  private static final Pattern COMMAND_REFERENCE = Pattern.compile(
      "<(commandName|command)>Form\\.Command\\.([^<]*)</\\1>");
  private static final Pattern EVENT_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9]*");
  private static final Pattern HANDLER_NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_]*");

  /** События формы, которые EDT пишет в её корне. */
  private static final Set<String> FORM_EVENTS = Set.of(
      "BeforeClose", "BeforeLoadDataFromSettingsAtServer", "ChoiceProcessing", "ExternalEvent",
      "FillCheckProcessingAtServer", "NavigationProcessing", "NotificationProcessing", "OnClose", "OnCreateAtServer",
      "OnLoadDataFromSettingsAtServer", "OnMainServerAvailabilityChange", "OnOpen", "OnReopen",
      "OnSaveDataInSettingsAtServer", "URLGetProcessing", "URLProcessing");
  /** События формы объекта и отчёта: EDT пишет их в описание вида формы. */
  private static final Set<String> FORM_EXT_EVENTS = Set.of(
      "AfterWrite", "AfterWriteAtServer", "BeforeLoadUserSettingsAtServer", "BeforeLoadVariantAtServer",
      "BeforeWrite", "BeforeWriteAtServer", "OnLoadUserSettingsAtServer", "OnLoadVariantAtServer", "OnReadAtServer",
      "OnSaveUserSettingsAtServer", "OnSaveVariantAtServer", "OnUpdateUserSettingSetAtServer", "OnWriteAtServer");
  /** События элемента, которые EDT пишет у самого элемента. */
  private static final Map<String, Set<String>> ITEM_EVENTS = Map.of(
      "Table", Set.of("AfterDeleteRow", "BeforeAddRow", "BeforeCollapse", "BeforeDeleteRow", "BeforeEditEnd",
          "BeforeExpand", "BeforeRowChange", "ChoiceProcessing", "Drag", "DragCheck", "DragEnd", "DragStart",
          "NewWriteProcessing", "OnActivateCell", "OnActivateField", "OnActivateRow", "OnChange", "OnEditEnd",
          "OnStartEdit", "Selection", "ValueChoice"));
  /** События своего вида элемента: EDT пишет их в описание вида. */
  private static final Map<String, Set<String>> EXT_EVENTS = Map.ofEntries(
      Map.entry("InputField", Set.of("AutoComplete", "ChoiceProcessing", "Clearing", "Creating", "EditTextChange",
          "Opening", "StartChoice", "StartListChoice", "TextEditEnd", "Tuning")),
      Map.entry("LabelField", Set.of("Click", "URLProcessing")),
      Map.entry("PictureField", Set.of("Click")),
      Map.entry("CalendarField", Set.of("OnPeriodOutput", "Selection")),
      Map.entry("GraphicalSchemaField", Set.of("Selection")),
      Map.entry("HTMLDocumentField", Set.of("DocumentComplete", "OnClick")),
      Map.entry("SpreadSheetDocumentField", Set.of("AdditionalDetailProcessing", "BeforeWrite", "DetailProcessing",
          "Drag", "DragCheck", "OnActivate", "OnChangeAreaContent", "Selection")),
      Map.entry("LabelDecoration", Set.of("Click", "URLProcessing")),
      Map.entry("PictureDecoration", Set.of("Click")),
      Map.entry("ExtendedTooltip", Set.of("URLProcessing")),
      Map.entry("Pages", Set.of("OnCurrentPageChange")),
      Map.entry("Table", Set.of("OnGetDataAtServer")));
  /** Поля: изменение значения EDT у всех пишет у самого элемента. */
  private static final Set<String> FIELDS = Set.of(
      "InputField", "LabelField", "CheckBoxField", "RadioButtonField", "PictureField", "CalendarField",
      "SpreadSheetDocumentField", "TextDocumentField", "FormattedDocumentField", "HTMLDocumentField",
      "TrackBarField", "ProgressBarField", "ChartField", "GraphicalSchemaField", "DendrogramField",
      "GanttChartField", "PeriodField", "PlannerField", "GeographicalSchemaField", "PDFDocumentField");

  private EdtFormCompositionEdit() {
  }

  // ---------- описания ----------

  /** Описание реквизита или колонки. */
  static final class AttributeDef {
    String name;
    MdTypeDescriptionDto type;
    String title;
    Boolean savedData;
    Boolean main;
    List<AttributeDef> columns;
    FormDynamicListDto dynamicList;
  }

  /** Описание команды. */
  static final class CommandDef {
    String name;
    String title;
    String toolTip;
    String picture;
    String action;
  }

  /** Описание параметра. */
  static final class ParameterDef {
    String name;
    MdTypeDescriptionDto type;
    Boolean key;
  }

  private static <T> T parse(String json, Class<T> type) {
    try {
      T parsed = new Gson().fromJson(required(json, "payloadJson"), type);
      if (parsed == null) {
        throw new IllegalArgumentException("Пустое описание в payloadJson.");
      }
      return parsed;
    } catch (JsonParseException error) {
      throw new IllegalArgumentException("Некорректное описание в payloadJson: " + error.getMessage(), error);
    }
  }

  // ---------- реквизиты ----------

  /** Добавляет реквизит или колонку ({@code Реквизит.Колонка}); ответ - номер новой записи. */
  public static String addAttribute(Path formFile, EdtModel model, String definitionJson) throws IOException {
    AttributeDef def = parse(definitionJson, AttributeDef.class);
    String path = required(def.name, "name").trim();
    checkAttributeType(def.type, path);
    if (def.dynamicList != null && !FormDynamicListDto.in(def.type)) {
      throw new IllegalArgumentException("Настройка источника есть только у динамического списка.");
    }
    if (FormDynamicListDto.in(def.type)) {
      def.dynamicList = FormDynamicListDto.defaults().update(def.dynamicList);
    }
    String[] created = new String[1];
    editAttribute(formFile, model, form -> {
      int dot = path.indexOf('.');
      if (dot < 0) {
        CatalogNameConstraints.check(path);
        if (entry(form.attributes, path) != null) {
          throw new IllegalArgumentException("У формы уже есть реквизит " + path + ".");
        }
        created[0] = nextEntryId(formFile, "attributes", form.attributes);
        def.name = path;
        if (def.dynamicList != null) {
          form.dynamicListFiles = new EdtFormDynamicListFiles.Change(null, path);
        }
        String block = attributeXml(form, def, created[0], INDENT);
        return List.of(insertRoot(form, form.attributes, "attributes", block));
      }
      Entry owner = requireEntry(form.attributes, path.substring(0, dot), "реквизита");
      def.name = path.substring(dot + 1);
      CatalogNameConstraints.check(def.name);
      if (!tableType(form.xml.substring(owner.start, owner.end))) {
        throw new IllegalArgumentException("Колонки бывают у реквизита типа таблица или дерево значений, а "
            + owner.name + " - не таблица.");
      }
      if (entry(owner.columns, def.name) != null) {
        throw new IllegalArgumentException("У реквизита " + owner.name + " уже есть колонка " + def.name + ".");
      }
      created[0] = String.valueOf(maxId(owner.columns) + 1);
      String indent = INDENT + INDENT;
      String block = columnXml(form, def, created[0], indent);
      int at;
      if (!owner.columns.isEmpty()) {
        at = lineEnd(form.xml, owner.columns.get(owner.columns.size() - 1).end);
      } else {
        at = EdtFormItemPropertyEdit.insertionPoint(form.xml, new Region(owner.start, owner.end),
            classOf(form, "FormAttribute"), "columns");
      }
      return List.of(new Edit(at, at, indent + block + form.eol));
    }, updated -> {
      requireAttribute(updated, path, true);
      requireDynamicList(updated, path, def.dynamicList);
    });
    return created[0];
  }

  /** Удаляет реквизит или колонку; реквизит, на путь которого ссылается форма, не удаляется. */
  public static void deleteAttribute(Path formFile, EdtModel model, String name) throws IOException {
    String path = required(name, "name").trim();
    editAttribute(formFile, model, form -> {
      Entry entry = entryByPath(form, path);
      ensureOwnEntry(formFile, "attributes", entry);
      for (Reference reference : form.pathReferences()) {
        boolean inside = reference.inForm && reference.start >= entry.start && reference.start < entry.end;
        if (!inside && covers(path, reference.value)) {
          throw new IllegalArgumentException("На реквизит " + path + " ссылается форма (" + reference.kind + ": "
              + reference.value + "): сначала уберите ссылку.");
        }
      }
      if (form.dynamicList(path) != null) {
        form.dynamicListFiles = new EdtFormDynamicListFiles.Change(path, null);
      }
      return List.of(removal(form.xml, entry.start, entry.end));
    }, updated -> requireAttribute(updated, path, false));
  }

  /** Переименовывает реквизит или колонку; пути к данным формы и её условного оформления переходят. */
  public static void renameAttribute(Path formFile, EdtModel model, String oldName, String newName)
      throws IOException {
    String path = required(oldName, "oldName").trim();
    String name = required(newName, "newName").trim();
    CatalogNameConstraints.check(name);
    String[] renamed = new String[1];
    editAttribute(formFile, model, form -> {
      Entry entry = entryByPath(form, path);
      if (entry.name.equals(name)) {
        return List.of();
      }
      ensureOwnEntry(formFile, "attributes", entry);
      List<Entry> siblings = entry.owner == null ? form.attributes : entry.owner.columns;
      if (entry(siblings, name) != null) {
        throw new IllegalArgumentException("Имя " + name + " уже занято.");
      }
      String newPath = entry.owner == null ? name : entry.owner.name + "." + name;
      renamed[0] = newPath;
      List<Edit> out = new ArrayList<>();
      out.add(nameNode(form.xml, entry, name));
      for (Reference reference : form.pathReferences()) {
        if (covers(path, reference.value)) {
          out.add(new Edit(reference.start, reference.end, escape(newPath + reference.value.substring(path.length())),
              reference.inForm));
        }
      }
      if (form.dynamicList(path) != null) {
        form.dynamicListFiles = new EdtFormDynamicListFiles.Change(path, newPath);
      }
      return out;
    }, updated -> {
      requireAttribute(updated, renamed[0], true);
      requireAttribute(updated, path, false);
    });
  }

  /** Меняет заголовок и тип реквизита или колонки. */
  public static void setAttribute(Path formFile, EdtModel model, String name, String definitionJson)
      throws IOException {
    String path = required(name, "name").trim();
    AttributeDef def = parse(definitionJson, AttributeDef.class);
    if (def.type != null) {
      checkAttributeType(def.type, path);
    }
    FormDynamicListDto[] dynamicList = new FormDynamicListDto[1];
    editAttribute(formFile, model, form -> {
      Entry entry = entryByPath(form, path);
      String indent = indent(form.xml, entry.start) + INDENT;
      List<Edit> out = new ArrayList<>();
      EClass eClass = classOf(form, entry.owner == null ? "FormAttribute" : "FormAttributeColumn");
      if (def.title != null) {
        out.add(feature(form, entry, eClass, "title", titleXml(form, "title", def.title, indent), indent));
      }
      if (def.type != null) {
        if (!entry.columns.isEmpty() && !tableType(def.type)) {
          throw new IllegalArgumentException("У реквизита " + path + " есть колонки: тип остаётся таблицей или деревом.");
        }
        out.add(feature(form, entry, eClass, "valueType", typeXml(form, def.type, indent), indent));
      }
      if (def.main != null || def.savedData != null) {
        if (entry.owner != null) {
          throw new IllegalArgumentException("У колонки нет этих свойств реквизита.");
        }
        attributeFlag(form, entry, eClass, "savedData", def.savedData, indent, out);
        attributeFlag(form, entry, eClass, "main", def.main, indent, out);
        if (Boolean.TRUE.equals(def.main)) {
          for (Entry other : form.attributes) {
            if (other != entry) {
              attributeFlag(form, other, eClass, "main", false, indent, out);
            }
          }
        }
      } else if (out.isEmpty() && def.dynamicList == null) {
        throw new IllegalArgumentException("В описании нет изменяемых свойств реквизита.");
      }
      if (def.type != null || def.dynamicList != null) {
        FormDynamicListDto existing = form.dynamicList(path);
        if (def.type != null && (existing != null) != FormDynamicListDto.in(def.type)
            && form.pathReferences().stream().anyMatch(reference ->
                (!reference.inForm || reference.start < entry.start || reference.start >= entry.end)
                    && covers(path, reference.value))) {
          throw new IllegalArgumentException("Сначала отвяжите элементы формы от реквизита " + path + ".");
        }
        dynamicList[0] = editDynamicList(form, entry, existing, def, eClass, indent, out);
        if (existing == null && dynamicList[0] != null) {
          form.dynamicListFiles = new EdtFormDynamicListFiles.Change(null, path);
        } else if (existing != null && dynamicList[0] == null) {
          form.dynamicListFiles = new EdtFormDynamicListFiles.Change(path, null);
        }
      }
      return out;
    }, updated -> {
      requireAttribute(updated, path, true);
      requireDynamicList(updated, path, dynamicList[0]);
    });
  }

  // ---------- команды ----------

  /** Добавляет команду; ответ - номер новой команды. */
  public static String addCommand(Path formFile, EdtModel model, String definitionJson) throws IOException {
    CommandDef def = parse(definitionJson, CommandDef.class);
    String name = required(def.name, "name").trim();
    CatalogNameConstraints.check(name);
    String action = def.action == null || def.action.isBlank() ? name : def.action.trim();
    checkHandler(action);
    EdtFormPlatform platform = EdtFormPlatform.ofForm(formFile);
    String[] created = new String[1];
    edit(formFile, model, form -> {
      if (entry(form.commands, name) != null) {
        throw new IllegalArgumentException("У формы уже есть команда " + name + ".");
      }
      created[0] = nextEntryId(formFile, "formCommands", form.commands);
      String in = INDENT + INDENT;
      String eol = form.eol;
      StringBuilder block = new StringBuilder("<formCommands>").append(eol);
      block.append(in).append("<name>").append(escape(name)).append("</name>").append(eol);
      if (def.title != null) {
        block.append(in).append(titleXml(form, "title", def.title, in)).append(eol);
      }
      block.append(in).append("<id>").append(created[0]).append("</id>").append(eol);
      if (def.toolTip != null) {
        block.append(in).append(titleXml(form, "toolTip", def.toolTip, in)).append(eol);
      }
      block.append(in).append("<use>").append(eol)
          .append(in).append(INDENT).append("<common>true</common>").append(eol)
          .append(in).append("</use>").append(eol);
      block.append(in).append(actionXml(form, action, in)).append(eol);
      block.append(in).append("<currentRowUse>Auto</currentRowUse>").append(eol);
      if (platform == EdtFormPlatform.V2_21) {
        block.append(in).append("<selectedRowsUse>Auto</selectedRowsUse>").append(eol);
      }
      block.append(INDENT).append("</formCommands>");
      return List.of(insertRoot(form, form.commands, "formCommands", block.toString()));
    }, updated -> requireCommand(updated, name, true));
    return created[0];
  }

  /** Удаляет команду; команду, которую вызывает кнопка или командный интерфейс, не удаляет. */
  public static void deleteCommand(Path formFile, EdtModel model, String name) throws IOException {
    String command = required(name, "name").trim();
    edit(formFile, model, form -> {
      Entry entry = requireEntry(form.commands, command, "команды");
      ensureOwnEntry(formFile, "formCommands", entry);
      for (Reference reference : form.commandReferences()) {
        if (reference.value.equals(command)) {
          throw new IllegalArgumentException("Команду " + command + " вызывает форма (" + reference.kind
              + "): сначала уберите кнопку.");
        }
      }
      return List.of(removal(form.xml, entry.start, entry.end));
    }, updated -> requireCommand(updated, command, false));
  }

  /** Переименовывает команду; кнопки и командный интерфейс переходят на новое имя. */
  public static void renameCommand(Path formFile, EdtModel model, String oldName, String newName) throws IOException {
    String old = required(oldName, "oldName").trim();
    String name = required(newName, "newName").trim();
    CatalogNameConstraints.check(name);
    edit(formFile, model, form -> {
      Entry entry = requireEntry(form.commands, old, "команды");
      if (old.equals(name)) {
        return List.of();
      }
      ensureOwnEntry(formFile, "formCommands", entry);
      if (entry(form.commands, name) != null) {
        throw new IllegalArgumentException("У формы уже есть команда " + name + ".");
      }
      List<Edit> out = new ArrayList<>();
      out.add(nameNode(form.xml, entry, name));
      for (Reference reference : form.commandReferences()) {
        if (reference.value.equals(old)) {
          out.add(new Edit(reference.start, reference.end, escape(name)));
        }
      }
      return out;
    }, updated -> {
      requireCommand(updated, name, true);
      requireCommand(updated, old, false);
    });
  }

  /** Меняет заданные свойства команды, сохраняя остальные. */
  public static void setCommand(Path formFile, EdtModel model, String name, String definitionJson) throws IOException {
    String command = required(name, "name").trim();
    CommandDef def = parse(definitionJson, CommandDef.class);
    String procedure = def.action == null ? null : def.action.trim();
    if (procedure != null && !procedure.isEmpty()) {
      checkHandler(procedure);
    }
    edit(formFile, model, form -> {
      Entry entry = requireEntry(form.commands, command, "команды");
      String indent = indent(form.xml, entry.start) + INDENT;
      EClass eClass = classOf(form, "FormCommand");
      List<Edit> out = new ArrayList<>();
      if (def.title != null) {
        out.add(feature(form, entry, eClass, "title", titleXml(form, "title", def.title, indent), indent));
      }
      if (def.toolTip != null) {
        out.add(feature(form, entry, eClass, "toolTip", titleXml(form, "toolTip", def.toolTip, indent), indent));
      }
      if (procedure != null) {
        Region current = child(form.xml, entry, "action");
        if (current != null && "FormExtensionCommandHandlerContainer".equals(xsiType(form.xml, current))) {
          throw new IllegalArgumentException("У команды есть обработчики расширения.");
        }
        if (!procedure.isEmpty()) {
          out.add(feature(form, entry, eClass, "action", actionXml(form, procedure, indent), indent));
        } else if (current != null) {
          out.add(removal(form.xml, current.start(), current.end()));
        }
      } else if (out.isEmpty() && def.picture == null) {
        throw new IllegalArgumentException("Не указаны свойства команды.");
      }
      if (def.picture != null) {
        Region picture = child(form.xml, entry, "picture");
        FormStructuredProperty value = def.picture.isEmpty() ? null : FormStructuredProperty.picture(def.picture)
            .validated("picture", FormStructuredProperty.PICTURE_VARIANTS, List.of());
        if (picture != null) {
          var current = form.content.commands.stream().filter(c -> command.equals(c.name)).findFirst().orElseThrow();
          Region ref = EdtFormAppearance.pictureReference(form.xml, picture, current.picture);
          if (value == null) {
            out.add(removal(form.xml, picture.start(), picture.end()));
          } else {
            out.add(new Edit(ref.start(), ref.end(), value.pictureReference()));
          }
        } else if (value != null) {
          out.add(feature(form, entry, eClass, "picture",
              EdtFormAppearance.element(form.xml, "picture", value, "picture", indent, form.eol), indent));
        }
      }
      return out;
    }, updated -> requireCommand(updated, command, true));
  }

  // ---------- параметры ----------

  /** Добавляет параметр формы. */
  public static void addParameter(Path formFile, EdtModel model, String definitionJson) throws IOException {
    ParameterDef def = parse(definitionJson, ParameterDef.class);
    String name = required(def.name, "name").trim();
    CatalogNameConstraints.check(name);
    checkType(def.type, name);
    edit(formFile, model, form -> {
      if (entry(form.parameters, name) != null) {
        throw new IllegalArgumentException("У формы уже есть параметр " + name + ".");
      }
      String in = INDENT + INDENT;
      String block = "<parameters>" + form.eol
          + in + "<name>" + escape(name) + "</name>" + form.eol
          + in + typeXml(form, def.type, in) + form.eol
          + (Boolean.TRUE.equals(def.key) ? in + "<keyParameter>true</keyParameter>" + form.eol : "")
          + INDENT + "</parameters>";
      return List.of(insertRoot(form, form.parameters, "parameters", block));
    }, updated -> requireParameter(updated, name, true));
  }

  /** Удаляет параметр формы. */
  public static void deleteParameter(Path formFile, EdtModel model, String name) throws IOException {
    String parameter = required(name, "name").trim();
    edit(formFile, model, form -> {
      Entry entry = requireEntry(form.parameters, parameter, "параметра");
      ensureOwnEntry(formFile, "parameters", entry);
      return List.of(removal(form.xml, entry.start, entry.end));
    }, updated -> requireParameter(updated, parameter, false));
  }

  /** Переименовывает параметр формы. */
  public static void renameParameter(Path formFile, EdtModel model, String oldName, String newName)
      throws IOException {
    String old = required(oldName, "oldName").trim();
    String name = required(newName, "newName").trim();
    CatalogNameConstraints.check(name);
    edit(formFile, model, form -> {
      Entry entry = requireEntry(form.parameters, old, "параметра");
      if (old.equals(name)) {
        return List.of();
      }
      ensureOwnEntry(formFile, "parameters", entry);
      if (entry(form.parameters, name) != null) {
        throw new IllegalArgumentException("У формы уже есть параметр " + name + ".");
      }
      return List.of(nameNode(form.xml, entry, name));
    }, updated -> {
      requireParameter(updated, name, true);
      requireParameter(updated, old, false);
    });
  }

  /** Меняет тип параметра и признак ключевого. */
  public static void setParameter(Path formFile, EdtModel model, String name, String definitionJson)
      throws IOException {
    String parameter = required(name, "name").trim();
    ParameterDef def = parse(definitionJson, ParameterDef.class);
    if (def.type != null) {
      checkType(def.type, parameter);
    }
    edit(formFile, model, form -> {
      Entry entry = requireEntry(form.parameters, parameter, "параметра");
      String indent = indent(form.xml, entry.start) + INDENT;
      EClass eClass = classOf(form, "FormParameter");
      List<Edit> out = new ArrayList<>();
      if (def.type != null) {
        out.add(feature(form, entry, eClass, "valueType", typeXml(form, def.type, indent), indent));
      }
      if (def.key != null) {
        Region key = child(form.xml, entry, "keyParameter");
        if (def.key) {
          if (key == null) {
            out.add(feature(form, entry, eClass, "keyParameter", "<keyParameter>true</keyParameter>", indent));
          }
        } else if (key != null) {
          out.add(removal(form.xml, key.start(), key.end()));
        }
      }
      return out;
    }, updated -> requireParameter(updated, parameter, true));
  }

  // ---------- события ----------

  /**
   * Назначает обработчик события формы или элемента либо снимает его.
   *
   * @param callType вид вызова уже записанного обработчика формы расширения
   */
  public static void setEvent(Path formFile, EdtModel model, String itemId, String event, String handler,
      String callType) throws IOException {
    String eventName = required(event, "event").trim();
    if (!EVENT_NAME.matcher(eventName).matches()) {
      throw new IllegalArgumentException("Имя события пишется латиницей, как у платформы: " + eventName);
    }
    String call = callType == null ? "" : callType.trim();
    String procedure = handler == null ? "" : handler.trim();
    if (!procedure.isEmpty() && !HANDLER_NAME.matcher(procedure).matches()) {
      throw new IllegalArgumentException("Имя процедуры модуля - идентификатор: " + procedure);
    }
    String[] updatedCall = { call };
    edit(formFile, model, form -> {
      boolean isForm = itemId == null || itemId.isBlank();
      EdtFormTree.Node node = isForm ? form.tree.form : form.tree.item(itemId.trim());
      if (node == null) {
        throw new IllegalArgumentException("В форме нет элемента с номером " + itemId + ".");
      }
      Region owner = new Region(node.start, node.end);
      Region extInfo = EdtObjectRegions.children(form.xml, owner).stream()
          .filter(c -> EXT_INFO.equals(c.name())).map(EdtObjectRegions.Child::region).findFirst().orElse(null);
      EventRegion existing = existingEvent(form.xml, owner, extInfo, eventName, call);
      if (existing != null) {
        Region current = existing.region;
        updatedCall[0] = existing.callType;
        if (procedure.isEmpty()) {
          return List.of(removal(form.xml, current.start(), current.end()));
        }
        Matcher name = NAME.matcher(form.xml).region(current.start(), current.end());
        if (!name.find()) {
          throw new IllegalStateException("У обработчика " + eventName + " нет процедуры в файле.");
        }
        return name.group(1).equals(escape(procedure))
            ? List.of()
            : List.of(new Edit(name.start(1), name.end(1), escape(procedure)));
      }
      if (procedure.isEmpty()) {
        return List.of();
      }
      if (!call.isEmpty()) {
        throw new IllegalArgumentException("Такой вид вызова нового обработчика в форме 1С:EDT не поддержан.");
      }
      String kind = isForm ? "Form" : form.type(node);
      boolean inExtInfo = extInfoEvent(kind, eventName);
      if (inExtInfo && extInfo == null && isForm) {
        throw new IllegalArgumentException("У формы этого вида нет события " + eventName + ".");
      }
      Region container = inExtInfo ? extInfo : owner;
      String indent = (container == null ? indent(form.xml, node.start) + INDENT
          : indent(form.xml, container.start())) + INDENT;
      String block = "<handlers>" + form.eol
          + indent + INDENT + "<event>" + eventName + "</event>" + form.eol
          + indent + INDENT + "<name>" + escape(procedure) + "</name>" + form.eol
          + indent + "</handlers>";
      Region lastHandler = eventRegions(form.xml, container).stream().reduce((previous, next) -> next).orElse(null);
      if (lastHandler != null) {
        int at = lineEnd(form.xml, lastHandler.end());
        return List.of(new Edit(at, at, indent + block + form.eol));
      }
      if (container == null) {
        // Описания вида ещё нет: оно встаёт в элемент вместе с обработчиком
        EClass extClass = EdtFormItemProperties.extInfo(form.formPackage, node.type.isEmpty() ? kind : node.type);
        if (extClass == null) {
          throw new IllegalArgumentException("У вида " + kind + " нет описания вида для события " + eventName + ".");
        }
        String outer = indent(form.xml, node.start) + INDENT;
        String info = "<extInfo xsi:type=\"form:" + extClass.getName() + "\">" + form.eol
            + outer + INDENT + block + form.eol + outer + "</extInfo>";
        int at = EdtFormItemPropertyEdit.insertionPoint(form.xml, owner, itemClass(form, node), EXT_INFO);
        return List.of(new Edit(at, at, outer + info + form.eol));
      }
      if (EdtObjectRegions.emptyTag(form.xml, container)) {
        String open = form.xml.substring(container.start(), container.end() - 2) + ">";
        String outer = indent(form.xml, container.start());
        return List.of(new Edit(container.start(), container.end(),
            open + form.eol + indent + block + form.eol + outer + "</" + EXT_INFO + ">"));
      }
      EClass containerClass = container == owner
          ? (isForm ? form.formClass : itemClass(form, node))
          : classOf(form, xsiType(form.xml, container));
      int at = EdtFormItemPropertyEdit.insertionPoint(form.xml, container, containerClass, "handlers");
      return List.of(new Edit(at, at, indent + block + form.eol));
    }, updated -> requireEvent(updated, itemId, eventName, updatedCall[0], procedure));
  }

  private record EventRegion(Region region, String callType) {
  }

  /** Записанные обработчики остаются в своём контейнере и сохраняют вид вызова. */
  private static EventRegion existingEvent(String xml, Region owner, Region extInfo, String name, String call)
      throws XMLStreamException {
    List<Region> handlers = new ArrayList<>(eventRegions(xml, owner));
    handlers.addAll(eventRegions(xml, extInfo));
    List<EventRegion> alternatives = new ArrayList<>();
    for (Region handler : handlers) {
      String value = xml.substring(handler.start(), handler.end());
      if (!value.contains("<event>" + name + "</event>")) {
        continue;
      }
      Matcher callType = Pattern.compile("<callType>([^<]*)</callType>").matcher(value);
      String type = callType.find() ? callType.group(1)
          : "EventHandlerExtension".equals(xsiType(xml, handler)) ? "Before" : "";
      EventRegion entry = new EventRegion(handler, type);
      if (call.equals(type)) {
        return entry;
      }
      alternatives.add(entry);
    }
    if (call.isEmpty() && alternatives.size() == 1) {
      return alternatives.getFirst();
    }
    if (call.isEmpty() && alternatives.size() > 1) {
      throw new IllegalArgumentException("У события " + name + " несколько обработчиков. Укажите вид вызова.");
    }
    return null;
  }

  private static List<Region> eventRegions(String xml, Region container) throws XMLStreamException {
    return container == null || EdtObjectRegions.emptyTag(xml, container) ? List.of()
        : EdtObjectRegions.children(xml, container).stream().filter(c -> "handlers".equals(c.name()))
            .map(EdtObjectRegions.Child::region).toList();
  }

  /** Где EDT держит обработчик: в описании вида или у самого элемента; неизвестное - отказ. */
  private static boolean extInfoEvent(String kind, String event) {
    kind = EdtFormPropertyNames.designerKind(kind);
    if ("Form".equals(kind)) {
      if (FORM_EVENTS.contains(event)) {
        return false;
      }
      if (FORM_EXT_EVENTS.contains(event)) {
        return true;
      }
    } else {
      if (EXT_EVENTS.getOrDefault(kind, Set.of()).contains(event)) {
        return true;
      }
      if (ITEM_EVENTS.getOrDefault(kind, Set.of()).contains(event)
          || "OnChange".equals(event) && FIELDS.contains(kind)) {
        return false;
      }
    }
    throw new IllegalArgumentException("Куда 1С:EDT пишет обработчик события " + event + " у вида " + kind
        + ", не известно: в ssl31-edt такого обработчика нет.");
  }

  /** Правит настройку командного интерфейса в исходном Form.form. */
  public static void editCommandInterface(Path form, EdtModel model, String payload) throws IOException {
    FormCommandInterface.Edit request = FormCommandInterface.parseEdit(payload);
    edit(form, model, current -> FormCommandInterface.patches(current.xml, true, request).stream()
        .map(p -> new Edit(p.start(), p.end(), p.text())).toList(),
        result -> FormCommandInterface.verify(result.commandInterface, request));
  }

  // ---------- общее ----------

  /** Правка участка файла формы или, с {@code inForm = false}, её условного оформления. */
  private record Edit(int start, int end, String text, boolean inForm) {
    Edit(int start, int end, String text) {
      this(start, end, text, true);
    }
  }

  private record Reference(String kind, String value, int start, int end, boolean inForm) {
  }

  /** Реквизит, колонка, команда или параметр: имя, номер, границы. */
  private static final class Entry {
    final String name;
    final String id;
    final int start;
    final int end;
    final Entry owner;
    final List<Entry> columns = new ArrayList<>();

    Entry(String name, String id, int start, int end, Entry owner) {
      this.name = name;
      this.id = id;
      this.start = start;
      this.end = end;
      this.owner = owner;
    }
  }

  /** Разобранная форма: текст, дерево элементов, состав и условное оформление. */
  private static final class Form {
    final String xml;
    final String appearance;
    final EdtFormTree tree;
    final EPackage formPackage;
    final EClass formClass;
    final EdtModel model;
    final FormContentDto content;
    EdtFormDynamicListFiles.Change dynamicListFiles;
    final String eol;
    final List<Entry> attributes = new ArrayList<>();
    final List<Entry> commands = new ArrayList<>();
    final List<Entry> parameters = new ArrayList<>();
    final Map<String, String> types = new java.util.HashMap<>();

    Form(String xml, String appearance, EdtModel model) throws IOException, XMLStreamException {
      this.xml = xml;
      this.appearance = appearance;
      this.model = model;
      this.tree = EdtFormTree.parse(xml);
      this.formPackage = model.packageOf(FORM);
      if (formPackage == null) {
        throw new IllegalStateException("В сборке нет метамодели формы EDT.");
      }
      this.formClass = formPackage.getEClassifier("Form") instanceof EClass found ? found : null;
      this.eol = xml.contains("\r\n") ? "\r\n" : "\n";
      for (EdtObjectRegions.Child child : EdtObjectRegions.children(xml, new Region(tree.form.start, tree.form.end))) {
        switch (child.name()) {
          case "attributes" -> {
            Entry attribute = entry(xml, child.region(), null);
            attributes.add(attribute);
            for (EdtObjectRegions.Child column : EdtObjectRegions.children(xml, child.region())) {
              if ("columns".equals(column.name())) {
                attribute.columns.add(entry(xml, column.region(), attribute));
              }
            }
          }
          case "formCommands" -> commands.add(entry(xml, child.region(), null));
          case "parameters" -> parameters.add(entry(xml, child.region(), null));
          default -> {
            // Остальные узлы корня состав формы не задают
          }
        }
      }
      this.content = EdtFormContent.read(EdtObjectReader.parse(xml), model);
      collectTypes(content.items);
    }

    FormDynamicListDto dynamicList(String path) {
      return content.attributes.stream().filter(attribute -> path.equals(attribute.name))
          .findFirst().map(attribute -> attribute.dynamicList).orElse(null);
    }

    private static Entry entry(String xml, Region region, Entry owner) {
      Matcher name = NAME.matcher(xml).region(region.start(), region.end());
      Matcher id = ID.matcher(xml).region(region.start(), region.end());
      return new Entry(name.find() ? unescape(name.group(1)) : "", id.find() ? id.group(1) : null,
          region.start(), region.end(), owner);
    }

    private void collectTypes(List<FormItemDto> items) {
      for (FormItemDto item : items) {
        if (item.id != null) {
          types.put(item.id, item.type);
        }
        collectTypes(item.items);
      }
    }

    /** Вид элемента в записи конфигуратора. */
    String type(EdtFormTree.Node node) {
      return types.getOrDefault(node.id, node.type);
    }

    List<Reference> pathReferences() {
      List<Reference> out = new ArrayList<>();
      Matcher m = PATH_REFERENCE.matcher(xml);
      while (m.find()) {
        out.add(new Reference(m.group(1), m.group(2).trim(), m.start(2), m.end(2), true));
      }
      if (appearance != null) {
        Matcher field = APPEARANCE_FIELD.matcher(appearance);
        while (field.find()) {
          out.add(new Reference("условное оформление", field.group(2).trim(), field.start(2), field.end(2), false));
        }
      }
      return out;
    }

    List<Reference> commandReferences() {
      List<Reference> out = new ArrayList<>();
      Matcher m = COMMAND_REFERENCE.matcher(xml);
      while (m.find()) {
        out.add(new Reference(m.group(1), m.group(2).trim(), m.start(2), m.end(2), true));
      }
      return out;
    }
  }

  @FunctionalInterface
  private interface Change {
    List<Edit> edits(Form form) throws IOException, XMLStreamException;
  }

  @FunctionalInterface
  private interface Check {
    void verify(FormContentDto updated);
  }

  private static void editAttribute(Path formFile, EdtModel model, Change change, Check check) throws IOException {
    if (formFile.getFileSystem() != FileSystems.getDefault()) {
      edit(formFile, model, change, check);
      return;
    }
    // Вне CLI реквизит и его внешний файл настроек тоже публикуются одной правкой.
    try (WriteSession session = WriteSession.open()) {
      edit(session.path(formFile), model, change, check);
      session.publish();
    }
  }

  private static void edit(Path formFile, EdtModel model, Change change, Check check) throws IOException {
    EdtFormItemStructureEdit.ensureEditable(formFile);
    try {
      ConfigurationLanguage.with(formFile, () -> {
        String xml = Files.readString(formFile, StandardCharsets.UTF_8);
        Path appearanceFile = formFile.resolveSibling(CONDITIONAL_APPEARANCE);
        String appearance = Files.isRegularFile(appearanceFile)
            ? Files.readString(appearanceFile, StandardCharsets.UTF_8)
            : null;
        List<Edit> edits;
        Form form;
        try {
          form = new Form(xml, appearance, model);
          edits = change.edits(form);
        } catch (XMLStreamException error) {
          throw new IOException("Не удалось разобрать форму: " + formFile, error);
        }
        if (edits.isEmpty()) {
          return null;
        }
        String updated = withXsiPrefix(patched(xml, edits.stream().filter(Edit::inForm).toList()));
        String updatedAppearance = appearance == null
            ? null
            : patched(appearance, edits.stream().filter(e -> !e.inForm()).toList());
        EdtFormTree.parse(updated);
        check.verify(EdtFormContent.read(EdtObjectReader.parse(updated), model));
        if (form.dynamicListFiles != null) {
          form.dynamicListFiles.apply(formFile);
        }
        Files.writeString(formFile, updated, StandardCharsets.UTF_8);
        if (updatedAppearance != null && !updatedAppearance.equals(appearance)) {
          Files.writeString(appearanceFile, updatedAppearance, StandardCharsets.UTF_8);
        }
        return null;
      });
    } catch (jakarta.xml.bind.JAXBException error) {
      throw new IOException(error);
    }
  }

  /** Корню формы нужен префикс {@code xsi}, если правка его использует: новая форма EDT пишется без него. */
  private static String withXsiPrefix(String xml) {
    int root = xml.indexOf("<form:Form");
    int close = root < 0 ? -1 : xml.indexOf('>', root);
    if (root < 0 || close < 0 || xml.substring(root, close).contains("xmlns:xsi=") || !xml.contains("xsi:type=")) {
      return xml;
    }
    int at = root + "<form:Form".length();
    return xml.substring(0, at) + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"" + xml.substring(at);
  }

  // ---------- записи ----------

  private static String nextEntryId(Path formFile, String feature, List<Entry> current) throws IOException {
    EdtObjectReader.EdtNode base = EdtAdoptedForms.readBase(formFile);
    Integer baseMax = base == null ? null : base.list(feature).stream()
      .filter(node -> !node.property("id").isEmpty())
      .mapToInt(node -> entryId(node.property("name"), node.property("id"))).max().orElse(0);
    return FormCompositionEdit.nextEntryId(maxId(current), baseMax);
  }

  private static void ensureOwnEntry(Path formFile, String feature, Entry entry) throws IOException {
    EdtObjectReader.EdtNode base = EdtAdoptedForms.readBase(formFile);
    if (base == null) {
      return;
    }
    List<EdtObjectReader.EdtNode> candidates = base.list(feature);
    if (entry.owner != null) {
      candidates = candidates.stream().filter(owner -> EdtAdoptedForms.sameEntry(owner, entry.owner.id, entry.owner.name))
          .flatMap(owner -> owner.list("columns").stream()).toList();
    }
    EdtAdoptedForms.ensureOwnEntry(candidates, entry.id, entry.name);
  }

  private static Entry entry(List<Entry> entries, String name) {
    return entries.stream().filter(e -> name.equals(e.name)).findFirst().orElse(null);
  }

  private static Entry requireEntry(List<Entry> entries, String name, String what) {
    Entry entry = entry(entries, name);
    if (entry == null) {
      throw new IllegalArgumentException("У формы нет " + what + " " + name + ".");
    }
    return entry;
  }

  private static Entry entryByPath(Form form, String path) {
    int dot = path.indexOf('.');
    if (dot < 0) {
      return requireEntry(form.attributes, path, "реквизита");
    }
    Entry owner = requireEntry(form.attributes, path.substring(0, dot), "реквизита");
    Entry column = entry(owner.columns, path.substring(dot + 1));
    if (column == null) {
      throw new IllegalArgumentException("У реквизита " + owner.name + " нет колонки " + path.substring(dot + 1) + ".");
    }
    return column;
  }

  private static int maxId(List<Entry> entries) {
    int max = 0;
    for (Entry entry : entries) {
      max = Math.max(max, entryId(entry.name, entry.id));
    }
    return max;
  }

  private static int entryId(String name, String id) {
    try {
      return Integer.parseInt(id);
    } catch (NumberFormatException error) {
      throw new IllegalArgumentException("Нечисловой номер " + name + ": " + id, error);
    }
  }

  private static boolean covers(String path, String value) {
    return value.equals(path) || value.startsWith(path + ".");
  }

  private static void checkType(MdTypeDescriptionDto type, String owner) {
    if (type == null || (type.types == null || type.types.isEmpty())
        && (type.typeSets == null || type.typeSets.isEmpty())) {
      throw new IllegalArgumentException("Не задан тип " + owner + ".");
    }
    if (FormDynamicListDto.in(type)) {
      FormDynamicListDto.checkType(type, false);
    }
  }

  private static void checkAttributeType(MdTypeDescriptionDto type, String path) {
    if (FormDynamicListDto.in(type)) {
      FormDynamicListDto.checkType(type, !path.contains("."));
    } else {
      checkType(type, path);
    }
  }

  private static void checkHandler(String handler) {
    if (!HANDLER_NAME.matcher(handler).matches()) {
      throw new IllegalArgumentException("Имя процедуры модуля - идентификатор: " + handler);
    }
  }

  private static boolean tableType(MdTypeDescriptionDto type) {
    return type.types != null && type.types.size() == 1
        && ("v8:ValueTable".equals(type.types.get(0)) || "v8:ValueTree".equals(type.types.get(0)));
  }

  private static boolean tableType(String attributeXml) {
    return attributeXml.contains("<types>ValueTable</types>") || attributeXml.contains("<types>ValueTree</types>");
  }

  // ---------- текст ----------

  private static String attributeXml(Form form, AttributeDef def, String id, String indent) {
    String in = indent + INDENT;
    String eol = form.eol;
    StringBuilder out = new StringBuilder("<attributes>").append(eol);
    out.append(in).append("<name>").append(escape(def.name)).append("</name>").append(eol);
    if (def.title != null) {
      out.append(in).append(titleXml(form, "title", def.title, in)).append(eol);
    }
    out.append(in).append("<id>").append(id).append("</id>").append(eol);
    out.append(in).append(typeXml(form, def.type, in)).append(eol);
    appendViewEdit(out, in, eol);
    if (Boolean.TRUE.equals(def.savedData)) {
      out.append(in).append("<savedData>true</savedData>").append(eol);
    }
    List<AttributeDef> columns = def.columns == null ? List.of() : def.columns;
    if (!columns.isEmpty() && !tableType(def.type)) {
      throw new IllegalArgumentException("Колонки бывают у реквизита типа таблица или дерево значений.");
    }
    Set<String> names = new HashSet<>();
    int columnId = 0;
    for (AttributeDef column : columns) {
      column.name = required(column.name, "columns.name").trim();
      CatalogNameConstraints.check(column.name);
      if (!names.add(column.name)) {
        throw new IllegalArgumentException("Колонка " + column.name + " повторяется в описании.");
      }
      checkType(column.type, column.name);
      out.append(in).append(columnXml(form, column, String.valueOf(++columnId), in)).append(eol);
    }
    String extInfo = def.dynamicList == null
        ? attributeExtInfo(def.type, in, eol) : dynamicListXml(def.dynamicList, in, eol);
    if (extInfo != null) {
      out.append(in).append(extInfo).append(eol);
    }
    return out.append(indent).append("</attributes>").toString();
  }

  private static String attributeExtInfo(MdTypeDescriptionDto type, String indent, String eol) {
    String typeName = type.types != null && type.types.size() == 1 ? type.types.getFirst() : "";
    if ("v8:ValueListType".equals(typeName)) {
      // Тип элементов списка значений EDT пишет всегда, пустым - если он не задан
      return "<extInfo xsi:type=\"form:ValueListExtInfo\">" + eol
          + indent + INDENT + "<itemValueType/>" + eol + indent + "</extInfo>";
    } else if ("mxl:SpreadsheetDocument".equals(typeName)) {
      return "<extInfo xsi:type=\"form:SpreadsheetDocumentExtInfo\"/>";
    }
    return null;
  }

  private static String dynamicListXml(FormDynamicListDto source, String indent, String eol) {
    String inner = indent + INDENT;
    StringBuilder out = new StringBuilder("<extInfo xsi:type=\"form:DynamicListExtInfo\">").append(eol);
    appendDynamicScalar(out, "queryText", source.queryText(), inner, eol);
    appendDynamicScalar(out, "mainTable", source.mainTable(), inner, eol);
    appendDynamicScalar(out, "dynamicDataRead", dynamicFlag(source.dynamicDataRead()), inner, eol);
    appendDynamicScalar(out, "autoFillAvailableFields", "true", inner, eol);
    appendDynamicScalar(out, "customQuery", dynamicFlag(source.customQuery()), inner, eol);
    appendDynamicScalar(out, "autoSaveUserSettings", "true", inner, eol);
    appendDynamicScalar(out, "getInvisibleFieldPresentations", "true", inner, eol);
    return out.append(indent).append("</extInfo>").toString();
  }

  private static void appendDynamicScalar(StringBuilder out, String name, String value, String indent, String eol) {
    if (!value.isEmpty()) {
      out.append(indent).append(dynamicScalar(name, value, eol)).append(eol);
    }
  }

  private static String dynamicScalar(String name, String value, String eol) {
    return "<" + name + ">" + escape(value).replace("\n", eol) + "</" + name + ">";
  }

  private static String dynamicFlag(boolean value) {
    return value ? "true" : "";
  }

  private static FormDynamicListDto editDynamicList(Form form, Entry entry, FormDynamicListDto before,
      AttributeDef def, EClass attributeClass, String indent, List<Edit> edits) throws XMLStreamException {
    boolean dynamic = def.type != null ? FormDynamicListDto.in(def.type) : before != null;
    if (def.dynamicList != null && !dynamic) {
      throw new IllegalArgumentException("Настройка источника есть только у динамического списка.");
    }
    if (!dynamic && before == null) {
      return null;
    }
    Region extInfo = child(form.xml, entry, "extInfo");
    if (!dynamic) {
      if (extInfo != null) {
        String element = attributeExtInfo(def.type, indent, form.eol);
        edits.add(element == null ? removal(form.xml, extInfo.start(), extInfo.end())
            : new Edit(extInfo.start(), extInfo.end(), element));
      }
      return null;
    }
    FormDynamicListDto after = (before == null ? FormDynamicListDto.defaults() : before).update(def.dynamicList);
    if (extInfo == null || before == null || form.xml.charAt(extInfo.end() - 2) == '/') {
      edits.add(feature(form, entry, attributeClass, "extInfo", dynamicListXml(after, indent, form.eol), indent));
    } else {
      EClass info = classOf(form, "DynamicListExtInfo");
      String inner = indent + INDENT;
      dynamicSourceEdit(form, extInfo, info, "queryText", before.queryText(), after.queryText(), inner, edits);
      dynamicSourceEdit(form, extInfo, info, "mainTable", before.mainTable(), after.mainTable(), inner, edits);
      dynamicSourceEdit(form, extInfo, info, "dynamicDataRead",
          dynamicFlag(before.dynamicDataRead()), dynamicFlag(after.dynamicDataRead()), inner, edits);
      dynamicSourceEdit(form, extInfo, info, "customQuery",
          dynamicFlag(before.customQuery()), dynamicFlag(after.customQuery()), inner, edits);
    }
    return after;
  }

  private static void dynamicSourceEdit(Form form, Region extInfo, EClass info, String name, String before,
      String after, String indent, List<Edit> edits) throws XMLStreamException {
    if (before.equals(after)) {
      return;
    }
    for (EdtObjectRegions.Child property : EdtObjectRegions.children(form.xml, extInfo)) {
      if (name.equals(property.name())) {
        Region current = property.region();
        edits.add(after.isEmpty() ? removal(form.xml, current.start(), current.end())
            : new Edit(current.start(), current.end(), dynamicScalar(name, after, form.eol)));
        return;
      }
    }
    if (!after.isEmpty()) {
      int at = EdtFormItemPropertyEdit.insertionPoint(form.xml, extInfo, info, name);
      edits.add(new Edit(at, at, indent + dynamicScalar(name, after, form.eol) + form.eol));
    }
  }

  private static String columnXml(Form form, AttributeDef column, String id, String indent) {
    String in = indent + INDENT;
    String eol = form.eol;
    StringBuilder out = new StringBuilder("<columns>").append(eol);
    out.append(in).append("<name>").append(escape(column.name)).append("</name>").append(eol);
    if (column.title != null) {
      out.append(in).append(titleXml(form, "title", column.title, in)).append(eol);
    }
    out.append(in).append("<id>").append(id).append("</id>").append(eol);
    out.append(in).append(typeXml(form, column.type, in)).append(eol);
    appendViewEdit(out, in, eol);
    return out.append(indent).append("</columns>").toString();
  }

  /** Просмотр и редактирование: EDT пишет их у каждого реквизита и колонки. */
  private static void appendViewEdit(StringBuilder out, String in, String eol) {
    for (String feature : List.of("view", "edit")) {
      out.append(in).append('<').append(feature).append('>').append(eol)
          .append(in).append(INDENT).append("<common>true</common>").append(eol)
          .append(in).append("</").append(feature).append('>').append(eol);
    }
  }

  private static String typeXml(Form form, MdTypeDescriptionDto type, String indent) {
    MdTypeDescriptionDto dto = type;
    if (dto.types == null) {
      dto.types = new ArrayList<>();
    }
    if (dto.typeSets == null) {
      dto.typeSets = new ArrayList<>();
    }
    return EdtTypeDescription.render(dto, "valueType", form.model, indent, form.eol);
  }

  private static String titleXml(Form form, String tag, String text, String indent) {
    return "<" + tag + ">" + form.eol
        + indent + INDENT + "<key>" + ConfigurationLanguage.current() + "</key>" + form.eol
        + indent + INDENT + "<value>" + escape(text) + "</value>" + form.eol
        + indent + "</" + tag + ">";
  }

  private static String actionXml(Form form, String action, String indent) {
    return "<action xsi:type=\"form:FormCommandHandlerContainer\">" + form.eol
        + indent + INDENT + "<handler>" + form.eol
        + indent + INDENT + INDENT + "<name>" + escape(action) + "</name>" + form.eol
        + indent + INDENT + "</handler>" + form.eol
        + indent + "</action>";
  }

  /** Новая запись корня: за последней такой же, а без них - на место по порядку схемы. */
  private static Edit insertRoot(Form form, List<Entry> entries, String feature, String block)
      throws XMLStreamException {
    int at = entries.isEmpty()
        ? EdtFormItemPropertyEdit.insertionPoint(form.xml, new Region(form.tree.form.start, form.tree.form.end),
            form.formClass, feature)
        : lineEnd(form.xml, entries.get(entries.size() - 1).end);
    return new Edit(at, at, INDENT + block + form.eol);
  }

  private static void attributeFlag(Form form, Entry entry, EClass eClass, String name, Boolean value,
      String indent, List<Edit> edits) throws XMLStreamException {
    if (Boolean.TRUE.equals(value)) {
      edits.add(feature(form, entry, eClass, name, "<" + name + ">true</" + name + ">", indent));
    } else if (Boolean.FALSE.equals(value)) {
      Region current = child(form.xml, entry, name);
      if (current != null) {
        edits.add(removal(form.xml, current.start(), current.end()));
      }
    }
  }

  /** Свойство записи: на месте прежнего либо на своё место по порядку схемы. */
  private static Edit feature(Form form, Entry entry, EClass eClass, String name, String elementXml, String indent)
      throws XMLStreamException {
    Region current = child(form.xml, entry, name);
    if (current != null) {
      return new Edit(current.start(), current.end(), elementXml);
    }
    int at = EdtFormItemPropertyEdit.insertionPoint(form.xml, new Region(entry.start, entry.end), eClass, name);
    return new Edit(at, at, indent + elementXml + form.eol);
  }

  private static Region child(String xml, Entry entry, String name) throws XMLStreamException {
    for (EdtObjectRegions.Child child : EdtObjectRegions.children(xml, new Region(entry.start, entry.end))) {
      if (name.equals(child.name())) {
        return child.region();
      }
    }
    return null;
  }

  private static Edit nameNode(String xml, Entry entry, String newName) {
    Matcher name = NAME.matcher(xml).region(entry.start, entry.end);
    if (!name.find() || !unescape(name.group(1)).equals(entry.name)) {
      throw new IllegalStateException("У записи " + entry.name + " нет имени в файле.");
    }
    return new Edit(name.start(1), name.end(1), escape(newName));
  }

  private static EClass classOf(Form form, String name) {
    return form.formPackage.getEClassifier(name) instanceof EClass found ? found : null;
  }

  private static EClass itemClass(Form form, EdtFormTree.Node node) {
    return classOf(form, node.xsiType);
  }

  private static String xsiType(String xml, Region region) {
    Matcher m = Pattern.compile("xsi:type=\"(?:\\w+:)?(\\w+)\"").matcher(xml)
        .region(region.start(), xml.indexOf('>', region.start()));
    return m.find() ? m.group(1) : "";
  }

  private static Edit removal(String xml, int start, int end) {
    return new Edit(EdtObjectRegions.lineStart(xml, start), lineEnd(xml, end), "");
  }

  private static String patched(String text, List<Edit> edits) {
    List<Edit> ordered = new ArrayList<>(edits);
    ordered.sort(Comparator.comparingInt(Edit::start).reversed());
    StringBuilder out = new StringBuilder(text);
    int guard = Integer.MAX_VALUE;
    for (Edit edit : ordered) {
      if (edit.end() > guard) {
        throw new IllegalStateException("Правки формы пересекаются.");
      }
      guard = edit.start();
      out.replace(edit.start(), edit.end(), edit.text());
    }
    return out.toString();
  }

  private static int lineEnd(String xml, int offset) {
    int newline = xml.indexOf('\n', offset);
    return newline < 0 ? xml.length() : newline + 1;
  }

  private static String indent(String xml, int offset) {
    int start = EdtObjectRegions.lineStart(xml, offset);
    int i = start;
    while (i < xml.length() && xml.charAt(i) == ' ') {
      i++;
    }
    return xml.substring(start, i);
  }

  private static String unescape(String text) {
    return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&");
  }

  // ---------- сверка ----------

  private static void requireDynamicList(FormContentDto content, String path, FormDynamicListDto expected) {
    if (expected != null && content.attributes.stream().noneMatch(attribute ->
        path.equals(attribute.name) && expected.equals(attribute.dynamicList))) {
      throw new IllegalStateException("Не прочитался источник динамического списка " + path + ".");
    }
  }

  private static void requireAttribute(FormContentDto content, String path, boolean present) {
    int dot = path.indexOf('.');
    String owner = dot < 0 ? path : path.substring(0, dot);
    FormAttributeDto attribute = content.attributes.stream().filter(a -> owner.equals(a.name)).findFirst()
        .orElse(null);
    boolean found = attribute != null
        && (dot < 0 || attribute.columns.stream().anyMatch(c -> path.substring(dot + 1).equals(c.name)));
    if (found != present) {
      throw new IllegalStateException(present
          ? "После правки у формы нет реквизита " + path + "."
          : "После правки у формы остался реквизит " + path + ".");
    }
  }

  private static void requireCommand(FormContentDto content, String name, boolean present) {
    if (content.commands.stream().anyMatch(c -> name.equals(c.name)) != present) {
      throw new IllegalStateException((present ? "После правки у формы нет команды " : "После правки осталась команда ")
          + name + ".");
    }
  }

  private static void requireParameter(FormContentDto content, String name, boolean present) {
    if (content.parameters.stream().anyMatch(p -> name.equals(p.name)) != present) {
      throw new IllegalStateException((present ? "После правки у формы нет параметра " : "После правки остался параметр ")
          + name + ".");
    }
  }

  private static void requireEvent(FormContentDto content, String itemId, String event, String callType, String handler) {
    List<FormEventDto> events;
    if (itemId == null || itemId.isBlank()) {
      events = content.events;
    } else {
      FormItemDto item = findItem(content.items, itemId.trim());
      events = item == null ? List.of() : item.events;
    }
    String written = events.stream().filter(e -> event.equals(e.name)
        && callType.equals(e.callType == null ? "" : e.callType)).map(e -> e.handler).findFirst().orElse("");
    if (!written.equals(handler)) {
      throw new IllegalStateException("После правки обработчик события " + event + " - \"" + written
          + "\", а ожидали \"" + handler + "\".");
    }
  }

  private static FormItemDto findItem(List<FormItemDto> items, String id) {
    for (FormItemDto item : items) {
      if (id.equals(item.id)) {
        return item;
      }
      FormItemDto nested = findItem(item.items, id);
      if (nested != null) {
        return nested;
      }
    }
    return null;
  }

  private static String required(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("обязательное поле не задано: " + field);
    }
    return value;
  }
}
