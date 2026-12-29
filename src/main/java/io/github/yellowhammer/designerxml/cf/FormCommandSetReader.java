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

import com.ctc.wstx.stax.WstxInputFactory;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Состав команд формы, таблиц и полей табличного документа.
 *
 * <p>Читается потоком, а не моделью: схема объявляет {@code ExcludedCommand} одиночным узлом, а
 * конфигуратор пишет его столько раз, сколько команд исключено, и разбор моделью оставил бы одну
 * последнюю. Каждую секцию относим только к её непосредственному владельцу.
 */
final class FormCommandSetReader {

  private static final String COMMAND_SET = "CommandSet";
  private static final String EXCLUDED_COMMAND = "ExcludedCommand";

  private FormCommandSetReader() {
  }

  /**
   * @param utf8Xml байты {@code Ext/Form.xml}
   * @param form форма с уже прочитанными элементами
   */
  static void read(byte[] utf8Xml, FormContentDto form) {
    var elements = new java.util.HashMap<String, FormItemDto>();
    collect(form.items, elements);
    XMLInputFactory factory = new WstxInputFactory();
    factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, Boolean.TRUE);
    try {
      XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(utf8Xml));
      try {
        // Глубина: 1 - корень формы, 2 - его прямые потомки. Состав команд поля и таблицы лежит глубже.
        int depth = 0;
        var owners = new java.util.HashMap<Integer, FormItemDto>();
        while (reader.hasNext()) {
          int event = reader.next();
          if (event == XMLStreamConstants.END_ELEMENT) {
            owners.remove(depth);
            depth -= 1;
          } else if (event == XMLStreamConstants.START_ELEMENT) {
            depth += 1;
            if (hasCommandSet(reader.getLocalName())) {
              var item = elements.get(reader.getAttributeValue(null, "name"));
              if (item != null) {
                owners.put(depth, item);
              }
            }
            if (COMMAND_SET.equals(reader.getLocalName()) && (depth == 2 || owners.containsKey(depth - 1))) {
              readCommandSet(reader, depth == 2 ? form.excludedCommands : owners.get(depth - 1).excludedCommands);
              depth -= 1;
            }
          }
        }
      } finally {
        reader.close();
      }
    } catch (XMLStreamException e) {
      throw new IllegalArgumentException("Не удалось прочитать состав команд формы.", e);
    }
  }

  private static boolean hasCommandSet(String type) {
    return "Table".equals(type) || "SpreadSheetDocumentField".equals(type);
  }

  private static void collect(List<FormItemDto> items, java.util.Map<String, FormItemDto> elements) {
    for (FormItemDto item : items) {
      if (hasCommandSet(item.type) && item.name != null) {
        elements.put(item.name, item);
      }
      collect(item.items, elements);
    }
  }

  /** Читает содержимое {@code CommandSet} до его закрывающего тега. */
  private static void readCommandSet(XMLStreamReader reader, List<String> out) throws XMLStreamException {
    while (reader.hasNext()) {
      int event = reader.next();
      if (event == XMLStreamConstants.END_ELEMENT) {
        return;
      }
      if (event == XMLStreamConstants.START_ELEMENT && EXCLUDED_COMMAND.equals(reader.getLocalName())) {
        String text = reader.getElementText();
        if (text != null && !text.isBlank()) {
          out.add(text.trim());
        }
      }
    }
  }
}
