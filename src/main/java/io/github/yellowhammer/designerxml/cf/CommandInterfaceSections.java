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
import java.util.List;
import java.util.Map;

/** Точечная замена секций CommandInterface.xml и CommandInterface.cmi. */
public final class CommandInterfaceSections {
  private static final List<String> ORDER = List.of(
    "commandsVisibility", "subsystemsVisibility", "commandsPlacement", "commandsOrder", "subsystemsOrder", "groupsOrder");

  private CommandInterfaceSections() {
  }

  /**
   * Применяет все изменения к исходному тексту до записи на диск.
   *
   * @param file файл командного интерфейса
   * @param source исходный текст или пустой документ для нового файла
   * @param edits изменённые секции с отступом и переводом строки, пустая строка удаляет секцию
   * @throws IOException если файл нельзя разобрать или записать
   */
  public static void write(Path file, String source, Map<String, String> edits) throws IOException {
    String xml = source;
    for (var edit : edits.entrySet()) {
      xml = replace(xml, edit.getKey(), edit.getValue());
    }
    if (source.equals(xml)) {
      return;
    }
    var root = root(xml);
    if (root.children.isEmpty() && xml.substring(root.openEnd, root.closeStart).isBlank()
        && !xml.contains("<!--") && xml.indexOf("<?", root.start) < 0
        && root.attributes.keySet().stream().allMatch("version"::equals)) {
      Files.deleteIfExists(file);
      return;
    }
    Files.createDirectories(file.getParent());
    Files.writeString(file, xml);
  }

  static XmlTextRegions.Element root(String xml) throws IOException {
    var root = XmlTextRegions.parse(xml);
    if (!"CommandInterface".equals(root.local)) {
      throw new IOException("Ожидался файл командного интерфейса.");
    }
    return root;
  }

  private static String replace(String xml, String name, String block) throws IOException {
    var root = root(xml);
    var section = root.child(name);
    if (section != null) {
      int start = xml.lastIndexOf('\n', section.start) + 1;
      int end = xml.indexOf('\n', section.end);
      if (end >= 0 && xml.substring(start, section.start).isBlank() && xml.substring(section.end, end).isBlank()) {
        return xml.substring(0, start) + block + xml.substring(end + 1);
      }
      // На той же строке могут быть другие секции, комментарии или конец корня.
      return xml.substring(0, section.start) + block.strip() + xml.substring(section.end);
    }
    if (block.isEmpty()) {
      return xml;
    }
    if (root.empty()) {
      return xml.substring(0, root.openEnd - 2) + ">" + XmlLines.newline(xml) + block
        + "</" + root.name + ">" + xml.substring(root.end);
    }
    int at = root.closeStart;
    for (var next : root.children) {
      if (position(next.local) > position(name)) {
        at = next.start;
        break;
      }
    }
    int start = xml.lastIndexOf('\n', at) + 1;
    if (xml.substring(start, at).isBlank()) {
      return xml.substring(0, start) + block + xml.substring(start);
    }
    return xml.substring(0, at) + block.strip() + xml.substring(at);
  }

  private static int position(String name) {
    return ORDER.indexOf(Character.toLowerCase(name.charAt(0)) + name.substring(1));
  }
}
