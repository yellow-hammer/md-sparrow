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
import javax.xml.stream.XMLStreamException;

/** Чтение версии формата из корневого элемента выгрузки. */
public final class MetaDataObjectHeadReader {

  private MetaDataObjectHeadReader() {
  }

  /** Значение атрибута version в описании объекта метаданных. */
  public static String readMetaDataObjectVersion(Path file) throws IOException {
    return readVersion(file, false);
  }

  /** Флаг версии описания или управляемой формы. Форма без версии наследует формат проекта. */
  public static String readFileSchemaFlag(Path file) throws IOException {
    String version = readVersion(file, true);
    return version.isEmpty() ? "" : toSchemaVersionFlag(version);
  }

  private static String readVersion(Path file, boolean allowForm) throws IOException {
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
          return "";
        }
        if (version == null || version.isBlank()) {
          throw new IOException("В начале файла нет атрибута version у " + root + ".");
        }
        return version.trim();
      } finally {
        reader.close();
      }
    } catch (XMLStreamException error) {
      throw new IOException("Не удалось прочитать формат файла " + file, error);
    }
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
