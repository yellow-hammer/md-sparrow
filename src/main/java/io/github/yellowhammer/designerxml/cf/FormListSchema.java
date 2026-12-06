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
import io.github.yellowhammer.designerxml.cf.XmlTextRegions.Element;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Перенос настроек одного динамического списка между буфером формы и временной схемой СКД. */
public final class FormListSchema {

  private static final String FORM = "http://v8.1c.ru/8.3/xcf/logform";
  private static final String DCS = "http://v8.1c.ru/8.1/data-composition-system/";
  private static final String SETTINGS = DCS + "settings";

  private FormListSchema() {
  }

  /** Буфер Form.xml или ListSettings.dcss. Конструктору запроса достаточно запроса и полей. */
  public record Input(String source, String query, List<String> fields) { }

  /** Схема после правок и исходный буфер для подготовки единой операции Undo в редакторе. */
  public record Edit(String source, String schema) { }

  /** Готовит вариант настроек из эталона схемы текущего формата. */
  public static String create(String attribute, Input input, SchemaVersion version) throws IOException {
    if (input == null || input.fields == null) {
      throw new IllegalArgumentException("Не заданы поля динамического списка.");
    }
    String xml = new String(DcsTemplateScaffold.templateContent(version), StandardCharsets.UTF_8);
    Element root = XmlTextRegions.parse(xml);
    if (input.source != null) {
      var from = listSettings(input.source, attribute);
      xml = variant(root).replace(xml, from, input.source);
    }
    StringBuilder data = new StringBuilder("<dataSource><name>Источник</name><dataSourceType>Local</dataSourceType></dataSource>")
      .append("<dataSet xsi:type=\"DataSetQuery\"><name>Список</name>");
    input.fields.stream().filter(field -> field != null && !field.isBlank()).distinct().map(DcsRead::escape)
      .forEach(field -> data.append("<field xsi:type=\"DataSetFieldField\"><dataPath>").append(field)
        .append("</dataPath><field>").append(field).append("</field></field>"));
    data.append("<dataSource>Источник</dataSource><query>").append(DcsRead.escape(input.query)).append("</query></dataSet>");
    return xml.substring(0, root.openEnd) + data + xml.substring(root.openEnd);
  }

  /** Возвращает новый текст того же буфера, сохраняя остальные реквизиты, комментарии и переводы строк. */
  public static String preview(String attribute, Edit edit) throws IOException {
    if (edit == null || edit.source == null || edit.schema == null) {
      throw new IllegalArgumentException("Не заданы исходные настройки списка или схема.");
    }
    var from = variant(XmlTextRegions.parse(edit.schema));
    return listSettings(edit.source, attribute).replace(edit.source, from, edit.schema);
  }

  private static Scope variant(Element root) throws IOException {
    if (!"DataCompositionSchema".equals(root.local) || !(DCS + "schema").equals(root.namespace)) {
      throw new IOException("Ожидалась схема компоновки данных.");
    }
    return new Scope(root).child("settingsVariant", DCS + "schema").child("settings", SETTINGS);
  }

  private static Scope listSettings(String xml, String attribute) throws IOException {
    var root = new Scope(XmlTextRegions.parse(xml));
    if ("Settings".equals(root.node.local) && SETTINGS.equals(root.node.namespace)) {
      return root;
    }
    if (!"Form".equals(root.node.local) || !FORM.equals(root.node.namespace)) {
      throw new IOException("Ожидалась управляемая форма или настройки списка EDT.");
    }
    return root.child("Attributes", FORM).child("Attribute", FORM, node -> attribute.equals(node.attributes.get("name")))
      .child("Settings", FORM).child("ListSettings", FORM);
  }

  /** Область видимости префиксов нужна и для QName в значениях xsi:type. */
  private record Scope(Element node, Map<String, String> namespaces) {
    Scope(Element root) {
      this(root, root.namespaces);
    }

    Scope child(String name, String uri) throws IOException {
      return child(name, uri, child -> true);
    }

    Scope child(String name, String uri, Predicate<Element> matches) throws IOException {
      var found = node.children(name).stream().filter(child -> uri.equals(child.namespace) && matches.test(child)).toList();
      if (found.size() != 1) {
        throw new IOException("Ожидался один узел " + name + " в настройках динамического списка.");
      }
      var child = found.getFirst();
      var inherited = new LinkedHashMap<>(namespaces);
      inherited.putAll(child.namespaces);
      return new Scope(child, inherited);
    }

    String replace(String xml, Scope from, String source) throws IOException {
      String body = source.substring(from.node.openEnd, from.node.closeStart);
      StringBuilder extra = new StringBuilder();
      for (var binding : from.namespaces.entrySet()) {
        String prefix = binding.getKey();
        String uri = binding.getValue();
        if (uri.equals(namespaces.get(prefix)) || (!prefix.isEmpty() && !body.contains(prefix + ":"))) {
          continue;
        }
        // На временном dcsset:settings можно сохранить исходное пространство непредварённых тегов.
        if (namespaces.containsKey(prefix) && !(prefix.isEmpty() && node.name.contains(":"))) {
          throw new IOException("Конфликт пространств имён настроек списка: " + prefix);
        }
        extra.append(prefix.isEmpty() ? " xmlns" : " xmlns:" + prefix)
          .append("=\"").append(DcsRead.escape(uri).replace("\"", "&quot;")).append('"');
      }
      if (extra.isEmpty() && body.equals(xml.substring(node.openEnd, node.closeStart))) {
        return xml;
      }
      int mark = node.openEnd - (node.empty() ? 2 : 1);
      return xml.substring(0, mark) + extra + ">" + body + "</" + node.name + ">" + xml.substring(node.end);
    }
  }
}
