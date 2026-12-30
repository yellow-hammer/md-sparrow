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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Ссылки на владельца в его собственном описании и управляемых формах обоих форматов. */
public final class ObjectSelfReferences {
  private static final Pattern FROM = Pattern.compile("\\sfrom\\s*=\\s*([\"'])(.*?)\\1");
  private final Pattern reference;
  private final Pattern querySource;
  private final String newName;

  private ObjectSelfReferences(String kind, String oldName, String newName) {
    // DocumentRef относится к документу, а DocumentJournal и его типы к другому объекту.
    String otherKinds = CfObjectPathResolver.subdirsByType().keySet().stream()
      .filter(type -> type.startsWith(kind) && !type.equals(kind))
      .map(Pattern::quote).collect(java.util.stream.Collectors.joining("|"));
    String exclude = otherKinds.isEmpty() ? "" : "(?!" + otherKinds + ")";
    reference = Pattern.compile("\\s*(?:cfg:)?" + exclude + Pattern.quote(kind)
      + "[A-Za-z0-9]*\\.(" + Pattern.quote(oldName) + ")(?=\\.|\\s*$)");
    String table = Pattern.quote(kind);
    for (var type : MdObjectAddType.values()) {
      if (type.configurationXmlTag().equals(kind)) {
        table += "|" + Pattern.quote(type.namePrefix());
        break;
      }
    }
    // В ручном запросе имя таблицы может быть русским. Литералы и комментарии пропускаем целиком.
    querySource = Pattern.compile("//[^\\r\\n]*|\"[^\"]*\"|&quot;(?s:.*?)&quot;|"
      + "(?iU:\\b(?:ИЗ|FROM|СОЕДИНЕНИЕ|JOIN)\\s+(?:" + table + ")\\s*\\.\\s*("
      + Pattern.quote(oldName) + ")(?![\\p{L}\\p{N}_]))");
    this.newName = newName;
  }

  /**
   * Меняет только сегмент владельца, сохраняя синонимы, комментарии и строковые значения.
   *
   * @param xml описание объекта с уже изменённым именем
   * @param kind вид объекта в выгрузке
   * @param oldName прежнее имя владельца
   * @param newName новое имя владельца
   * @return описание с обновлёнными ссылками на владельца
   * @throws IOException если описание не удалось разобрать
   * @throws IllegalArgumentException если объект заимствован
   */
  public static String rename(String xml, String kind, String oldName, String newName) throws IOException {
    var root = XmlTextRegions.parse(xml);
    var owner = root.child(kind);
    var properties = owner == null ? null : owner.child("Properties");
    String belonging = properties == null ? root.value("objectBelonging") : properties.value("ObjectBelonging");
    // Проверка конфигурации проходит, но при применении расширения платформа ищет
    // в основе объект с новым именем даже при заполненном ExtendedConfigurationObject.
    if (AdoptedStates.ADOPTED.equals(belonging.trim())) {
      throw new IllegalArgumentException("Нельзя переименовать или скопировать заимствованный объект «" + oldName
        + "». Для нового имени создайте собственный объект расширения.");
    }
    return new ObjectSelfReferences(kind, oldName, newName).rewrite(xml, root);
  }

  /**
   * Правит привязки реквизитов и динамических списков в каталоге форм объекта.
   *
   * @param objectDir каталог объекта после переноса или копирования
   * @param kind вид объекта в выгрузке
   * @param oldName прежнее имя владельца
   * @param newName новое имя владельца
   * @throws IOException если не удалось прочитать или записать форму
   */
  public static void renameInForms(Path objectDir, String kind, String oldName, String newName) throws IOException {
    Path forms = objectDir.resolve("Forms");
    if (!Files.isDirectory(forms)) {
      return;
    }
    var references = new ObjectSelfReferences(kind, oldName, newName);
    try (var files = Files.walk(forms)) {
      for (Path file : files.filter(Files::isRegularFile).toList()) {
        String name = file.getFileName().toString();
        if (!name.equals("Form.form") && !(name.equals("Form.xml") && file.getParent().endsWith("Ext"))) {
          continue;
        }
        String xml = Files.readString(file);
        if (xml.contains("." + oldName)) {
          String updated = references.rewrite(xml, XmlTextRegions.parse(xml));
          if (!updated.equals(xml)) {
            Files.writeString(file, updated);
          }
        }
      }
    }
  }

  private String rewrite(String xml, XmlTextRegions.Element root) {
    var result = new StringBuilder(xml);
    replace(root, null, xml, result);
    return result.toString();
  }

  private void replace(XmlTextRegions.Element node, String parentType, String xml, StringBuilder result) {
    // Обратный обход сохраняет смещения ещё не обработанных фрагментов.
    if (!node.children.isEmpty()) {
      for (var child : node.children.reversed()) {
        if (child.local.equals("QueryText") || child.local.equals("queryText")) {
          replaceQuerySource(node, child, xml, result);
        } else {
          replace(child, node.type, xml, result);
        }
      }
    } else if (isReference(node, parentType)) {
      replaceReference(xml, result, node.openEnd, node.closeStart);
    }
    // Конфигуратор хранит источник характеристик в атрибуте, 1C:EDT в тексте узла.
    if (node.local.equals("CharacteristicValues") || node.local.equals("CharacteristicTypes")) {
      var from = FROM.matcher(xml).region(node.start, node.openEnd);
      if (from.find()) {
        replaceReference(xml, result, from.start(2), from.end(2));
      }
    }
  }

  private void replaceReference(String xml, StringBuilder result, int start, int end) {
    var match = reference.matcher(xml).region(start, end);
    if (match.lookingAt()) {
      result.replace(match.start(1), match.end(1), newName);
    }
  }

  /** У динамического списка запрос и основная таблица должны ссылаться на один источник. */
  private void replaceQuerySource(XmlTextRegions.Element settings, XmlTextRegions.Element query,
                                  String xml, StringBuilder result) {
    String table = settings.value(query.local.equals("QueryText") ? "MainTable" : "mainTable");
    if (!reference.matcher(table).lookingAt()) {
      return;
    }
    var matches = querySource.matcher(xml).region(query.openEnd, query.closeStart).results().toList();
    for (var match : matches.reversed()) {
      if (match.start(1) >= 0) {
        result.replace(match.start(1), match.end(1), newName);
      }
    }
  }

  private static boolean isReference(XmlTextRegions.Element node, String parentType) {
    if ("DesignTimeRef".equals(node.type) || "MDObjectRef".equals(node.type)) {
      return true;
    }
    return switch (node.local) {
      case "value" -> "ReferenceValue".equals(parentType);
      case "Field", "field", "DataPath", "inputByString", "Type", "types", "MainTable", "mainTable",
           "characteristicValues", "characteristicTypes", "ObjectField", "objectField", "TypeField", "typeField",
           "ValueField", "valueField", "MainAddressingAttribute", "mainAddressingAttribute", "basedOn",
           "extDimensionAccountingFlags", "accountingFlags", "dataLockFields", "registerDimension",
           "leadingRegisterData", "dimensions", "baseCalculationTypes", "displaced", "tables", "subsystems",
           "MainDataCompositionSchema", "mainDataCompositionSchema", "ChoiceForm", "choiceForm" -> true;
      default -> (node.local.startsWith("Default") || node.local.startsWith("default")) && node.local.endsWith("Form");
    };
  }
}
