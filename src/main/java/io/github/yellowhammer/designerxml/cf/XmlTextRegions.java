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
import org.codehaus.stax2.XMLStreamReader2;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** XML со смещениями для правок без пересериализации файла. */
final class XmlTextRegions {

  private XmlTextRegions() {
  }

  static String generation(String source) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Разметка со смещениями позволяет сохранить незатронутые фрагменты дословно. */
  static Element parse(String xml) throws IOException {
    var factory = new WstxInputFactory();
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    try {
      int bom = xml.startsWith("\uFEFF") ? 1 : 0;
      var reader = (XMLStreamReader2) factory.createXMLStreamReader(new StringReader(xml.substring(bom)));
      var stack = new ArrayDeque<Element>();
      Element root = null;
      try {
        while (reader.hasNext()) {
          switch (reader.next()) {
            case XMLStreamConstants.START_ELEMENT -> {
              int start = Math.toIntExact(reader.getLocationInfo().getStartingCharOffset()) + bom;
              int openEnd = Math.toIntExact(reader.getLocationInfo().getEndingCharOffset()) + bom;
              String prefix = reader.getPrefix();
              String name = prefix == null || prefix.isEmpty() ? reader.getLocalName() : prefix + ":" + reader.getLocalName();
              var node = new Element(reader.getLocalName(), name, reader.getNamespaceURI(),
                reader.getAttributeValue(null, "id"), start, openEnd);
              String xsiType = reader.getAttributeValue("http://www.w3.org/2001/XMLSchema-instance", "type");
              if (xsiType != null) {
                int separator = xsiType.indexOf(':');
                node.type = xsiType.substring(separator + 1);
                node.typeNamespace = reader.getNamespaceURI(separator < 0 ? "" : xsiType.substring(0, separator));
              }
              String nil = reader.getAttributeValue("http://www.w3.org/2001/XMLSchema-instance", "nil");
              node.nil = "true".equals(nil) || "1".equals(nil);
              for (int i = 0; i < reader.getAttributeCount(); i++) {
                if (reader.getAttributeNamespace(i) == null || reader.getAttributeNamespace(i).isEmpty()) {
                  node.attributes.put(reader.getAttributeLocalName(i), reader.getAttributeValue(i));
                }
              }
              for (int i = 0; i < reader.getNamespaceCount(); i++) {
                String key = reader.getNamespacePrefix(i);
                node.namespaces.put(key == null ? "" : key, reader.getNamespaceURI(i));
              }
              if (stack.isEmpty()) {
                root = node;
              } else {
                stack.peek().children.add(node);
              }
              stack.push(node);
            }
            case XMLStreamConstants.END_ELEMENT -> {
              var node = stack.pop();
              node.end = Math.toIntExact(reader.getLocationInfo().getEndingCharOffset()) + bom;
              node.closeStart = node.end == node.openEnd ? node.openEnd
                : Math.toIntExact(reader.getLocationInfo().getStartingCharOffset()) + bom;
            }
            case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
              if (!stack.isEmpty()) {
                stack.peek().text.append(reader.getText());
              }
            }
            case XMLStreamConstants.DTD -> throw new IOException("DTD в XML не поддерживается.");
            default -> { }
          }
        }
      } finally {
        reader.close();
      }
      if (root == null) {
        throw new IOException("Файл XML пуст.");
      }
      return root;
    } catch (XMLStreamException e) {
      throw new IOException("Не удалось прочитать XML: " + e.getMessage(), e);
    }
  }

  static final class Element {
    final String local;
    final String name;
    final String namespace;
    final String id;
    final int start;
    final int openEnd;
    final List<Element> children = new ArrayList<>();
    final StringBuilder text = new StringBuilder();
    final Map<String, String> namespaces = new LinkedHashMap<>();
    final Map<String, String> attributes = new LinkedHashMap<>();
    String type;
    String typeNamespace;
    boolean nil;
    int closeStart;
    int end;

    Element(String local, String name, String namespace, String id, int start, int openEnd) {
      this.local = local;
      this.name = name;
      this.namespace = namespace;
      this.id = id;
      this.start = start;
      this.openEnd = openEnd;
    }

    Element child(String localName) {
      return children.stream().filter(node -> node.local.equals(localName)).findFirst().orElse(null);
    }

    List<Element> children(String localName) {
      return children.stream().filter(node -> node.local.equals(localName)).toList();
    }

    String value(String name) {
      Element element = child(name);
      return element == null ? "" : element.value();
    }

    String value() {
      return text.toString();
    }

    boolean empty() {
      return closeStart == end;
    }
  }
}
