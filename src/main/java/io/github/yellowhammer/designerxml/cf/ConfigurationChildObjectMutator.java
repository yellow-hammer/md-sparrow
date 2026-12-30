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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.yellowhammer.designerxml.cf.XmlTextRegions.Element;

/** Меняет только прямые ссылки в составе конфигурации. */
final class ConfigurationChildObjectMutator {

  private ConfigurationChildObjectMutator() {
  }

  private static Element children(String xml) throws IOException {
    Element configuration = XmlTextRegions.parse(xml).child("Configuration");
    Element children = configuration == null ? null : configuration.child("ChildObjects");
    if (children == null) {
      throw new IllegalArgumentException("Не найден состав конфигурации.");
    }
    return children;
  }

  private static Element member(Element children, String tag, String name) {
    var matches = children.children(tag).stream().filter(child -> name.equals(child.value().trim())).toList();
    if (matches.size() != 1) {
      throw new IllegalArgumentException("В составе конфигурации ожидалась одна ссылка на " + tag + "." + name);
    }
    return matches.getFirst();
  }

  static void requireMember(Path configurationXml, String tag, String name) throws IOException {
    member(children(Files.readString(configurationXml, StandardCharsets.UTF_8)), tag, name);
  }

  static void remove(Path configurationXml, String tag, String name) throws IOException {
    String xml = Files.readString(configurationXml, StandardCharsets.UTF_8);
    Element children = children(xml);
    Element entry = member(children, tag, name);
    int[] lines = XmlLines.wholeLines(xml, entry.start, entry.end, tag);
    String updated = xml.substring(0, lines[0]) + xml.substring(lines[1]);
    // Пустой состав расширения платформа пишет одним тегом. Комментарии оставляем на месте.
    if (xml.substring(children.openEnd, entry.start).isBlank()
        && xml.substring(entry.end, children.closeStart).isBlank()) {
      updated = xml.substring(0, children.openEnd - 1) + "/>" + xml.substring(children.end);
    }
    ConfigurationChildObjectAppender.replace(configurationXml, updated);
  }

  static void rename(Path configurationXml, String tag, String oldName, String newName) throws IOException {
    String xml = Files.readString(configurationXml, StandardCharsets.UTF_8);
    Element children = children(xml);
    Element entry = member(children, tag, oldName);
    if (children.children(tag).stream().anyMatch(child -> child != entry && newName.equalsIgnoreCase(child.value().trim()))) {
      throw new IllegalArgumentException(UiLabels.alreadyExists(tag, newName));
    }
    CatalogNameConstraints.check(newName);
    String updated = xml.substring(0, entry.openEnd) + newName + xml.substring(entry.closeStart);
    ConfigurationChildObjectAppender.replace(configurationXml, updated);
  }
}
