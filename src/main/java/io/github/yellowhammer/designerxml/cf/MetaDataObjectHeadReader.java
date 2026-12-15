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
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Версия формата и собственные реквизиты описания объекта. */
public final class MetaDataObjectHeadReader {

  private MetaDataObjectHeadReader() {
  }

  /** Значение атрибута version в описании объекта метаданных. */
  public static String readMetaDataObjectVersion(Path file) throws IOException {
    return read(file, false, false).version();
  }

  /** Флаг версии описания или управляемой формы. Форма без версии наследует формат проекта. */
  public static String readFileSchemaFlag(Path file) throws IOException {
    String version = read(file, true, false).version();
    return version.isEmpty() ? "" : toSchemaVersionFlag(version);
  }

  record Header(String version, String type, String name, String uuid) {
  }

  static Header readObject(Path file) throws IOException {
    return read(file, false, true);
  }

  private static Header read(Path file, boolean allowForm, boolean withObject) throws IOException {
    var factory = XMLInputFactory.newFactory();
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    try (var input = Files.newInputStream(file)) {
      var reader = factory.createXMLStreamReader(input);
      try {
        reader.nextTag();
        String root = reader.getLocalName();
        boolean form = allowForm && "Form".equals(root);
        if (!form && !"MetaDataObject".equals(root)) {
          throw new IOException("Неизвестный корневой элемент " + root + " в " + file);
        }
        String version = reader.getAttributeValue(null, "version");
        if (version == null && form) {
          return new Header("", null, null, null);
        }
        if (version == null || version.isBlank()) {
          throw new IOException("В начале файла нет атрибута version у " + root + ".");
        }
        if (!withObject || reader.nextTag() != XMLStreamConstants.START_ELEMENT) {
          return new Header(version.trim(), null, null, null);
        }
        String type = reader.getLocalName();
        String uuid = reader.getAttributeValue(null, "uuid");
        return new Header(version.trim(), type, objectName(reader), uuid);
      } finally {
        reader.close();
      }
    } catch (XMLStreamException error) {
      throw new IOException("Не удалось прочитать формат файла " + file, error);
    }
  }

  /** Только собственное Properties/Name, без имён типов из InternalInfo и подчинённых объектов. */
  private static String objectName(XMLStreamReader reader) throws XMLStreamException {
    int depth = 0;
    boolean properties = false;
    while (reader.hasNext()) {
      int event = reader.next();
      if (event == XMLStreamConstants.START_ELEMENT) {
        String tag = reader.getLocalName();
        if (depth == 0) {
          if ("ChildObjects".equals(tag)) {
            break;
          }
          properties = "Properties".equals(tag);
        } else if (depth == 1 && properties && "Name".equals(tag)) {
          return reader.getElementText().trim();
        }
        depth++;
      } else if (event == XMLStreamConstants.END_ELEMENT && --depth < 0) {
        break;
      }
    }
    return "";
  }

  /**
   * Преобразует {@code "2.20"} в имя enum для CLI ({@code "V2_20"}).
   */
  public static String toSchemaVersionFlag(String metaDataObjectVersion) {
    String v = metaDataObjectVersion.trim();
    if (!v.matches("\\d+(?:\\.\\d+)*")) {
      throw new IllegalArgumentException("Некорректное значение version у MetaDataObject: " + v);
    }
    return "V" + v.replace('.', '_');
  }
}
