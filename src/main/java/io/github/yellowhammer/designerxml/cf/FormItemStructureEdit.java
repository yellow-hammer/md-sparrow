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

import io.github.yellowhammer.designerxml.DesignerXml;
import io.github.yellowhammer.designerxml.SchemaVersion;

import jakarta.xml.bind.JAXBException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Структурная правка элементов управляемой формы в выгрузке конфигуратора: добавить,
 * удалить, переименовать, перенести, привязать к данным.
 *
 * <p>Правится текст {@code Ext/Form.xml}: меняются только строки затронутого элемента, остальной
 * файл остаётся байт в байт. Новый элемент пишется со служебными узлами, как его пишет платформа
 * ({@link FormScaffold}), и получает номера после наибольшего номера в форме. После правки форма
 * читается моделью формата и сверяется с тем, что просили.
 */
public final class FormItemStructureEdit {

  /** Вид элемента по ключу описания. */
  private static final Map<String, String> KIND_TYPES = Map.of(
    "input", "InputField", "check", "CheckBoxField", "label", "LabelDecoration",
    "group", "UsualGroup", "page", "Page", "pages", "Pages", "table", "Table");
  /**
   * Суффиксы имён служебных узлов: по-русски, как пишет конфигуратор русской конфигурации,
   * и по-английски, как они встречаются в формах, созданных по английским шаблонам.
   */
  private static final List<String> SERVICE_SUFFIXES = List.of(
    "РасширеннаяПодсказка", "КонтекстноеМеню", "КоманднаяПанель",
    "СтрокаПоиска", "СостояниеПросмотра", "УправлениеПоиском",
    "ПанельДействийСтроки", "ПанельДействийВыделенныхСтрок",
    "ExtendedTooltip", "ContextMenu", "CommandBar", "SearchString", "ViewStatus", "SearchControl",
    "RowActionsPanel", "SelectedItemsActionsPanel");
  private static final Pattern ADDITION_SOURCE = Pattern.compile("(<AdditionSource>\\s*<Item>)([^<]*)(</Item>)");
  // В разобранном значении свойства первая группа пути — имя элемента формы.
  private static final Pattern COMMAND = Pattern.compile("Form\\.Item\\.([^.]+)\\.(?i:StandardCommand)\\..+");
  private static final Pattern SOURCE = Pattern.compile("Item\\.([^.]+)");
  private static final Pattern CURRENT_DATA = Pattern.compile("Items\\.([^.]+)\\.(?i:CurrentData)(?:\\..+)?");

  private FormItemStructureEdit() {
  }

  // ---------- операции ----------

  /**
   * Добавляет элемент в форму.
   *
   * @param parentId   номер элемента-владельца; пусто - сама форма
   * @param beforeId   номер элемента того же владельца, перед которым встаёт новый; пусто - в конец
   * @param definition описание элемента в JSON, как у {@code cf-form-compile}:
   *                   {@code {"input": "Имя", "dataPath": "Объект.Реквизит", "title": "…"}}, у группы,
   *                   страниц и таблицы - вложенные {@code items}
   * @return номер нового элемента
   */
  public static String add(Path formXml, SchemaVersion version, String parentId, String beforeId, String definition)
    throws IOException, JAXBException {
    FormScaffold.FormItemDef item = FormScaffold.FormItemDef.parse(
      new com.google.gson.Gson().fromJson(required(definition, "payloadJson"), Map.class));
    String[] created = new String[1];
    edit(formXml, version, (xml, tree) -> {
      FormTree.Node parent = parent(tree, parentId);
      checkTreePlacement(parent.type, item, FormItemPropertyDictionary.itemKinds(version));
      checkAdditionSources(List.of(item), name -> hasTable(tree, name));
      Set<String> names = new HashSet<>();
      collectNames(item, names);
      for (String name : names) {
        if (tree.hasName(name)) {
          throw new IllegalArgumentException("В форме уже есть элемент " + name + ".");
        }
      }
      FormScaffold.IdCounter ids = new FormScaffold.IdCounter(tree.maxId());
      created[0] = String.valueOf(tree.maxId() + 1);
      String eol = XmlLines.newline(xml);
      Insertion at = insertion(xml, tree, parent, beforeId);
      if (tree.baseForm != null) {
        item.prepareAdoptedItem(version, tree.attributes.stream().map(entry -> entry.name).toList(),
            tree.commands.stream().map(entry -> entry.name).toList());
      }
      if (item.hasBoundTable()) {
        item.resolveDynamicLists(FormContentRead.read(xml.getBytes(StandardCharsets.UTF_8), version).attributes);
      }
      StringBuilder block = new StringBuilder();
      FormScaffold.appendItem(block, item, version, ids, at.depth, eol, parent.type);
      return List.of(at.replacement(block.toString()));
    }, updated -> requireItem(updated, created[0]));
    return created[0];
  }

  /**
   * Удаляет элемент со всем вложенным. Элемент, на который ссылаются другие элементы формы
   * (источник дополнения, группа настроек, условное оформление), не удаляется: ссылка стала бы
   * битой.
   */
  public static void delete(Path formXml, SchemaVersion version, String itemId) throws IOException, JAXBException {
    edit(formXml, version, (xml, tree) -> {
      FormTree.Node node = ownItem(tree, itemId);
      tree.ensureRemovable(node);
      Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      node.subtree().stream().filter(n -> n.name != null).forEach(n -> names.add(n.name));
      for (Reference reference : references(xml, null)) {
        boolean inside = reference.start >= node.start && reference.start < node.end;
        if (!inside && names.contains(reference.name)) {
          throw new IllegalArgumentException("На элемент " + reference.name + " ссылается форма (" + reference.kind
            + "): сначала уберите ссылку.");
        }
      }
      return List.of(removal(xml, node));
    }, updated -> requireNoItem(updated, itemId));
  }

  /**
   * Переименовывает элемент. Служебные узлы с именем от старого имени (подсказка, контекстное
   * меню, дополнения таблицы) переименовываются вместе с ним, как это делает конфигуратор, а
   * ссылки формы на них переходят на новые имена.
   */
  public static void rename(Path formXml, SchemaVersion version, String itemId, String newName)
    throws IOException, JAXBException {
    CatalogNameConstraints.check(newName);
    edit(formXml, version, (xml, tree) -> {
      FormTree.Node node = ownItem(tree, itemId);
      String old = node.name;
      if (old.equals(newName)) {
        return List.of();
      }
      if (tree.baseForm != null && tree.baseForm.item(node.id) != null) {
        throw new IllegalArgumentException("Нельзя переименовать заимствованный элемент " + old + ".");
      }
      Map<String, String> renames = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
      renames.put(old, newName);
      List<FormTree.Node> renamed = new ArrayList<>();
      renamed.add(node);
      collectServiceRenames(node, old, newName, renames, renamed);
      for (String name : renames.values()) {
        if (tree.hasName(name)) {
          throw new IllegalArgumentException("В форме уже есть элемент " + name + ".");
        }
      }
      List<XmlGranularPatch.Replacement> out = new ArrayList<>();
      for (FormTree.Node target : renamed) {
        out.add(nameAttribute(xml, target, renames.get(target.name)));
      }
      for (Reference reference : references(xml, null)) {
        String to = renames.get(reference.name);
        if (to != null) {
          out.add(new XmlGranularPatch.Replacement(reference.start, reference.end, reference.renamed(to)));
        }
      }
      return out;
    }, updated -> requireName(updated, itemId, newName));
  }

  /**
   * Переносит элемент к другому владельцу или на другое место у того же. Номера элементов
   * не меняются.
   *
   * @param parentId новый владелец; пусто - сама форма
   * @param beforeId элемент нового владельца, перед которым встаёт перенесённый; пусто - в конец
   */
  public static void move(Path formXml, SchemaVersion version, String itemId, String parentId, String beforeId)
    throws IOException, JAXBException {
    edit(formXml, version, (xml, tree) -> {
      FormTree.Node node = ownItem(tree, itemId);
      FormTree.Node parent = parent(tree, parentId);
      if (node.subtree().contains(parent)) {
        throw new IllegalArgumentException("Элемент нельзя перенести в самого себя.");
      }
      checkPlacement(parent, node.type);
      if (itemId.equals(beforeId)) {
        return List.of();
      }
      boolean alone = node.parent.items.size() == 1;
      if (alone && parent == node.parent) {
        return List.of();
      }
      Insertion at = insertion(xml, tree, parent, beforeId);
      String block = movedBlock(xml, node.start, node.end, "\t".repeat(at.depth));
      return List.of(removal(xml, node), at.replacement(block));
    }, updated -> requireItem(updated, itemId));
  }

  /**
   * Привязывает элемент к данным: пишет {@code DataPath}, проверив путь. Первая часть пути -
   * реквизит формы; у реквизита-таблицы дальше идёт колонка, у реквизита типа объекта
   * конфигурации - его реквизит, стандартный реквизит, табличная часть и её реквизит. Путь
   * внутри динамического списка и прочих типов проверяется только по реквизиту формы.
   */
  public static void bind(Path formXml, SchemaVersion version, String itemId, String dataPath)
    throws IOException, JAXBException {
    String path = required(dataPath, "dataPath").trim();
    FormContentDto content = FormContentRead.read(formXml, version);
    FormItemDto selected = find(content.items, required(itemId, "itemId"));
    String additionType = selected == null ? null : FormItemKind.additionType(selected.type);
    if (additionType != null) {
      bindAddition(formXml, version, itemId, path, additionType);
      return;
    }
    checkDataPath(content.attributes, path, (kind, name) -> objectOf(formXml, version, kind, name));
    FormItemPropertyChangeDto change = new FormItemPropertyChangeDto();
    change.itemId = required(itemId, "itemId");
    change.property = "DataPath";
    change.value = path;
    FormItemPropertyEdit.apply(formXml, version, List.of(change));
  }

  private static void bindAddition(Path formXml, SchemaVersion version, String itemId, String table, String type)
    throws IOException, JAXBException {
    edit(formXml, version, (xml, tree) -> {
      FormTree.Node node = ownItem(tree, itemId);
      if (!hasTable(tree, table)) {
        throw new IllegalArgumentException("В форме нет таблицы " + table + ".");
      }
      Matcher source = ADDITION_SOURCE.matcher(xml).region(node.start, node.end);
      if (source.find()) {
        return List.of(new XmlGranularPatch.Replacement(source.start(2), source.end(2), ScaffoldPropertyEdit.escape(table)));
      }
      StringBuilder block = new StringBuilder();
      String eol = XmlLines.newline(xml);
      String tabs = "\t".repeat(indent(xml, node.start));
      FormScaffold.appendAdditionSource(block, table, type, tabs + "\t", eol);
      int tagEnd = FormXmlRegions.startTagEnd(xml, node.start);
      if (xml.charAt(tagEnd - 1) == '/') {
        return List.of(new XmlGranularPatch.Replacement(tagEnd - 1, tagEnd + 1,
          ">" + eol + block + tabs + "</" + node.type + ">"));
      }
      int at = lineEnd(xml, tagEnd + 1);
      if (xml.substring(tagEnd + 1, at).isBlank() && at < node.end) {
        return List.of(new XmlGranularPatch.Replacement(at, at, block.toString()));
      }
      return List.of(new XmlGranularPatch.Replacement(tagEnd + 1, tagEnd + 1, eol + block + tabs));
    }, updated -> {
      FormItemDto item = find(updated.items, itemId);
      if (item == null || !table.equals(item.additionSource)) {
        throw new IllegalStateException("После правки у дополнения другой источник.");
      }
    });
  }

  private static boolean hasTable(FormTree tree, String name) {
    return tree.all.stream().anyMatch(node -> "Table".equals(node.type) && name.equals(node.name));
  }

  // ---------- общее ----------

  /** Правка текста формы по её разобранному дереву. */
  @FunctionalInterface
  interface Change {
    List<XmlGranularPatch.Replacement> replacements(String xml, FormTree tree) throws IOException, JAXBException;
  }

  /** Сверка формы, прочитанной моделью после правки, с тем, что просили. */
  @FunctionalInterface
  interface Check {
    void verify(FormContentDto updated);
  }

  /**
   * Правит форму: замены по тексту, проверка моделью формата и сверка, затем запись. Пустой список
   * замен - правка не нужна, файл не трогается.
   */
  static void edit(Path formXml, SchemaVersion version, Change change, Check check)
    throws IOException, JAXBException {
    OrdinaryForms.refuse(formXml);
    SupportRules.ensureEditable(formXml);
    ConfigurationLanguage.with(formXml, () -> {
      String xml = Files.readString(formXml, StandardCharsets.UTF_8);
      FormTree tree = FormTree.parse(xml);
      List<XmlGranularPatch.Replacement> replacements = change.replacements(xml, tree);
      if (replacements.isEmpty()) {
        return null;
      }
      String updated = XmlGranularPatch.apply(xml, replacements);
      FormContentDto read;
      try (InputStream in = new ByteArrayInputStream(updated.getBytes(StandardCharsets.UTF_8))) {
        if (DesignerXml.unmarshal(version, in) == null) {
          throw new IOException("Содержимое формы после правки не прочиталось моделью схемы.");
        }
        read = FormContentRead.read(updated.getBytes(StandardCharsets.UTF_8), version);
      }
      tree.verifyBaseUnchanged(xml, FormTree.parse(updated), updated);
      check.verify(read);
      Files.writeString(formXml, updated, StandardCharsets.UTF_8);
      return null;
    });
  }

  private static FormTree.Node parent(FormTree tree, String parentId) {
    if (parentId == null || parentId.isBlank()) {
      return tree.form;
    }
    FormTree.Node parent = tree.item(parentId.trim());
    if (parent == null) {
      throw new IllegalArgumentException("В форме нет элемента с номером " + parentId + ".");
    }
    if (!container(parent.type)) {
      throw new IllegalArgumentException("Элемент " + parent.name + " (" + parent.type + ") не содержит элементов.");
    }
    return parent;
  }

  private static FormTree.Node ownItem(FormTree tree, String itemId) {
    FormTree.Node node = tree.item(required(itemId, "itemId").trim());
    if (node == null) {
      throw new IllegalArgumentException("В форме нет элемента с номером " + itemId + ".");
    }
    if (node.attached) {
      throw new IllegalArgumentException("Служебный узел " + node.name + " правится вместе со своим элементом.");
    }
    return node;
  }

  private static void checkPlacement(FormTree.Node parent, String type) {
    checkPlacement(parent.isForm() ? null : parent.type, parent.name, type);
  }

  /**
   * Страница живёт только в страницах, у страниц - только страницы, у таблицы - колонки.
   *
   * @param parentType вид владельца в записи конфигуратора; {@code null} - сама форма
   * @param parentName имя владельца для текста отказа
   * @param type       вид размещаемого элемента
   */
  public static void checkPlacement(String parentType, String parentName, String type) {
    if (!FormItemKind.fits(type, parentType)) {
      throw new IllegalArgumentException("Элемент вида " + type + " не размещается в "
        + (parentType == null ? "форме" : parentType + " " + parentName) + ".");
    }
  }

  /** Вид элемента в записи конфигуратора по ключу описания: {@code input} - {@code InputField}. */
  public static String kindType(String kind) {
    return KIND_TYPES.get(kind);
  }

  /** Ключ старого описания для элементов с эталонами, иначе имя вида. */
  static String legacyKind(String type) {
    return KIND_TYPES.entrySet().stream().filter(entry -> entry.getValue().equals(type))
      .map(Map.Entry::getKey).findFirst().orElse(type);
  }

  /** Проверяет допустимость каждого узла нового поддерева в целевой версии. */
  public static void checkTreePlacement(String parentType, FormScaffold.FormItemDef item, Set<String> supported) {
    if (!supported.contains(item.type())) {
      throw new IllegalArgumentException("В этой версии формата нет элемента " + item.type() + ".");
    }
    checkPlacement(parentType, null, item.type());
    if (!item.items().isEmpty() && !container(item.type())) {
      throw new IllegalArgumentException("Элемент " + item.name() + " не содержит элементов.");
    }
    item.items().forEach(child -> checkTreePlacement(item.type(), child, supported));
  }

  /** Источник дополнения может быть уже в форме или создаваться в этом же поддереве. */
  public static void checkAdditionSources(List<FormScaffold.FormItemDef> items, Predicate<String> existingTable) {
    Set<String> tables = new HashSet<>();
    List<FormScaffold.FormItemDef> additions = new ArrayList<>();
    collectAdditionSources(items, tables, additions);
    for (FormScaffold.FormItemDef addition : additions) {
      String table = addition.additionSource();
      if (table == null || !tables.contains(table) && !existingTable.test(table)) {
        throw new IllegalArgumentException("У дополнения " + addition.name() + " источником должна быть таблица формы.");
      }
    }
  }

  private static void collectAdditionSources(List<FormScaffold.FormItemDef> items, Set<String> tables,
    List<FormScaffold.FormItemDef> additions) {
    for (FormScaffold.FormItemDef item : items) {
      if ("Table".equals(item.type())) {
        tables.add(item.name());
      }
      if (FormItemKind.additionType(item.type()) != null) {
        additions.add(item);
      }
      collectAdditionSources(item.items(), tables, additions);
    }
  }

  /** Может ли элемент этого вида содержать другие элементы. */
  public static boolean container(String type) {
    return FormItemKind.container(type);
  }

  /** Имена элемента и вложенных в описании; повтор имени - отказ. */
  public static void collectNames(FormScaffold.FormItemDef item, Set<String> out) {
    if (!out.add(item.name())) {
      throw new IllegalArgumentException("Имя " + item.name() + " повторяется в описании.");
    }
    item.items().forEach(child -> collectNames(child, out));
  }

  /** Служебные узлы элемента, названные от его имени: у них меняется только начало имени. */
  private static void collectServiceRenames(
    FormTree.Node node, String old, String newName, Map<String, String> renames, List<FormTree.Node> out) {
    for (FormTree.Node service : node.attachedNodes) {
      if (service.name != null && service.name.startsWith(old)
        && serviceSuffix(service.name.substring(old.length()))) {
        renames.put(service.name, newName + service.name.substring(old.length()));
        out.add(service);
        collectServiceRenames(service, old, newName, renames, out);
      }
    }
  }

  /** Строка целиком из суффиксов служебных узлов: {@code СтрокаПоискаКонтекстноеМеню}. */
  public static boolean serviceSuffix(String rest) {
    if (rest.isEmpty()) {
      return false;
    }
    String left = rest;
    while (!left.isEmpty()) {
      String current = left;
      Optional<String> suffix = SERVICE_SUFFIXES.stream().filter(current::endsWith).findFirst();
      if (suffix.isEmpty()) {
        return false;
      }
      left = left.substring(0, left.length() - suffix.get().length());
    }
    return true;
  }

  private static XmlGranularPatch.Replacement nameAttribute(String xml, FormTree.Node node, String newName) {
    int tagEnd = FormXmlRegions.startTagEnd(xml, node.start);
    Matcher name = Pattern.compile("\\sname\\s*=\\s*([\"'])([^\"']*)\\1").matcher(xml).region(node.start, tagEnd);
    if (!name.find() || !name.group(2).equals(node.name)) {
      throw new IllegalStateException("У элемента " + node.name + " нет имени в файле.");
    }
    return new XmlGranularPatch.Replacement(name.start(2), name.end(2), newName);
  }

  /** Ссылка на элемент формы в значении свойства или в поле условного оформления. */
  public record Reference(String kind, String name, int start, int end, boolean inForm, String prefix, String suffix) {
    /**
     * @param newName новое имя элемента
     * @return значение свойства с прежними частями пути вокруг имени
     */
    public String renamed(String newName) {
      return ScaffoldPropertyEdit.escape(prefix + newName + suffix);
    }
  }

  /**
   * @param xml текст формы конфигуратора или EDT
   * @param appearance отдельный файл условного оформления EDT, если он есть
   * @return ссылки с границами значений в исходных файлах
   * @throws IOException если XML не разобрался
   */
  public static List<Reference> references(String xml, String appearance) throws IOException {
    List<Reference> out = new ArrayList<>();
    collectReferences(XmlTextRegions.parse(xml), out);
    if (appearance != null) {
      appearanceReferences(XmlTextRegions.parse(appearance), false, out);
    }
    return out;
  }

  private static void collectReferences(XmlTextRegions.Element parent, List<Reference> out) {
    for (var node : parent.children) {
      switch (node.local) {
        case "BaseForm" -> { } // Сохранённая форма расширения не редактируется.
        case "ConditionalAppearance" -> appearanceReferences(node, true, out);
        case "CommandName", "commandName" -> pathReference(node, COMMAND, out);
        case "CommandSource", "commandSource" -> pathReference(node, SOURCE, out);
        case "DataPath", "TitleDataPath", "segments" -> pathReference(node, CURRENT_DATA, out);
        case "AdditionSource" -> directReference(node.child("Item"), true, out);
        case "associatedTableElementId" -> directReference(node.child("value"), true, out);
        case "AssociatedTableElementId", "UserSettingsGroup", "userSettingsGroup", "source" ->
          directReference(node, true, out);
        default -> collectReferences(node, out);
      }
    }
  }

  private static void pathReference(XmlTextRegions.Element node, Pattern path, List<Reference> out) {
    String value = node.value().trim();
    Matcher part = path.matcher(value);
    if (node.children.isEmpty() && part.matches()) {
      out.add(new Reference(node.local, part.group(1), node.openEnd, node.closeStart, true,
        value.substring(0, part.start(1)), value.substring(part.end(1))));
    }
  }

  private static void directReference(XmlTextRegions.Element node, boolean inForm, List<Reference> out) {
    if (node != null && node.children.isEmpty() && !node.value().isBlank()) {
      String kind = node.local.equals("field") ? "условное оформление" : node.local;
      out.add(new Reference(kind, node.value().trim(), node.openEnd, node.closeStart, inForm, "", ""));
    }
  }

  private static void appearanceReferences(XmlTextRegions.Element appearance, boolean inForm, List<Reference> out) {
    for (var rule : appearance.children("item")) {
      for (var selection : rule.children("selection")) {
        for (var item : selection.children("item")) {
          directReference(item.child("field"), inForm, out);
        }
      }
    }
  }

  // ---------- текст ----------

  /** Место нового элемента: замена и отступ элемента в табуляциях. */
  private record Insertion(int at, int end, int depth, String prefix, String suffix) {
    Insertion(int at, int depth, String prefix, String suffix) {
      this(at, at, depth, prefix, suffix);
    }

    XmlGranularPatch.Replacement replacement(String block) {
      return new XmlGranularPatch.Replacement(at, end, prefix + block + suffix);
    }
  }

  private static Insertion insertion(String xml, FormTree tree, FormTree.Node parent, String beforeId) {
    boolean before = beforeId != null && !beforeId.isBlank();
    if (parent.childItemsStart >= 0) {
      int depth = indent(xml, parent.childItemsStart) + 1;
      if (before) {
        FormTree.Node sibling = parent.items.stream()
          .filter(item -> beforeId.trim().equals(item.id))
          .findFirst()
          .orElseThrow(() -> new IllegalArgumentException("У владельца нет элемента с номером " + beforeId + "."));
        return new Insertion(lineStart(xml, sibling.start), depth, "", "");
      }
      int closing = xml.lastIndexOf("</", parent.childItemsEnd - 1);
      return new Insertion(lineStart(xml, closing), depth, "", "");
    }
    if (before) {
      throw new IllegalArgumentException("У владельца нет вложенных элементов.");
    }
    String eol = XmlLines.newline(xml);
    int at;
    int depth;
    if (parent.isForm()) {
      // У формы вложенные элементы идут перед реквизитами
      int anchor = tree.attributesStart >= 0 ? tree.attributesStart : xml.lastIndexOf("</", parent.end - 1);
      at = lineStart(xml, anchor);
      depth = indent(xml, anchor);
    } else {
      // У элемента вложенные элементы - последний узел
      if (xml.charAt(parent.end - 2) == '/') {
        String ownerIndent = "\t".repeat(indent(xml, parent.start));
        String childIndent = ownerIndent + "\t";
        return new Insertion(parent.end - 2, parent.end, ownerIndent.length() + 2,
          ">" + eol + childIndent + "<ChildItems>" + eol,
          childIndent + "</ChildItems>" + eol + ownerIndent + "</" + parent.type + ">");
      }
      int closing = xml.lastIndexOf("</", parent.end - 1);
      at = lineStart(xml, closing);
      depth = indent(xml, parent.start) + 1;
    }
    String tabs = "\t".repeat(depth);
    return new Insertion(at, depth + 1, tabs + "<ChildItems>" + eol, tabs + "</ChildItems>" + eol);
  }

  /** Строки элемента; последний элемент уносит с собой и пустой теперь {@code ChildItems}. */
  private static XmlGranularPatch.Replacement removal(String xml, FormTree.Node node) {
    FormTree.Node parent = node.parent;
    if (parent.items.size() == 1) {
      return new XmlGranularPatch.Replacement(
        lineStart(xml, parent.childItemsStart), lineEnd(xml, parent.childItemsEnd), "");
    }
    return new XmlGranularPatch.Replacement(lineStart(xml, node.start), lineEnd(xml, node.end), "");
  }

  /**
   * @param xml текст формы
   * @param offset начало тега
   * @return начало строки, если до тега только отступ, иначе начало самого тега
   */
  public static int lineStart(String xml, int offset) {
    int start = xml.lastIndexOf('\n', offset - 1) + 1;
    return xml.substring(start, offset).isBlank() ? start : offset;
  }

  /**
   * @param xml текст формы
   * @param offset смещение за тегом
   * @return конец строки с переводом, если после тега нет другого содержимого
   */
  public static int lineEnd(String xml, int offset) {
    int newline = xml.indexOf('\n', offset);
    return newline >= 0 && xml.substring(offset, newline).isBlank() ? newline + 1 : offset;
  }

  private static int indent(String xml, int offset) {
    int start = lineStart(xml, offset);
    int i = start;
    while (i < xml.length() && xml.charAt(i) == '\t') {
      i++;
    }
    return i - start;
  }

  /**
   * Подготавливает строки элемента к переносу в форме Конфигуратора или EDT.
   *
   * @param xml текст формы
   * @param start начало открывающего тега
   * @param end смещение за закрывающим тегом
   * @param indent отступ в новом контейнере
   * @return блок с новым отступом и исходным текстом свойств
   */
  public static String movedBlock(String xml, int start, int end, String indent) {
    String from = XmlGranularPatch.currentLineIndent(xml, start);
    return indent + XmlGranularPatch.reindent(xml.substring(start, end), from, indent) + XmlLines.newline(xml);
  }

  // ---------- путь к данным ----------

  /** Строение объекта конфигурации по виду и имени из типа реквизита формы. */
  @FunctionalInterface
  public interface ObjectLookup {
    /**
     * @param kind вид из типа: {@code Catalog} для {@code cfg:CatalogObject.Товары}
     * @param name имя объекта
     * @return строение объекта; пусто, если его не проверить (внешний объект, нет конфигурации)
     */
    Optional<MdObjectStructureDto> find(String kind, String name) throws IOException, JAXBException;
  }

  /**
   * Проверяет путь к данным элемента. Первая часть пути - реквизит формы; у реквизита-таблицы
   * дальше идёт колонка, у реквизита типа объекта конфигурации - его реквизит, стандартный
   * реквизит, табличная часть и её реквизит.
   */
  public static void checkDataPath(List<FormAttributeDto> attributes, String path, ObjectLookup lookup)
    throws IOException, JAXBException {
    String[] parts = path.split("\\.");
    FormAttributeDto attribute = attributes.stream()
      .filter(a -> parts[0].equals(a.name))
      .findFirst()
      .orElseThrow(() -> new IllegalArgumentException("У формы нет реквизита " + parts[0] + "."));
    if (parts.length == 1) {
      return;
    }
    if (!attribute.columns.isEmpty()) {
      if (attribute.columns.stream().noneMatch(c -> parts[1].equals(c.name))) {
        throw new IllegalArgumentException("У реквизита " + parts[0] + " нет колонки " + parts[1] + ".");
      }
      return;
    }
    Optional<MdObjectStructureDto> object = objectOf(attribute, lookup);
    if (object.isEmpty()) {
      return;
    }
    MdObjectStructureDto structure = object.get();
    String field = parts[1];
    for (MdObjectStructureDto.MdTabularSectionDto section : concat(structure.tabularSections,
      structure.standardTabularSections)) {
      if (field.equals(section.name)) {
        if (parts.length > 2 && section.attributes.stream().noneMatch(a -> parts[2].equals(a.name))
          && !section.standardAttributes.contains(parts[2])
          && !StandardAttributeLabels.ofTabularSection().containsKey(parts[2])
          && !StandardAttributeLabels.ofStandardTabularSection(structure.kind, field).containsKey(parts[2])) {
          throw new IllegalArgumentException("У табличной части " + field + " нет реквизита " + parts[2] + ".");
        }
        return;
      }
    }
    // Стандартные реквизиты в файле объекта записаны не всегда: у нового их нет вовсе
    boolean known = structure.attributes.stream().anyMatch(a -> field.equals(a.name))
      || structure.standardAttributes.contains(field)
      || StandardAttributeLabels.ofObject(structure.kind).containsKey(field)
      || structure.dimensions.contains(field)
      || structure.resources.contains(field);
    if (!known) {
      throw new IllegalArgumentException("У " + structure.kind + " " + structure.internalName + " нет реквизита "
        + field + ".");
    }
  }

  private static <T> List<T> concat(List<T> first, List<T> second) {
    List<T> out = new ArrayList<>(first);
    out.addAll(second);
    return out;
  }

  /** Объект конфигурации, чей тип у реквизита формы: {@code cfg:CatalogObject.Товары}. */
  static Optional<MdObjectStructureDto> objectOf(FormAttributeDto attribute, ObjectLookup lookup)
    throws IOException, JAXBException {
    if (attribute.type == null || attribute.type.types == null || attribute.type.types.size() != 1) {
      return Optional.empty();
    }
    Matcher type = Pattern.compile("^cfg:(\\w+?)(Object|RecordManager)\\.(.+)$").matcher(attribute.type.types.get(0));
    if (!type.matches()) {
      return Optional.empty();
    }
    return lookup.find(type.group(1), type.group(3));
  }

  /** Объект конфигурации выгрузки: владелец формы либо объект из каталога конфигурации. */
  private static Optional<MdObjectStructureDto> objectOf(Path formXml, SchemaVersion version, String kind, String name)
    throws IOException, JAXBException {
    Path owner = ownerXml(formXml);
    if (owner != null && Files.isRegularFile(owner)) {
      MdObjectStructureDto structure = MdObjectStructureRead.read(owner, version);
      if (name.equals(structure.internalName)) {
        return Optional.of(structure);
      }
    }
    Path root = configurationRoot(formXml);
    if (root == null || kind.startsWith("External")) {
      return Optional.empty();
    }
    Optional<Path> xml = CfObjectPathResolver.objectXml(root, kind, name);
    if (xml.isEmpty()) {
      throw new IllegalArgumentException("Объекта " + kind + "." + name + " нет в конфигурации.");
    }
    return Optional.of(MdObjectStructureRead.read(xml.get(), version));
  }

  /** Описание владельца формы: {@code <Вид>/<Объект>/Forms/<Форма>/Ext/Form.xml} - {@code <Вид>/<Объект>.xml}. */
  private static Path ownerXml(Path formXml) {
    Path ext = formXml.toAbsolutePath().normalize().getParent();
    Path form = ext == null ? null : ext.getParent();
    Path forms = form == null ? null : form.getParent();
    Path owner = forms == null ? null : forms.getParent();
    if (owner == null || !"Forms".equals(String.valueOf(forms.getFileName()))) {
      return null;
    }
    return owner.resolveSibling(owner.getFileName() + ".xml");
  }

  private static Path configurationRoot(Path formXml) {
    Path current = formXml.toAbsolutePath().normalize().getParent();
    while (current != null) {
      if (Files.isRegularFile(current.resolve(CfLayout.CONFIGURATION_XML))) {
        return current;
      }
      current = current.getParent();
    }
    return null;
  }

  // ---------- сверка ----------

  private static FormItemDto find(List<FormItemDto> items, String id) {
    for (FormItemDto item : items) {
      if (id.equals(item.id)) {
        return item;
      }
      FormItemDto nested = find(item.items, id);
      if (nested != null) {
        return nested;
      }
    }
    return null;
  }

  private static void requireItem(FormContentDto content, String id) {
    if (find(content.items, id) == null) {
      throw new IllegalStateException("После правки в форме нет элемента " + id + ".");
    }
  }

  private static void requireNoItem(FormContentDto content, String id) {
    if (find(content.items, id) != null) {
      throw new IllegalStateException("После удаления в форме остался элемент " + id + ".");
    }
  }

  private static void requireName(FormContentDto content, String id, String name) {
    FormItemDto item = find(content.items, id);
    if (item == null || !name.equals(item.name)) {
      throw new IllegalStateException("После переименования у элемента " + id + " другое имя.");
    }
  }

  private static String required(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("обязательное поле не задано: " + field);
    }
    return value;
  }
}
