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

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Правит одну языковую строку в свойстве формы, сохраняя исходные теги и остальные переводы. */
final class FormLocalizedProperty {

  private FormLocalizedProperty() {
  }

  static Optional<XmlGranularPatch.Replacement> change(String xml, int start, int end, String value) {
    Property property = read(xml.substring(start, end));
    String language = ConfigurationLanguage.current();
    Entry entry = property.entries.stream().filter(item -> language.equals(item.language)).findFirst().orElse(null);
    if (value == null || value.isEmpty()) {
      if (property.entries.isEmpty() || (entry != null && property.entries.size() == 1)) {
        return Optional.of(remove(xml, start, end));
      }
      return entry == null ? Optional.empty() : Optional.of(remove(xml, start + entry.start, start + entry.end));
    }
    if (entry == null) {
      return Optional.of(append(xml, start, end, property, language, value));
    }
    String eol = XmlGranularPatch.fileEol(xml);
    String escaped = ScaffoldPropertyEdit.escape(XmlGranularPatch.lineBreaks(value, eol));
    if (entry.contentStart == entry.contentClose) {
      return Optional.of(new XmlGranularPatch.Replacement(start + entry.contentOpenEnd - 2,
        start + entry.contentOpenEnd, ">" + escaped + "</" + entry.contentTag + ">"));
    }
    return Optional.of(new XmlGranularPatch.Replacement(start + entry.contentOpenEnd,
      start + entry.contentClose, escaped));
  }

  private static XmlGranularPatch.Replacement append(
    String xml, int start, int end, Property property, String language, String value) {
    Entry last = property.entries.isEmpty() ? null : property.entries.getLast();
    String itemTag = last == null ? "v8:item" : last.tag;
    String langTag = last == null ? "v8:lang" : last.langTag;
    String contentTag = last == null ? "v8:content" : last.contentTag;
    String item = "<" + itemTag + ">"
      + MdCatalogPropertiesGranularSerial.textElement(langTag, language)
      + MdCatalogPropertiesGranularSerial.textElement(contentTag, value)
      + "</" + itemTag + ">";
    String eol = XmlGranularPatch.fileEol(xml);
    if (last == null) {
      String indent = XmlGranularPatch.currentLineIndent(xml, start);
      String inserted = eol + XmlGranularPatch.formatInsertion(xml, indent + "\t", item);
      if (property.openEnd == end - start) {
        return new XmlGranularPatch.Replacement(end - 2, end,
          ">" + inserted + eol + indent + "</" + property.tag + ">");
      }
      String beforeClose = xml.substring(start + property.openEnd, start + property.closingStart);
      return new XmlGranularPatch.Replacement(start + property.openEnd, start + property.openEnd,
        inserted + (beforeClose.contains("\n") ? "" : eol + indent));
    }
    String indent = XmlGranularPatch.currentLineIndent(xml, start + last.start);
    String inserted = xml.substring(start, start + last.start).contains("\n")
      ? eol + XmlGranularPatch.formatInsertion(xml, indent, item) : XmlGranularPatch.lineBreaks(item, eol);
    return new XmlGranularPatch.Replacement(start + last.end, start + last.end, inserted);
  }

  /** Удаляет узел с отступом строки, если он стоял отдельной строкой. */
  static XmlGranularPatch.Replacement remove(String xml, int start, int end) {
    int from = start;
    while (from > 0 && (xml.charAt(from - 1) == ' ' || xml.charAt(from - 1) == '\t')) {
      from--;
    }
    if (from > 0 && xml.charAt(from - 1) == '\n') {
      from--;
      if (from > 0 && xml.charAt(from - 1) == '\r') {
        from--;
      }
    } else {
      from = start;
    }
    return new XmlGranularPatch.Replacement(from, end, "");
  }

  private record Entry(String language, String tag, String langTag, String contentTag, int start, int end,
                       int contentStart, int contentOpenEnd, int contentClose) {
  }

  private record Property(String tag, int openEnd, int closingStart, List<Entry> entries) {
  }

  private static Property read(String element) {
    XMLInputFactory factory = new WstxInputFactory();
    // Фрагмент пользуется префиксами, объявленными у корня формы.
    factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, false);
    try {
      XMLStreamReader reader = factory.createXMLStreamReader(new StringReader(element));
      try {
        reader.nextTag();
        String tag = reader.getLocalName();
        int openEnd = tagEnd(element, offset(reader));
        List<Entry> entries = new ArrayList<>();
        while (reader.nextTag() == XMLStreamConstants.START_ELEMENT) {
          require(reader, "item");
          String itemTag = reader.getLocalName();
          int start = offset(reader);
          reader.nextTag();
          require(reader, "lang");
          String langTag = reader.getLocalName();
          String language = reader.getElementText().trim();
          reader.nextTag();
          require(reader, "content");
          String contentTag = reader.getLocalName();
          int contentStart = offset(reader);
          int contentOpenEnd = tagEnd(element, contentStart);
          while (reader.next() != XMLStreamConstants.END_ELEMENT) {
            if (reader.getEventType() == XMLStreamConstants.START_ELEMENT) {
              throw new XMLStreamException("Вложенный элемент в тексте перевода.");
            }
          }
          int contentClose = offset(reader);
          if (reader.nextTag() != XMLStreamConstants.END_ELEMENT) {
            throw new XMLStreamException("Не завершён блок перевода.");
          }
          entries.add(new Entry(language, itemTag, langTag, contentTag, start, tagEnd(element, offset(reader)),
            contentStart, contentOpenEnd, contentClose));
        }
        return new Property(tag, openEnd, offset(reader), entries);
      } finally {
        reader.close();
      }
    } catch (XMLStreamException e) {
      throw new IllegalArgumentException("Не удалось прочитать переводы свойства формы.", e);
    }
  }

  private static void require(XMLStreamReader reader, String name) throws XMLStreamException {
    if (reader.getEventType() != XMLStreamConstants.START_ELEMENT) {
      throw new XMLStreamException("Нет элемента перевода " + name + ".");
    }
    String tag = reader.getLocalName();
    if (!tag.substring(tag.lastIndexOf(':') + 1).equals(name)) {
      throw new XMLStreamException("Неизвестный элемент перевода " + tag + ".");
    }
  }

  private static int offset(XMLStreamReader reader) {
    return reader.getLocation().getCharacterOffset();
  }

  private static int tagEnd(String xml, int start) {
    char quote = 0;
    for (int i = start; i < xml.length(); i++) {
      char c = xml.charAt(i);
      if (quote != 0) {
        if (c == quote) {
          quote = 0;
        }
      } else if (c == '"' || c == '\'') {
        quote = c;
      } else if (c == '>') {
        return i + 1;
      }
    }
    throw new IllegalArgumentException("Незакрытый XML-тег свойства формы.");
  }
}
