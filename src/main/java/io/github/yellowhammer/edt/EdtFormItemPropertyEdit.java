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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.xml.stream.XMLStreamException;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;

import io.github.yellowhammer.designerxml.cf.ConfigurationLanguage;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyChangeDto;
import io.github.yellowhammer.designerxml.cf.FormNestedProperty;
import io.github.yellowhammer.designerxml.cf.FormItemStructureEdit;
import io.github.yellowhammer.designerxml.cf.FormStructuredProperty;
import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.edt.EdtObjectReader.EdtNode;
import io.github.yellowhammer.edt.EdtObjectRegions.Region;

/**
 * Точечная правка свойств элементов управляемой формы 1С:EDT.
 *
 * Панель присылает свойство в записи конфигуратора: имя из словаря выгрузки и
 * значение в его литералах. Здесь оно переводится в свойство метамодели EDT и
 * встаёт в файл формы одной строкой: либо на место прежней записи, либо на
 * своё место по порядку схемы. Свойства вида элемента лежат в его описании
 * {@code extInfo}, и туда же пишутся.
 */
public final class EdtFormItemPropertyEdit {

  private static final String FORM = "http://g5.1c.ru/v8/dt/form";
  private static final String TYPE_PREFIX = "form:";
  private static final String LOCAL_STRING = "LocalStringMapEntry";
  private static final String INDENT = "  ";

  private EdtFormItemPropertyEdit() {
  }

  /**
   * Применяет правки к файлу формы.
   *
   * @param formFile файл {@code Form.form}
   * @param model метамодель EDT
   * @param changes элемент, свойство и значение; пустое значение убирает запись свойства
   * @throws IOException если файл не читается или не пишется
   */
  public static void apply(Path formFile, EdtModel model, List<FormItemPropertyChangeDto> changes)
      throws IOException {
    EdtFormItemStructureEdit.ensureEditable(formFile);
    try {
      ConfigurationLanguage.with(formFile, () -> {
        applyInLanguage(formFile, model, changes);
        return null;
      });
    } catch (jakarta.xml.bind.JAXBException error) {
      throw new IOException(error);
    }
  }

  private static void applyInLanguage(Path formFile, EdtModel model, List<FormItemPropertyChangeDto> changes)
      throws IOException {
    if (changes == null || changes.isEmpty()) {
      return;
    }
    String xml = Files.readString(formFile, StandardCharsets.UTF_8);
    EPackage formPackage = model.packageOf(FORM);
    if (formPackage == null) {
      throw new IllegalStateException("В сборке нет метамодели формы EDT.");
    }
    String patched = xml;
    Set<PropertyKey> touched = new HashSet<>();
    SchemaVersion version = EdtFormItemStructureEdit.schemaVersion(formFile);
    try {
      for (FormItemPropertyChangeDto change : changes) {
        String id = change.itemId == null ? null : required(change.itemId, "itemId");
        String property = required(change.property, "property").toLowerCase(Locale.ROOT);
        if (!touched.add(new PropertyKey(id, property))) {
          throw new IllegalArgumentException("В одном вызове две правки одного свойства");
        }
        // Первая правка может создать extInfo, куда должна попасть следующая.
        EdtNode form = EdtObjectReader.parse(patched);
        EdtFormTree.Node root = id == null ? EdtFormTree.parse(patched).form : null;
        Edit edit = edit(patched, form, root, formPackage, model, version, change);
        if (edit != null) {
          patched = patched.substring(0, edit.start()) + edit.text() + patched.substring(edit.end());
        }
      }
    } catch (XMLStreamException error) {
      throw new IOException("Не удалось разобрать форму: " + formFile, error);
    }
    if (patched.equals(xml)) {
      return;
    }
    verify(patched, changes);
    Files.writeString(formFile, patched, StandardCharsets.UTF_8);
  }

  /** Правка участка файла. */
  private record Edit(int start, int end, String text) {
  }

  private record PropertyKey(String id, String property) {
  }

  /** Элемент формы: узел разбора, его границы, класс метамодели и вид в записи конфигуратора. */
  private record Item(EdtNode node, Region region, EClass eClass, String kind) {
  }

  /** Правка одного свойства либо {@code null}, если убирать нечего. */
  private static Edit edit(String xml, EdtNode form, EdtFormTree.Node root, EPackage formPackage, EdtModel model,
      SchemaVersion version, FormItemPropertyChangeDto change) throws XMLStreamException {
    String itemId = change.itemId == null ? null : required(change.itemId, "itemId");
    String name = required(change.property, "property");
    boolean clearing = change.clearing();
    Item item = itemId == null
        ? new Item(form, new Region(root.start, root.end), (EClass) formPackage.getEClassifier("Form"), "Form")
        : locate(xml, form, formPackage, model, itemId);
    if (item == null) {
      throw new IllegalArgumentException("В форме нет элемента " + itemId);
    }
    Region owner = item.region();
    if (change.commandSet != null) {
      var commands = item.node().list("excludedCommands");
      change.commandSet.check(change, item.kind(), commands.stream().map(EdtNode::value).toList());
      var written = EdtObjectRegions.nested(xml, owner, "excludedCommands");
      String indent = indentOf(xml, owner.start()) + INDENT;
      if (!written.isEmpty()) {
        indent = indentOf(xml, written.getFirst().start());
        for (int i = 1; i < written.size(); i++) {
          if (!xml.substring(written.get(i - 1).end(), written.get(i).start()).isBlank()) {
            throw new IllegalArgumentException("Между командами есть другие настройки");
          }
        }
      }
      String body = change.commandSet.excluded().stream().map(command -> "<excludedCommands>" + command + "</excludedCommands>")
          .collect(java.util.stream.Collectors.joining(eol(xml) + indent));
      if (!written.isEmpty()) {
        Region current = new Region(written.getFirst().start(), written.getLast().end());
        return body.isEmpty() ? removal(xml, current) : new Edit(current.start(), current.end(), body);
      }
      int at = insertionPoint(xml, owner, item.eClass(), "excludedCommands");
      return new Edit(at, at, body.isEmpty() ? "" : indent + body + eol(xml));
    }
    if (change.nestedValue != null && "UserVisible".equals(name) && item.node().list("userVisible").isEmpty()
        && item.eClass() != null && item.eClass().getEStructuralFeature("userVisible") != null) {
      FormNestedProperty.checkVisibility(change);
      int at = insertionPoint(xml, owner, item.eClass(), "userVisible");
      return new Edit(at, at, indentOf(xml, owner.start()) + INDENT + "<userVisible/>" + eol(xml));
    }
    if (change.nestedValue != null) {
      var patch = FormNestedProperty.patch(xml, owner, item.node(), change, true);
      return new Edit(patch.start(), patch.end(), patch.text());
    }
    EClass ownerClass = item.eClass();
    EStructuralFeature feature = feature(ownerClass, name);
    EClass extInfo = null;
    if (feature == null) {
      extInfo = extInfoClass(item, formPackage);
      feature = feature(extInfo, name);
      if (feature == null) {
        throw new IllegalArgumentException("У вида элемента " + item.kind() + " нет свойства " + name);
      }
    }
    String appearance = EdtFormAppearance.kind(feature);
    if (!clearing && (appearance == null ? change.structuredValue != null
        : change.structuredValue == null || change.value != null)) {
      throw new IllegalArgumentException("Свойство " + name + " не принимает значение такого вида.");
    }
    if (change.structuredValue != null) {
      EdtFormAppearance.validated(change.structuredValue, appearance, version);
    }
    if (extInfo != null) {
      Region info = first(EdtObjectRegions.nested(xml, item.region(), EdtFormContent.EXT_INFO));
      if (!info.found()) {
        return clearing ? null : newExtInfo(xml, item, extInfo, feature, change);
      }
      if (EdtObjectRegions.emptyTag(xml, info)) {
        return clearing ? null : expandedExtInfo(xml, info, feature, change);
      }
      owner = info;
      ownerClass = extInfo;
    }
    List<Region> written = EdtObjectRegions.nested(xml, owner, feature.getName());
    boolean localized = LOCAL_STRING.equals(feature.getEType().getName());
    Region current = localized
        ? EdtObjectRegions.byKey(xml, written, ConfigurationLanguage.current())
        : first(written);
    if (current.found() && EdtFormItemProperties.auxiliaryDataPath(feature)) {
      PropertyNode path = propertyNode(item.node(), name);
      if (path == null || !EdtFormContent.isAuxiliaryDataPath(path.node())) {
        throw new IllegalArgumentException("Свойство " + name + " содержит неподдерживаемый путь к данным.");
      }
    }
    if (clearing) {
      return current.found() ? removal(xml, current) : null;
    }
    if (current.found()) {
      FormStructuredProperty replacement = change.structuredValue;
      if (replacement != null && "picture".equals(appearance)) {
        PropertyNode property = propertyNode(item.node(), name);
        FormStructuredProperty picture = property == null ? null : EdtFormAppearance.read(property.node());
        Region ref = EdtFormAppearance.pictureReference(xml, current, picture);
        return new Edit(ref.start(), ref.end(), replacement.pictureReference());
      }
      Region value = localized
          ? EdtObjectRegions.childRegion(xml, current, "value")
          : EdtObjectRegions.MISSING;
      return value.found()
          ? new Edit(value.start(), value.end(), "<value>" + escape(change.value) + "</value>")
          : new Edit(current.start(), current.end(),
              element(xml, feature, change, indentOf(xml, current.start())));
    }
    if (localized && !written.isEmpty()) {
      // Языка ещё нет: запись встаёт за одноимёнными, как их пишет сама 1С:EDT
      Region last = written.get(written.size() - 1);
      String indent = indentOf(xml, last.start());
      return new Edit(last.end(), last.end(),
          eol(xml) + indent + element(xml, feature, change, indent));
    }
    String indent = indentOf(xml, owner.start()) + INDENT;
    String line = indent + element(xml, feature, change, indent) + eol(xml);
    if (itemId == null && EdtObjectRegions.emptyTag(xml, owner)) {
      String tag = xml.substring(owner.start() + 1, owner.end() - 2).split("\\s", 2)[0];
      return new Edit(owner.end() - 2, owner.end(), ">" + eol(xml) + line + "</" + tag + ">");
    }
    int at = insertionPoint(xml, owner, ownerClass, feature.getName());
    return new Edit(at, at, line);
  }

  /** Описания вида ещё нет: оно встаёт в элемент целиком вместе со свойством. */
  private static Edit newExtInfo(String xml, Item item, EClass extInfo, EStructuralFeature feature,
      FormItemPropertyChangeDto change)
      throws XMLStreamException {
    String indent = indentOf(xml, item.region().start()) + INDENT;
    String eol = eol(xml);
    String block = indent + "<" + EdtFormContent.EXT_INFO + " xsi:type=\"" + TYPE_PREFIX + extInfo.getName() + "\">" + eol
        + indent + INDENT + element(xml, feature, change, indent + INDENT) + eol
        + indent + "</" + EdtFormContent.EXT_INFO + ">" + eol;
    int at = insertionPoint(xml, item.region(), item.eClass(), EdtFormContent.EXT_INFO);
    return new Edit(at, at, block);
  }

  /** Описание записано пустым тегом: раскрывается, чтобы вместить свойство. */
  private static Edit expandedExtInfo(String xml, Region info, EStructuralFeature feature, FormItemPropertyChangeDto change) {
    String indent = indentOf(xml, info.start());
    String eol = eol(xml);
    String openTag = xml.substring(info.start(), info.end() - 2) + ">";
    String block = openTag + eol
        + indent + INDENT + element(xml, feature, change, indent + INDENT) + eol
        + indent + "</" + EdtFormContent.EXT_INFO + ">";
    return new Edit(info.start(), info.end(), block);
  }

  /**
   * Элемент формы по идентификатору.
   *
   * Узлы разбора и участки файла идут в одном порядке, поэтому соответствуют
   * друг другу по номеру.
   */
  private static Item locate(String xml, EdtNode form, EPackage formPackage, EdtModel model, String itemId)
      throws XMLStreamException {
    EClass formClass = formPackage.getEClassifier("Form") instanceof EClass found ? found : null;
    return locate(xml, form, null, formClass, formPackage, model, itemId);
  }

  private static Item locate(String xml, EdtNode owner, Region ownerRegion, EClass ownerClass,
      EPackage formPackage, EdtModel model, String itemId) throws XMLStreamException {
    for (String container : EdtFormContent.ITEM_NODES) {
      List<EdtNode> nodes = owner.list(container);
      if (nodes.isEmpty()) {
        continue;
      }
      List<Region> regions = ownerRegion == null
          ? EdtObjectRegions.properties(xml, container)
          : EdtObjectRegions.nested(xml, ownerRegion, container);
      for (int i = 0; i < nodes.size() && i < regions.size(); i++) {
        EdtNode node = nodes.get(i);
        EClass eClass = itemClass(node, container, ownerClass, formPackage);
        if (itemId.equals(node.property("id"))) {
          return new Item(node, regions.get(i), eClass, EdtFormContent.kindOf(node, container, model));
        }
        Item nested = locate(xml, node, regions.get(i), eClass, formPackage, model, itemId);
        if (nested != null) {
          return nested;
        }
      }
    }
    return null;
  }

  /** Класс элемента: по атрибуту xsi:type, а без него по ссылке владельца. */
  private static EClass itemClass(EdtNode node, String container, EClass ownerClass, EPackage formPackage) {
    String typeName = localName(node.attributes().getOrDefault("xsi:type", ""));
    if (!typeName.isEmpty() && formPackage.getEClassifier(typeName) instanceof EClass found) {
      return found;
    }
    EStructuralFeature reference = ownerClass == null ? null : ownerClass.getEStructuralFeature(container);
    return reference instanceof EReference typed ? typed.getEReferenceType() : null;
  }

  /** Класс описания вида: по записанному xsi:type либо по виду элемента. */
  private static EClass extInfoClass(Item item, EPackage formPackage) {
    for (EdtNode info : item.node().list(EdtFormContent.EXT_INFO)) {
      String typeName = localName(info.attributes().getOrDefault("xsi:type", ""));
      if (formPackage.getEClassifier(typeName) instanceof EClass found) {
        return found;
      }
    }
    String type = item.node().property("type");
    return EdtFormItemProperties.extInfo(formPackage, type.isEmpty() ? item.kind() : type);
  }

  private static String localName(String xsiType) {
    return xsiType.startsWith(TYPE_PREFIX) ? xsiType.substring(TYPE_PREFIX.length()) : xsiType;
  }

  /**
   * Свойство класса под именем конфигуратора: имена совпадают с точностью до
   * регистра. Состав элемента и служебные признаки свойствами не считаются.
   */
  private static EStructuralFeature feature(EClass eClass, String name) {
    if (eClass == null) {
      return null;
    }
    for (EStructuralFeature feature : eClass.getEAllStructuralFeatures()) {
      boolean localized = LOCAL_STRING.equals(feature.getEType().getName());
      if (feature.isTransient() || (!localized && feature.isMany())
          || (!localized && feature instanceof EReference && EdtFormAppearance.kind(feature) == null
              && !EdtFormItemProperties.auxiliaryDataPath(feature))) {
        continue;
      }
      if (feature.getName().equalsIgnoreCase(name)) {
        return feature;
      }
    }
    return null;
  }

  /** Место нового свойства среди записанных: по порядку свойств в схеме. */
  static int insertionPoint(String xml, Region owner, EClass ownerClass, String name)
      throws XMLStreamException {
    List<String> order = new ArrayList<>();
    if (ownerClass != null) {
      for (EStructuralFeature feature : ownerClass.getEAllStructuralFeatures()) {
        order.add(feature.getName());
      }
    }
    int place = order.indexOf(name);
    for (EdtObjectRegions.Child child : EdtObjectRegions.children(xml, owner)) {
      int written = order.indexOf(child.name());
      if (place >= 0 && written > place) {
        return FormItemStructureEdit.lineStart(xml, child.region().start());
      }
    }
    return FormItemStructureEdit.lineStart(xml, xml.lastIndexOf("</", owner.end() - 1));
  }

  /** Разметка свойства в записи EDT. */
  private static String element(String xml, EStructuralFeature feature, FormItemPropertyChangeDto change, String indent) {
    String name = feature.getName();
    if (change.structuredValue != null) {
      return EdtFormAppearance.element(xml, name, change.structuredValue, EdtFormAppearance.kind(feature), indent, eol(xml));
    }
    String value = change.value;
    if (EdtFormItemProperties.auxiliaryDataPath(feature)) {
      return "<" + name + " xsi:type=\"form:DataPath\">" + eol(xml)
          + indent + INDENT + "<segments>" + escape(value) + "</segments>" + eol(xml)
          + indent + "</" + name + ">";
    }
    if (LOCAL_STRING.equals(feature.getEType().getName())) {
      String eol = eol(xml);
      return "<" + name + ">" + eol
          + indent + INDENT + "<key>" + ConfigurationLanguage.current() + "</key>" + eol
          + indent + INDENT + "<value>" + escape(value) + "</value>" + eol
          + indent + "</" + name + ">";
    }
    return "<" + name + ">" + escape(literal(feature, value)) + "</" + name + ">";
  }

  /** Значение в литералах EDT: перечисления и флаги пишутся строго как в схеме. */
  private static String literal(EStructuralFeature feature, String value) {
    if (feature.getEType() instanceof EEnum type) {
      for (EEnumLiteral literal : type.getELiterals()) {
        if (literal.getLiteral().equalsIgnoreCase(value) || literal.getName().equalsIgnoreCase(value)) {
          return literal.getLiteral();
        }
      }
      throw new IllegalArgumentException("У свойства " + feature.getName() + " нет значения " + value);
    }
    String type = feature.getEType().getInstanceClassName();
    if ("boolean".equals(type) || "java.lang.Boolean".equals(type)) {
      if (!"true".equals(value) && !"false".equals(value)) {
        throw new IllegalArgumentException("Свойство " + feature.getName() + " булево, а значение " + value);
      }
      return value;
    }
    if ("int".equals(type) || "java.lang.Integer".equals(type) || "long".equals(type) || "java.lang.Long".equals(type)) {
      try {
        return new BigDecimal(value.trim()).toBigIntegerExact().toString();
      } catch (ArithmeticException | NumberFormatException error) {
        throw new IllegalArgumentException("Свойство " + feature.getName() + " числовое, а значение " + value);
      }
    }
    return value;
  }

  /** Узел свойства уходит вместе со своей строкой. */
  private static Edit removal(String xml, Region current) {
    int from = EdtObjectRegions.lineStart(xml, current.start());
    int to = current.end();
    if (to < xml.length() && xml.charAt(to) == '\r') {
      to++;
    }
    if (to < xml.length() && xml.charAt(to) == '\n') {
      to++;
    }
    return new Edit(from, to, "");
  }

  /** Записанное перечитывается: свойство должно лежать у элемента ровно тем значением. */
  private static void verify(String patched, List<FormItemPropertyChangeDto> changes) throws IOException {
    EdtNode form = EdtObjectReader.parse(patched);
    for (FormItemPropertyChangeDto change : changes) {
      EdtNode item = change.itemId == null ? form : find(form, change.itemId.trim());
      if (item == null) {
        throw new IllegalStateException("После записи в форме нет элемента " + change.itemId);
      }
      if (change.commandSet != null) {
        change.commandSet.verify(item.list("excludedCommands").stream().map(EdtNode::value).toList());
        continue;
      }
      if (change.nestedValue != null) {
        change.nestedValue.verify(FormNestedProperty.read(item, true).get(change.property));
        continue;
      }
      PropertyNode property = propertyNode(item, change.property.trim());
      FormStructuredProperty appearance = property == null ? null : EdtFormAppearance.read(property.node());
      if (appearance != null || change.structuredValue != null) {
        if (!java.util.Objects.equals(change.structuredValue, appearance)) {
          throw new IllegalStateException("После записи не совпало значение свойства " + change.property);
        }
        continue;
      }
      String written = property == null ? null : property.written();
      boolean clearing = change.clearing();
      if (clearing ? written != null && !written.isEmpty() : !sameValue(written, change.value)) {
        throw new IllegalStateException(
            "Свойство " + change.property + " записано как " + written + ", а ожидали " + change.value);
      }
    }
  }

  private static EdtNode find(EdtNode owner, String itemId) {
    for (String container : EdtFormContent.ITEM_NODES) {
      for (EdtNode node : owner.list(container)) {
        if (itemId.equals(node.property("id"))) {
          return node;
        }
        EdtNode nested = find(node, itemId);
        if (nested != null) {
          return nested;
        }
      }
    }
    return null;
  }

  private record PropertyNode(EdtNode owner, EdtNode node) {
    String written() {
      if (EdtFormContent.isAuxiliaryDataPath(node)) {
        return EdtFormContent.segments(node);
      }
      return node.children().isEmpty() ? node.value() : EdtPropertyValues.localized(owner, node.kind());
    }
  }

  /** Запись свойства в элементе или в описании его вида. */
  private static PropertyNode propertyNode(EdtNode item, String property) {
    List<EdtNode> scopes = new ArrayList<>();
    scopes.add(item);
    scopes.addAll(item.list(EdtFormContent.EXT_INFO));
    for (EdtNode scope : scopes) {
      for (EdtNode child : scope.children()) {
        if (!child.kind().equalsIgnoreCase(property)) {
          continue;
        }
        return new PropertyNode(scope, child);
      }
    }
    return null;
  }

  private static boolean sameValue(String written, String expected) {
    if (written == null) {
      return false;
    }
    if (written.equalsIgnoreCase(expected)) {
      return true;
    }
    try {
      return new BigDecimal(written.trim()).compareTo(new BigDecimal(expected.trim())) == 0;
    } catch (NumberFormatException error) {
      return false;
    }
  }

  private static Region first(List<Region> regions) {
    return regions.isEmpty() ? EdtObjectRegions.MISSING : regions.get(0);
  }

  private static String indentOf(String xml, int start) {
    int line = EdtObjectRegions.lineStart(xml, start);
    int end = line;
    while (end < xml.length() && (xml.charAt(end) == ' ' || xml.charAt(end) == '\t')) {
      end++;
    }
    return xml.substring(line, end);
  }

  private static String eol(String xml) {
    return xml.contains("\r\n") ? "\r\n" : "\n";
  }

  private static String required(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Не задано " + field);
    }
    return value.trim();
  }
}
