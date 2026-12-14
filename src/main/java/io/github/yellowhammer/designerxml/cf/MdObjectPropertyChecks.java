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

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** Связанные свойства проверяются вместе, когда все изменения уже наложены на исходный объект. */
final class MdObjectPropertyChecks {

  private MdObjectPropertyChecks() {
  }

  static void check(Path file, MdObjectPropertiesDto before, MdObjectPropertiesDto after) {
    if (before.documentJournal != null && after.documentJournal != null
        && !AdoptedStates.ADOPTED.equals(before.objectBelonging)
        && !before.documentJournal.registeredDocuments.isEmpty()
        && after.documentJournal.registeredDocuments.isEmpty()) {
      throw new IllegalArgumentException("В журнале " + before.internalName + " должен остаться хотя бы один документ.");
    }
    if (before.catalog != null && after.catalog != null) {
      String prefix = "Catalog." + before.internalName + ".StandardAttribute.";
      checkInput(before.catalog, after.catalog, prefix + "Code", before.catalog.codeLength, after.catalog.codeLength, "Код");
      checkInput(before.catalog, after.catalog, prefix + "Description",
        before.catalog.descriptionLength, after.catalog.descriptionLength, "Наименование");
    }
    String oldIndex = before.commonAttribute == null ? null : before.commonAttribute.indexing;
    String index = after.commonAttribute == null ? null : after.commonAttribute.indexing;
    var type = objectType(after);
    if (!Objects.equals(oldIndex, index) || !MdFlatDtoSupport.equalsFlat(objectType(before), type, false)) {
      checkString(file, after.internalName, type, indexed(index));
    }
    checkFields(file, before.attributes, after.attributes, false);
    checkFields(file, before.tabularSections, after.tabularSections, false);
    checkFields(file, before.dimensions, after.dimensions, true);
    checkFields(file, before.resources, after.resources, false);
    checkFields(file, before.addressingAttributes, after.addressingAttributes, false);
  }

  private static void checkInput(MdCatalogPropertiesDto before, MdCatalogPropertiesDto after, String field,
                                 String oldLength, String length, String label) {
    Predicate<String> matches = ref -> ref != null && field.equalsIgnoreCase(ref.trim());
    if (MdTypeDescriptionBridge.decimalOrZero(length).signum() == 0
        && after.inputByString.stream().anyMatch(matches)
        && (!Objects.equals(oldLength, length) || before.inputByString.stream().noneMatch(matches))) {
      throw new IllegalArgumentException("Поле «" + label + "» нулевой длины нельзя использовать для ввода по строке.");
    }
  }

  private static void checkFields(Path file, List<MdNamedPropertyDto> before, List<MdNamedPropertyDto> after,
                                  boolean dimension) {
    if (before == null || after == null) {
      return;
    }
    for (int i = 0; i < after.size(); i++) {
      MdNamedPropertyDto field = after.get(i);
      MdNamedPropertyDto old = i < before.size() ? before.get(i) : null;
      if (field.attributes != null) {
        checkFields(file, old == null ? null : old.attributes, field.attributes, false);
      }
      if (old == null || !Objects.equals(old.indexing, field.indexing)
          || !MdFlatDtoSupport.equalsFlat(old.type, field.type, false)) {
        // Измерение входит в индекс регистра даже при «Не индексировать».
        checkString(file, field.name, field.type, dimension || indexed(field.indexing));
      }
    }
  }

  private static MdTypeDescriptionDto objectType(MdObjectPropertiesDto dto) {
    return switch (dto.kind) {
      case "constant" -> dto.constant.type;
      case "chartOfCharacteristicTypes" -> dto.chartOfCharacteristicTypes.type;
      case "sessionParameter" -> dto.sessionParameter.type;
      case "commonAttribute" -> dto.commonAttribute.type;
      default -> null;
    };
  }

  private static boolean indexed(String indexing) {
    return "INDEX".equals(indexing) || "INDEX_WITH_ADDITIONAL_ORDER".equals(indexing);
  }

  private static void checkString(Path file, String name, MdTypeDescriptionDto type, boolean indexed) {
    if (type == null || type.types == null || !type.types.contains("xs:string")) {
      return;
    }
    var string = type.stringQualifiers;
    BigDecimal length = MdTypeDescriptionBridge.decimalOrZero(string == null ? null : string.length);
    if (indexed && length.signum() == 0) {
      throw new IllegalArgumentException("Для поля " + name + " в индексе нужна ограниченная длина строки.");
    }
    if (string != null && "FIXED".equals(string.allowedLength)
        && length.compareTo(BigDecimal.valueOf(100)) > 0 && limitsFixedLength(file)) {
      throw new IllegalArgumentException("Фиксированная длина строки поля " + name + " не может превышать 100.");
    }
  }

  private static boolean limitsFixedLength(Path file) {
    Path configuration = ConfigurationLanguage.configurationFileOf(file);
    if (configuration == null) {
      return false;
    }
    String mode = XmlElementTextReader.read(configuration, "CompatibilityMode");
    if (mode.isEmpty()) {
      mode = XmlElementTextReader.read(configuration, "ConfigurationExtensionCompatibilityMode");
    }
    return "DontUse".equals(mode) || CompatibilityModes.compare(mode, 8, 2).orElse(-1) >= 0;
  }
}
