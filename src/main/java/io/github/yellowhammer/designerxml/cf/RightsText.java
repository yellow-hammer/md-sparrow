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

import io.github.yellowhammer.designerxml.cf.XmlGranularPatch.Replacement;
import io.github.yellowhammer.designerxml.cf.XmlTextRegions.Element;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntSupplier;

/** Общая разметка Rights.xml и Rights.rights. Правки используют смещения исходного XML. */
final class RightsText {

  record Right(String name, boolean value, Element node) {

    boolean restricted() {
      return node.child("restrictionByCondition") != null;
    }

    List<Map<String, Object>> restrictions() {
      List<Map<String, Object>> out = new ArrayList<>();
      for (Element rule : node.children("restrictionByCondition")) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("fields", rule.children("field").stream().map(field -> field.value().trim()).toList());
        item.put("condition", rule.value("condition"));
        out.add(item);
      }
      return out;
    }
  }

  record Block(String name, Element node, List<Right> rights) {
  }

  private final String text;
  private final Element root;
  private final Map<String, Block> blocks = new LinkedHashMap<>();
  private final List<Replacement> patches = new ArrayList<>();

  RightsText(String text) throws IOException {
    this.text = text;
    root = XmlTextRegions.parse(text);
    if (!"Rights".equals(root.name)) {
      throw new IllegalArgumentException("Файл прав без корневого элемента Rights.");
    }
    for (Element object : root.children("object")) {
      String name = object.value("name").trim();
      if (name.isEmpty() || object.children("name").size() != 1 || block(name) != null) {
        throw new IllegalArgumentException("В файле прав пустое или повторяющееся имя объекта: " + name);
      }
      List<Right> rights = new ArrayList<>();
      var names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      for (Element node : object.children("right")) {
        String right = node.value("name").trim();
        if (right.isEmpty() || !names.add(right)
          || node.children("name").size() != 1 || node.children("value").size() != 1) {
          throw new IllegalArgumentException("Неоднозначное право объекта " + name + ": " + right);
        }
        rights.add(new Right(right, bool(node.child("value")), node));
      }
      blocks.put(name.toLowerCase(Locale.ROOT), new Block(name, object, rights));
    }
  }

  List<Block> blocks() {
    return List.copyOf(blocks.values());
  }

  Block block(String object) {
    return blocks.get(object.toLowerCase(Locale.ROOT));
  }

  private static boolean bool(Element node) {
    return switch (node.value().trim()) {
      case "true", "1" -> true;
      case "false", "0" -> false;
      default -> throw new IllegalArgumentException("Некорректное значение в файле прав: " + node.value());
    };
  }

  boolean flag(String name) {
    Element node = root.child(name);
    return node != null && bool(node);
  }

  void setFlag(String name, boolean value) {
    Element node = root.child(name);
    if (node == null) {
      throw new IllegalArgumentException("В файле прав нет флага " + name);
    }
    if (bool(node) != value) {
      patches.add(new Replacement(node.openEnd, node.closeStart, Boolean.toString(value)));
    }
  }

  /** Изменение значения не затрагивает ограничения, комментарии и прочую разметку права. */
  void edit(String object, Map<String, Boolean> changes, Boolean byDefault, List<String> order, IntSupplier insertion) {
    Block block = block(object);
    Map<String, Boolean> pending = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    pending.putAll(changes);
    List<Right> kept = new ArrayList<>();
    List<Replacement> edits = new ArrayList<>();
    if (block != null) {
      for (Right right : block.rights()) {
        Boolean value = pending.remove(right.name());
        if (value != null && value.equals(byDefault) && !right.restricted()) {
          edits.add(remove(right.node()));
          continue;
        }
        kept.add(right);
        if (value != null && value != right.value()) {
          Element node = right.node().child("value");
          edits.add(new Replacement(node.openEnd, node.closeStart, value.toString()));
        }
      }
    }
    pending.values().removeIf(value -> value.equals(byDefault));
    if (kept.isEmpty() && pending.isEmpty()) {
      if (block != null) {
        patches.add(remove(block.node()));
      }
      return;
    }
    patches.addAll(edits);
    if (!pending.isEmpty()) {
      addRights(object, pending, order, insertion, kept);
    }
  }

  private void addRights(String object, Map<String, Boolean> pending, List<String> order,
                         IntSupplier insertion, List<Right> kept) {
    Block block = block(object);
    String eol = XmlLines.newline(text);
    StringBuilder added = new StringBuilder();
    List<String> names = new ArrayList<>(pending.keySet());
    names.sort(Comparator.comparingInt(order::indexOf));
    for (String name : names) {
      String right = "\t\t<right>" + eol
        + "\t\t\t<name>" + escapeXml(name) + "</name>" + eol
        + "\t\t\t<value>" + pending.get(name) + "</value>" + eol
        + "\t\t</right>" + eol;
      if (block == null) {
        added.append(right);
      } else {
        int at = lineStart(block.node().closeStart);
        for (Right next : kept) {
          if (order.indexOf(next.name()) > order.indexOf(name)) {
            at = lineStart(next.node().start);
            break;
          }
        }
        patches.add(new Replacement(at, at, right));
      }
    }
    if (block == null) {
      int at = insertion.getAsInt();
      String xml = "\t<object>" + eol + "\t\t<name>" + escapeXml(object) + "</name>" + eol
        + added + "\t</object>" + eol;
      patches.add(new Replacement(at, at, xml));
    }
  }

  List<RoleRightsFile.Template> templates() {
    return root.children("restrictionTemplate").stream()
      .map(node -> new RoleRightsFile.Template(node.value("name"), node.value("condition"))).toList();
  }

  /** Существующие блоки меняем по имени, не пересобирая права и условия их применения. */
  void setTemplates(List<RoleRightsFile.Template> templates) {
    var pending = new LinkedHashMap<String, RoleRightsFile.Template>();
    var names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    for (var item : templates) {
      if (item == null || item.name() == null || item.name().isBlank() || item.condition() == null
          || item.condition().isBlank()) {
        throw new IllegalArgumentException("Укажите имя и текст шаблона ограничения.");
      }
      String name = item.name().split("\\(", 2)[0].trim();
      if (!name.matches("[\\p{L}_][\\p{L}_\\p{Nd}]*") || !names.add(name)) {
        throw new IllegalArgumentException("Некорректное или повторяющееся имя шаблона: " + name);
      }
      pending.put(item.name(), item);
    }
    String eol = XmlLines.newline(text);
    for (Element node : root.children("restrictionTemplate")) {
      String signature = node.value("name");
      var item = pending.remove(signature);
      if (item == null) {
        String name = signature.split("\\(", 2)[0].trim();
        if (!names.contains(name)) {
          var call = java.util.regex.Pattern.compile("(?iu)#\\s*" + java.util.regex.Pattern.quote(name)
            + "(?![\\p{L}\\p{Nd}_])");
          boolean used = root.children("object").stream()
            .anyMatch(block -> call.matcher(text.substring(block.start, block.end)).find())
            || templates.stream().anyMatch(other -> call.matcher(other.condition()).find());
          if (used) {
            throw new IllegalArgumentException("Шаблон «" + name + "» используется в ограничениях доступа.");
          }
        }
        patches.add(remove(node));
      } else if (!node.value("condition").equals(item.condition())) {
        Element condition = node.child("condition");
        if (condition == null) {
          throw new IllegalArgumentException("У шаблона нет условия: " + signature);
        }
        patches.add(new Replacement(condition.start, condition.end,
          "<condition>" + conditionXml(item.condition(), eol) + "</condition>"));
      }
    }
    if (!pending.isEmpty()) {
      if (root.empty()) {
        throw new IllegalArgumentException("В файле прав нет секции для шаблонов.");
      }
      StringBuilder added = new StringBuilder();
      for (var item : pending.values()) {
        added.append("\t<restrictionTemplate>").append(eol)
          .append("\t\t<name>").append(escapeXml(item.name())).append("</name>").append(eol)
          .append("\t\t<condition>").append(conditionXml(item.condition(), eol)).append("</condition>").append(eol)
          .append("\t</restrictionTemplate>").append(eol);
      }
      int at = lineStart(root.closeStart);
      patches.add(new Replacement(at, at, added.toString()));
    }
  }

  Right right(String object, String name) {
    Block block = block(object);
    return block == null ? null : block.rights().stream()
      .filter(item -> name.equalsIgnoreCase(item.name())).findFirst().orElse(null);
  }

  void editRestrictions(String object, String name, List<ObjectRights.Restriction> rows) {
    Right right = right(object, name);
    if (right == null) {
      throw new IllegalArgumentException("Не найдено право " + name);
    }
    String eol = XmlLines.newline(text);
    List<Element> originals = right.node().children("restrictionByCondition");
    var used = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    var kept = new TreeSet<Integer>();
    StringBuilder added = new StringBuilder();
    for (ObjectRights.Restriction row : rows) {
      if (row == null || row.condition() == null || row.condition().isBlank() || row.fields() == null) {
        throw new IllegalArgumentException("Заполните условие ограничения.");
      }
      StringBuilder fields = new StringBuilder();
      if (row.fields().isEmpty() && !used.add("")) {
        throw new IllegalArgumentException("Для прочих полей уже задано условие.");
      }
      for (String field : row.fields()) {
        if (field == null || field.isBlank() || !used.add(field)) {
          throw new IllegalArgumentException("Пустое или повторное поле ограничения.");
        }
        fields.append("\t\t\t\t<field>").append(escapeXml(field)).append("</field>").append(eol);
      }
      if (row.index() == null) {
        added.append("\t\t\t<restrictionByCondition>").append(eol).append(fields)
          .append("\t\t\t\t<condition>").append(conditionXml(row.condition(), eol)).append("</condition>").append(eol)
          .append("\t\t\t</restrictionByCondition>").append(eol);
        continue;
      }
      if (row.index() < 0 || row.index() >= originals.size() || !kept.add(row.index())) {
        throw new IllegalArgumentException("Состав ограничений изменился. Откройте права заново.");
      }
      Element rule = originals.get(row.index());
      Element condition = rule.child("condition");
      if (condition == null || condition.empty() || !condition.children.isEmpty() || rule.children("condition").size() != 1) {
        throw new IllegalArgumentException("Нестандартное условие. Откройте файл прав роли.");
      }
      var old = rule.children("field");
      if (!old.stream().map(field -> field.value().trim()).toList().equals(row.fields())) {
        for (Element field : old) {
          patches.add(remove(field));
        }
        int at = lineStart(condition.start);
        patches.add(new Replacement(at, at, fields.toString()));
      }
      if (!condition.value().equals(row.condition())) {
        patches.add(new Replacement(condition.openEnd, condition.closeStart, conditionXml(row.condition(), eol)));
      }
    }
    for (int i = 0; i < originals.size(); i++) {
      if (!kept.contains(i)) {
        patches.add(remove(originals.get(i)));
      }
    }
    if (!added.isEmpty()) {
      int at = lineStart(right.node().closeStart);
      patches.add(new Replacement(at, at, added.toString()));
    }
  }

  private static String conditionXml(String value, String eol) {
    return escapeXml(value.replace("\r\n", "\n")).replace("\n", eol);
  }

  String updated() {
    return XmlGranularPatch.apply(text, patches);
  }

  /** Новые объекты располагаются перед шаблонами ограничений. */
  int afterBlocks() {
    if (root.empty()) {
      throw new IllegalArgumentException("В файле прав нет секции для объектов.");
    }
    Element template = root.child("restrictionTemplate");
    return lineStart(template == null ? root.closeStart : template.start);
  }

  int lineStart(int position) {
    int start = text.lastIndexOf('\n', position - 1) + 1;
    return text.substring(start, position).isBlank() ? start : position;
  }

  private Replacement remove(Element node) {
    int next = text.indexOf('\n', node.end);
    int end = next >= 0 && text.substring(node.end, next).isBlank() ? next + 1 : node.end;
    return new Replacement(lineStart(node.start), end, "");
  }

  private static String escapeXml(String value) {
    return value
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;");
  }
}
