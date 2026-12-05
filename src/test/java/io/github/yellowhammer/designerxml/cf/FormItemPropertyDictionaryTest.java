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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Состав свойств видов элементов формы снимается с модели формата. */
class FormItemPropertyDictionaryTest {

  private static FormItemPropertyDto property(List<FormItemPropertyDto> properties, String name) {
    return properties.stream().filter(p -> name.equals(p.name)).findFirst().orElseThrow(
      () -> new AssertionError("нет свойства " + name));
  }

  @Test
  void отдаётПолныйСоставСвойствПоляВвода() {
    List<FormItemPropertyDto> properties = FormItemPropertyDictionary.forVersion(SchemaVersion.V2_20).get("InputField");

    assertThat(properties).hasSizeGreaterThan(50);
    assertThat(property(properties, "DataPath").kind).isEqualTo("string");
    assertThat(property(properties, "Visible").defaultValue).isEqualTo("true");
    assertThat(property(properties, "Title").kind).isEqualTo("localString");
    assertThat(property(properties, "TitleLocation").values).contains("Auto", "None");
  }

  /**
   * Конфигуратор не пишет свойства со значением по умолчанию, поэтому записанное значение умолчанием
   * быть не может: на формах ssl31 у обычной группы записан {@code Vertical}, а у страницы - наоборот.
   */
  @Test
  void группировкаПоУмолчаниюУГруппыИСтраницыРазная() {
    Map<String, List<FormItemPropertyDto>> dictionary = FormItemPropertyDictionary.forVersion(SchemaVersion.V2_20);

    assertThat(property(dictionary.get("UsualGroup"), "Group").defaultValue).isEqualTo("HorizontalIfPossible");
    assertThat(property(dictionary.get("Page"), "Group").defaultValue).isEqualTo("Vertical");
  }

  @Test
  void составФормыСвойствомНеСчитается() {
    Map<String, List<FormItemPropertyDto>> dictionary = FormItemPropertyDictionary.forVersion(SchemaVersion.V2_20);

    for (Map.Entry<String, List<FormItemPropertyDto>> kind : dictionary.entrySet()) {
      assertThat(kind.getValue()).describedAs(kind.getKey()).noneMatch(
        property -> dictionary.containsKey(property.name)
          || "ChildItems".equals(property.name)
          || "Events".equals(property.name));
    }
  }

  /** Свойства самой формы стоят отдельным видом: у элементов их нет, а умолчания нужны так же. */
  @Test
  void отдаётСоставСвойствСамойФормы() {
    List<FormItemPropertyDto> properties =
      FormItemPropertyDictionary.forVersion(SchemaVersion.V2_20).get(FormItemPropertyDictionary.FORM_KIND);

    assertThat(property(properties, "CommandBarLocation").defaultValue).isEqualTo("Auto");
    assertThat(property(properties, "CommandBarLocation").values).containsExactly("None", "Auto", "Top", "Bottom");
    assertThat(property(properties, "AutoTitle").defaultValue).isEqualTo("true");
    assertThat(property(properties, "SaveDataInSettings").defaultValue).isEqualTo("DontUse");
    assertThat(property(properties, "Title").kind).isEqualTo("localString");
    // Реквизиты, команды и параметры формы - её состав, а не свойства.
    assertThat(properties).extracting(p -> p.name)
      .doesNotContain("Attributes", "Commands", "Parameters", "CommandInterface", "BaseForm", "ChildItems");
  }

  @ParameterizedTest
  @EnumSource(SchemaVersion.class)
  void словарьСобираетсяДляВсехВерсий(SchemaVersion version) {
    Map<String, List<FormItemPropertyDto>> dictionary = FormItemPropertyDictionary.forVersion(version);

    assertThat(dictionary).containsKeys("InputField", "UsualGroup", "Table", "Button", "AutoCommandBar", "Form");
    assertThat(dictionary.get("Form")).extracting(p -> p.name).contains("CommandBarLocation", "AutoTitle");
    assertThat(dictionary.get("UsualGroup")).extracting(p -> p.name).contains("Group", "Title", "Visible");
    List<FormItemPropertyDto> inputs = dictionary.get("InputField");
    FormItemPropertyDto font = property(inputs, "Font");
    FormItemPropertyDto color = property(inputs, "TextColor");
    assertThat(font.kind).isEqualTo("font");
    assertThat(font.values).containsExactlyInAnyOrder("absolute", "style", "system", "auto");
    assertThat(color.kind).isEqualTo("color");
    assertThat(color.values).contains("rgb", "style", "system", "web", "auto");
    boolean extendedAppearance = version.compareTo(SchemaVersion.V2_21) >= 0;
    assertThat(font.fields.contains("lineHeight")).isEqualTo(extendedAppearance);
    assertThat(color.values.contains("palette")).isEqualTo(extendedAppearance);
    FormItemPropertyDto picture = property(inputs, "ChoiceButtonPicture");
    assertThat(picture.kind).isEqualTo("picture");
    assertThat(picture.values).containsExactly("standard", "common");
  }
}
