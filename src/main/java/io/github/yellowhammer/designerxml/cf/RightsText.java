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
  void edit(String object, Map<String, Boolean> changes, boolean byDefault, List<String> order, IntSupplier insertion) {
    Block block = block(object);
    boolean child = object.split("\\.").length > 2;
    Map<String, Boolean> pending = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    pending.putAll(changes);
    List<Right> kept = new ArrayList<>();
    List<Replacement> edits = new ArrayList<>();
    if (block != null) {
      for (Right right : block.rights()) {
        Boolean value = pending.remove(right.name());
        if (value != null && !child && value == byDefault && !right.restricted()) {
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
    if (!child) {
      pending.values().removeIf(value -> value == byDefault);
    }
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
