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

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyDictionary.FormItemPropertyDto;
import io.github.yellowhammer.designerxml.cf.FormXmlRegions.FormItemRegion;

import jakarta.xml.bind.JAXBException;

import javax.xml.stream.XMLStreamException;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Точечная запись свойств элементов управляемой формы: правится только сам узел свойства, остальной
 * файл остаётся байт в байт как был.
 *
 * <p>Полная пересборка формы через JAXB непригодна: платформа пишет в файл лишь изменённые свойства,
 * а marshaller записал бы весь состав со значениями по умолчанию.
 */
public final class FormItemPropertyEdit {

  private FormItemPropertyEdit() {
  }

  /**
   * Применяет изменения свойств к {@code Ext/Form.xml}.
   *
   * @param formXml путь к {@code Ext/Form.xml}
   * @param version версия формата выгрузки
   * @param changes изменения; пустой список ничего не делает
   */
  public static void apply(Path formXml, SchemaVersion version, List<FormItemPropertyChangeDto> changes)
    throws IOException, JAXBException {
    OrdinaryForms.refuse(formXml);
    ConfigurationLanguage.with(formXml, () -> {
      applyInLanguage(formXml, version, changes);
      return null;
    });
  }

  private static void applyInLanguage(Path formXml, SchemaVersion version,
    List<FormItemPropertyChangeDto> changes)
    throws IOException, JAXBException {
    if (!Files.isRegularFile(formXml)) {
      throw new IllegalArgumentException("file not found: " + formXml);
    }
    if (changes == null || changes.isEmpty()) {
      return;
    }
    SupportRules.ensureEditable(formXml);
    String xml = Files.readString(formXml, StandardCharsets.UTF_8);
    Map<String, List<FormItemPropertyDto>> dictionary = FormItemPropertyDictionary.forVersion(version);
    List<XmlGranularPatch.Replacement> replacements = new ArrayList<>();
    // У поля конфигуратор выгружает цвет текста перед шрифтом, в том числе при вставке обоих узлов.
    List<FormItemPropertyChangeDto> ordered = changes.stream()
      .sorted(Comparator.comparing(change -> "Font".equals(change.property)))
      .toList();
    for (FormItemPropertyChangeDto change : ordered) {
      replacement(xml, dictionary, change).ifPresent(replacements::add);
    }
    if (replacements.isEmpty()) {
      return;
    }
    String patched = XmlGranularPatch.withoutOverlaps(replacements)
      .map(safe -> XmlGranularPatch.apply(xml, safe))
      .orElseThrow(() -> new IllegalArgumentException("в одном вызове два разных значения одного свойства"));
    byte[] bytes = patched.getBytes(StandardCharsets.UTF_8);
    verify(bytes, version, changes);
    Files.write(formXml, bytes);
  }

  private static Optional<XmlGranularPatch.Replacement> replacement(
    String xml,
    Map<String, List<FormItemPropertyDto>> dictionary,
    FormItemPropertyChangeDto change) throws IOException {
    String itemId = change.itemId == null ? null : required(change.itemId, "itemId");
    String name = required(change.property, "property");
    FormItemRegion item = findItem(xml, itemId);
    FormItemPropertyDto spec = FormItemPropertyDictionary.find(dictionary, item.type(), name)
      .orElseThrow(() -> new IllegalArgumentException(
        "у вида элемента " + item.type() + " нет свойства " + name));
    if (Boolean.TRUE.equals(spec.attribute)) {
      throw new IllegalArgumentException("свойство " + name + " записано атрибутом, точечная запись его не меняет");
    }
    MdObjectXmlRegions.Region current = item.properties().get(name);
    if (change.commandSet != null) {
      String body = change.commandSet.designer(xml, current, item.type(), change);
      if (change.commandSet.excluded().isEmpty()) {
        return current == null ? Optional.empty() : Optional.of(LocalizedPropertyPatch.remove(xml, current.start(), current.end()));
      }
      return Optional.of(current == null ? insertion(xml, item, body) : new XmlGranularPatch.Replacement(
          current.start(), current.end(), XmlGranularPatch.formatReplacementPreservingIndent(xml, current.start(), body)));
    }
    if (change.nestedValue != null && current == null && "UserVisible".equals(name)) {
      FormNestedProperty.checkVisibility(change);
      return Optional.of(insertion(xml, item, "<UserVisible" + FormAppearance.namespace(xml, "xr:Common")
          + "><xr:Common>false</xr:Common></UserVisible>"));
    }
    if (change.nestedValue != null) {
      var patch = FormNestedProperty.designerPatch(xml,
          new io.github.yellowhammer.edt.EdtObjectRegions.Region(item.start(), item.end()), change);
      return Optional.of(new XmlGranularPatch.Replacement(patch.start(), patch.end(), patch.text()));
    }
    // Сброс тоже меняет XML. Вложенное значение нельзя удалять через редактор простых свойств.
    if ("complex".equals(spec.kind)) {
      throw new IllegalArgumentException("свойство " + name + " составное, точечная запись его не меняет");
    }
    boolean appearance = FormStructuredProperty.supportedKind(spec.kind);
    FormStructuredProperty value = change.structuredValue;
    if (value != null && (!appearance || change.value != null)) {
      throw new IllegalArgumentException("Свойство " + name + " не принимает такое составное значение.");
    }
    if (appearance && !change.clearing()) {
      if (value == null && "color".equals(spec.kind)) {
        value = FormAppearance.readColor(change.value);
      }
      if (value == null) {
        throw new IllegalArgumentException("Свойство " + name + " требует составное типизированное значение.");
      }
      value = value.validated(spec.kind, spec.values, spec.fields);
    }
    if (current != null && value != null && "picture".equals(spec.kind)) {
      return Optional.of(FormAppearance.replacePictureReference(xml, current.start(), value));
    }
    boolean localized = "localString".equals(spec.kind) || "formattedString".equals(spec.kind);
    if (localized && current != null) {
      return LocalizedPropertyPatch.change(xml, current.start(), current.end(), change.value);
    }
    if (change.clearing() && (change.value == null || localized || appearance)) {
      return current == null ? Optional.empty() : Optional.of(LocalizedPropertyPatch.remove(xml, current.start(), current.end()));
    }
    String elementXml = value == null ? elementXml(spec, name, change.value)
      : FormAppearance.element(xml, name, spec.kind, value);
    if (current != null) {
      return Optional.of(new XmlGranularPatch.Replacement(
        current.start(),
        current.end(),
        XmlGranularPatch.formatReplacementPreservingIndent(xml, current.start(), elementXml)));
    }
    if (itemId != null && "Visible".equals(name)) {
      // У кнопки платформа пишет CommandName после Visible вопреки порядку в XSD.
      String first = switch (item.type()) {
        case "Button" -> "Type";
        case "InputField", "CheckBoxField", "LabelField" -> "DataPath";
        case "Table" -> "Representation";
        case "UsualGroup", "LabelDecoration" -> "";
        default -> null;
      };
      if (first != null) {
        for (var entry : item.properties().entrySet()) {
          if (!entry.getKey().equals(first)) {
            return Optional.of(insertBeforeProperty(xml, entry.getValue(), elementXml));
          }
        }
      }
    }
    if (itemId == null && "Title".equals(name) && !item.properties().isEmpty()) {
      // Заголовок самой формы конфигуратор выгружает первым, до свойств основного реквизита.
      return Optional.of(insertBeforeProperty(xml, item.properties().values().iterator().next(), elementXml));
    }
    if ("Title".equals(name) && item.properties().containsKey("ExtendedEditMultipleValues")) {
      return Optional.of(insertBeforeProperty(xml, item.properties().get("ExtendedEditMultipleValues"), elementXml));
    }
    if ("TextColor".equals(name) && item.properties().containsKey("Font")) {
      return Optional.of(insertBeforeProperty(xml, item.properties().get("Font"), elementXml));
    }
    return Optional.of(insertion(xml, item, elementXml));
  }

  private static XmlGranularPatch.Replacement insertBeforeProperty(
    String xml, MdObjectXmlRegions.Region anchor, String elementXml) {
    int first = anchor.start();
    String indent = XmlGranularPatch.currentLineIndent(xml, first);
    int start = xml.substring(first - indent.length(), first).equals(indent) ? first - indent.length() : first;
    return new XmlGranularPatch.Replacement(start, start,
      XmlGranularPatch.formatInsertion(xml, indent, elementXml) + XmlGranularPatch.fileEol(xml));
  }

  /** Свойства нет в файле: добавляем узел перед составом элемента, у пустого тега раскрываем сам тег. */
  private static XmlGranularPatch.Replacement insertion(String xml, FormItemRegion item, String elementXml) {
    String eol = XmlGranularPatch.fileEol(xml);
    if (item.emptyTag()) {
      String indent = XmlGranularPatch.currentLineIndent(xml, item.start());
      String body = XmlGranularPatch.formatInsertion(xml, indent + "\t", elementXml);
      return new XmlGranularPatch.Replacement(
        item.startTagEnd() - 1,
        item.end(),
        ">" + eol + body + eol + indent + "</" + item.type() + ">");
    }
    return new XmlGranularPatch.Replacement(
      item.insertPos(),
      item.insertPos(),
      XmlGranularPatch.formatInsertion(xml, item.insertIndent(), elementXml) + eol);
  }

  /** Узел свойства в том виде, в каком его пишет платформа. */
  private static String elementXml(FormItemPropertyDto spec, String name, String value) {
    switch (spec.kind) {
      case "boolean":
        if (!"true".equals(value) && !"false".equals(value)) {
          throw new IllegalArgumentException("свойство " + name + " булево, а значение " + value);
        }
        return MdCatalogPropertiesGranularSerial.textElement(name, value);
      case "number":
        try {
          return MdCatalogPropertiesGranularSerial.textElement(name, new BigDecimal(value.trim()).toPlainString());
        } catch (NumberFormatException e) {
          throw new IllegalArgumentException("свойство " + name + " числовое, а значение " + value);
        }
      case "enum":
        if (spec.values != null && !spec.values.contains(value)) {
          throw new IllegalArgumentException(
            "у свойства " + name + " нет значения " + value + "; возможны " + String.join(", ", spec.values));
        }
        return MdCatalogPropertiesGranularSerial.textElement(name, value);
      case "string":
        return MdCatalogPropertiesGranularSerial.textElement(name, value);
      case "localString":
        return MdCatalogPropertiesGranularSerial.localStringElement(name, value);
      case "formattedString":
        // Признак форматирования платформа пишет всегда; форматированный текст палитра не редактирует.
        return MdCatalogPropertiesGranularSerial.localStringElement(name, value)
          .replaceFirst("^<" + name + ">", "<" + name + " formatted=\"false\">");
      default:
        throw new IllegalArgumentException("свойство " + name + " составное, точечная запись его не меняет");
    }
  }

  private static FormItemRegion findItem(String xml, String itemId) {
    FormItemRegion item;
    try {
      item = FormXmlRegions.findItem(xml, itemId);
    } catch (XMLStreamException e) {
      throw new IllegalArgumentException("не удалось разобрать форму: " + e.getMessage());
    }
    if (item == null) {
      throw new IllegalArgumentException("в форме нет элемента с идентификатором " + itemId);
    }
    return item;
  }

  /**
   * Сверка записанного: форма читается обратно и у каждого изменённого свойства значение то же,
   * что просили. Иначе файл не переписываем.
   */
  private static void verify(byte[] bytes, SchemaVersion version, List<FormItemPropertyChangeDto> changes)
    throws JAXBException {
    FormContentDto content = FormContentRead.read(bytes, version);
    for (FormItemPropertyChangeDto change : changes) {
      Map<String, String> properties = content.properties;
      var nested = content.nestedProperties;
      var commands = content.excludedCommands;
      Map<String, FormStructuredProperty> structured = content.structuredProperties;
      if (change.itemId != null) {
        FormItemDto item = findItem(content.items, change.itemId);
        if (item == null) {
          throw new IllegalStateException("после записи в форме нет элемента " + change.itemId);
        }
        properties = item.properties;
        nested = item.nestedProperties;
        commands = item.excludedCommands;
        structured = item.structuredProperties;
      }
      if (change.commandSet != null) {
        change.commandSet.verify(commands);
        continue;
      }
      if (change.nestedValue != null) {
        change.nestedValue.verify(nested.get(change.property));
        continue;
      }
      String written = properties.get(change.property);
      FormStructuredProperty appearance = structured.get(change.property);
      boolean matches;
      if (change.structuredValue != null) {
        matches = FormAppearance.withDesignerDefaults(change.structuredValue).equals(appearance);
      } else if (appearance != null && change.value != null) {
        matches = appearance.equals(FormAppearance.readColor(change.value));
      } else {
        matches = appearance == null && sameValue(written, change.value);
      }
      if (!matches) {
        throw new IllegalStateException(
          "свойство " + change.property + " записано как " + (appearance == null ? written : appearance)
            + ", а ожидали " + (change.structuredValue == null ? change.value : change.structuredValue));
      }
    }
  }

  /** Пустое значение платформа не пишет вовсе, число пишет без незначащих нулей. */
  private static boolean sameValue(String written, String expected) {
    if (expected == null || expected.isEmpty()) {
      return written == null;
    }
    if (expected.equals(written)) {
      return true;
    }
    return written != null && numeric(written) && numeric(expected)
      && new BigDecimal(written).compareTo(new BigDecimal(expected)) == 0;
  }

  private static boolean numeric(String text) {
    try {
      new BigDecimal(text.trim());
      return true;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  private static FormItemDto findItem(List<FormItemDto> items, String itemId) {
    for (FormItemDto item : items) {
      if (itemId.equals(item.id)) {
        return item;
      }
      FormItemDto nested = findItem(item.items, itemId);
      if (nested != null) {
        return nested;
      }
    }
    return null;
  }

  private static String required(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("обязательное поле не задано: " + field);
    }
    return value;
  }
}
