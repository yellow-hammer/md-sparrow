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

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Снимок формы при заимствовании. Привязки и обработчики предоставляет основная конфигурация. */
public final class BorrowedForm {
  private static final Pattern EMPTY_CONTAINER =
    Pattern.compile("<(ExtendedTooltip|extInfo)( [^<>]*)?>[ \\t]*\\r?\\n[ \\t]*</\\1>");
  private static final Pattern EDT_NAMESPACE = Pattern.compile(" xmlns:(core|schema|xsi)=\"[^\"]*\"");
  private static final Set<String> XML_SECTIONS = Set.of("Commands", "Parameters", "CommandInterface",
    "ReportResult", "DetailsData", "VariantAppearance", "CustomSettingsFolder");
  private static final Set<String> EDT_SECTIONS = Set.of("attributes", "formCommands", "parameters",
    "conditionalAppearance", "extInfo");
  private static final Set<String> EDT_BINDINGS = Set.of("handlers", "dataPath", "commandName",
    "settingsSavedData", "commandParameter", "excludedCommands", "choiceParameterLinks", "typeLink");

  private BorrowedForm() {
  }

  static String designer(String xml) {
    return project(xml, false);
  }

  /**
   * Строит содержимое Form.form, одинаковое для рабочей и базовой формы.
   *
   * @param xml исходная форма 1С:EDT
   * @return представление формы в расширении
   */
  public static String edt(String xml) {
    String result = project(xml, true);
    // Пространства имён, которые требовались только реквизитам или обработчикам, EDT не записывает.
    int start = result.indexOf("<form:Form");
    if (start < 0) {
      return result;
    }
    int end = XmlLines.startTagEnd(result, start);
    String header = result.substring(start, end);
    String rest = result.substring(end);
    String cleaned = EDT_NAMESPACE.matcher(header).replaceAll(match ->
      rest.contains(match.group(1) + ":") ? Matcher.quoteReplacement(match.group()) : "");
    return result.substring(0, start) + cleaned + rest;
  }

  /**
   * Переносит картинки элементов. Модуль формы и настройки реквизитов остаются в основной конфигурации.
   *
   * @param source каталог файлов формы с подкаталогом Items
   * @param target каталог файлов формы расширения
   * @throws IOException при ошибке чтения или записи
   */
  public static void copyItemPictures(Path source, Path target) throws IOException {
    Path items = source.resolve("Items");
    if (!Files.isDirectory(items, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    try (var files = Files.walk(items, 2)) {
      for (Path picture : files.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
          .filter(file -> file.getFileName().toString().matches("[A-Za-z]*Picture\\.[a-zA-Z0-9]+")).toList()) {
        Path copy = target.resolve(source.relativize(picture));
        Files.createDirectories(copy.getParent());
        Files.copy(picture, copy);
      }
    }
  }

  private static String project(String xml, boolean edt) {
    try {
      XMLStreamReader reader = XmlLines.reader(xml);
      try {
        String result = project(xml, edt, reader);
        // У подсказки или расширения поля единственным содержимым мог быть обработчик.
        return EMPTY_CONTAINER.matcher(result).replaceAll("<$1$2/>");
      } finally {
        reader.close();
      }
    } catch (XMLStreamException error) {
      throw new IllegalArgumentException("Не удалось разобрать заимствуемую форму.", error);
    }
  }

  private static String project(String xml, boolean edt, XMLStreamReader reader) throws XMLStreamException {
    String eol = XmlLines.newline(xml);
    StringBuilder result = new StringBuilder();
    int from = 0;
    int depth = 0;
    int body = -1;
    String version = null;
    boolean attributes = false;
    while (reader.hasNext()) {
      int event = reader.next();
      if (event == XMLStreamConstants.END_ELEMENT) {
        if (--depth == 0 && !edt) {
          if (body <= 0 || body > XmlLines.offset(reader) || version == null) {
            throw new IllegalArgumentException("Не удалось прочитать заголовок формы.");
          }
          result.append(xml, from, XmlLines.offset(reader));
          if (!attributes) {
            result.append("\t<Attributes/>").append(eol);
          }
          String content = baseContent(result, body);
          result.append("\t<BaseForm version=\"").append(version).append("\">").append(eol);
          result.append(content);
          result.append("\t</BaseForm>").append(eol);
          from = XmlLines.offset(reader);
        }
        continue;
      }
      if (event != XMLStreamConstants.START_ELEMENT) {
        continue;
      }
      String name = reader.getLocalName();
      int start = XmlLines.offset(reader);
      if (depth == 0) {
        if (!"Form".equals(name)) {
          throw new IllegalArgumentException("Не найдена управляемая форма.");
        }
        version = reader.getAttributeValue(null, "version");
        body = xml.indexOf('\n', XmlLines.startTagEnd(xml, start)) + 1;
        depth++;
        continue;
      }
      // Общие картинки колонок таблицы разрешаются по основной форме. Отдельные файлы картинок сохраняем.
      if (Set.of("HeaderPicture", "ValuesPicture", "headerPicture", "valuesPicture").contains(name)) {
        int end = XmlLines.skipElement(xml, reader);
        String picture = xml.substring(start, end);
        if (picture.contains(">CommonPicture.")) {
          int[] range = XmlLines.wholeLines(xml, start, end, name);
          result.append(xml, from, range[0]);
          from = range[1];
        }
        continue;
      }
      String replacement = edt ? edtReplacement(name, depth, eol) : designerReplacement(name, depth);
      if (replacement == null) {
        depth++;
        continue;
      }
      attributes |= depth == 1 && "Attributes".equals(name);
      int end = XmlLines.skipElement(xml, reader);
      int[] range = XmlLines.wholeLines(xml, start, end, name);
      result.append(xml, from, range[0]);
      if (!replacement.isEmpty()) {
        result.append(xml, range[0], start).append(replacement).append(eol);
      }
      from = range[1];
    }
    return result.append(xml, from, xml.length()).toString();
  }

  /** Сдвигаем разметку, сохраняя продолжения многострочных заголовков и подсказок байт в байт. */
  private static String baseContent(StringBuilder form, int body) throws XMLStreamException {
    String xml = form + "</Form>";
    StringBuilder content = new StringBuilder();
    int from = body;
    boolean afterChild = false;
    XMLStreamReader reader = XmlLines.reader(xml);
    try {
      while (reader.hasNext()) {
        int event = reader.next();
        if (event != XMLStreamConstants.START_ELEMENT && event != XMLStreamConstants.END_ELEMENT) {
          continue;
        }
        int tag = XmlLines.offset(reader);
        boolean opening = event == XMLStreamConstants.START_ELEMENT;
        if (tag >= body && tag < form.length() && (opening || afterChild)) {
          int line = xml.lastIndexOf('\n', tag - 1) + 1;
          if (line >= from && xml.substring(line, tag).isBlank()) {
            content.append(xml, from, line).append('\t');
            from = line;
          }
        }
        afterChild = !opening;
      }
    } finally {
      reader.close();
    }
    return content.append(xml, from, form.length()).toString();
  }

  private static String designerReplacement(String name, int depth) {
    if (depth == 1 && "BaseForm".equals(name)) {
      throw new IllegalArgumentException("Форма уже заимствована.");
    }
    if (name.endsWith("DataPath") || depth == 1 && XML_SECTIONS.contains(name)) {
      return "";
    }
    return switch (name) {
      case "Events", "CommandSet", "ChoiceParameterLinks", "TypeLink" -> "";
      case "CommandName" -> "<CommandName>0</CommandName>";
      case "Attributes" -> depth == 1 ? "<Attributes/>" : null;
      default -> null;
    };
  }

  private static String edtReplacement(String name, int depth, String eol) {
    if (name.endsWith("DataPath") || EDT_BINDINGS.contains(name) || depth == 1 && EDT_SECTIONS.contains(name)) {
      return "";
    }
    if (depth == 1 && "commandInterface".equals(name)) {
      return "<commandInterface>" + eol + "    <navigationPanel/>" + eol
          + "    <commandBar/>" + eol + "  </commandInterface>";
    }
    return null;
  }
}
