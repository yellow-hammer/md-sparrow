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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Точечная запись свойств элементов формы на реальной форме выгрузки. */
class FormItemPropertyEditTest {

  private static final SchemaVersion VERSION = SchemaVersion.V2_20;

  @TempDir
  Path tempDir;

  /** Копия формы: тесты правят файл, а фикстура - submodule. */
  private Path form() throws Exception {
    String root = System.getProperty("fixtures.ssl31.root");
    assertThat(root).isNotBlank();
    Path source = Path.of(root, "src", "cf", "Catalogs", "Валюты", "Forms", "ФормаЭлемента", "Ext", "Form.xml");
    assertThat(source).exists();
    Path copy = tempDir.resolve("Form.xml");
    Files.copy(source, copy);
    return copy;
  }

  private static FormItemPropertyChangeDto change(String itemId, String property, String value) {
    FormItemPropertyChangeDto dto = new FormItemPropertyChangeDto();
    dto.itemId = itemId;
    dto.property = property;
    dto.value = value;
    return dto;
  }

  private static FormItemPropertyChangeDto appearance(String name, FormStructuredProperty value) {
    FormItemPropertyChangeDto change = change("1012", name, null);
    change.structuredValue = value;
    return change;
  }

  @Test
  void editsNativeAppearanceWithoutRewritingTheRestOfTheSsl31Form() throws Exception {
    Path file = reportForm();
    String before = text(file);
    FormStructuredProperty old = appearanceOnButton(file, VERSION, "Font");
    assertThat(old.variant()).isEqualTo("style");
    assertThat(old.reference()).isEqualTo("ВажнаяНадписьШрифт");
    assertThat(old.bold()).isNull();
    FormStructuredProperty font = new FormStructuredProperty("system", null, "DefaultGUIFont", null,
      new BigDecimal("10.5"), null, null, false, null, null, null);

    FormItemPropertyEdit.apply(file, VERSION, List.of(appearance("Font", font)));

    assertThat(appearanceOnButton(file, VERSION, "Font")).isEqualTo(font);
    String fontOnly = before.replaceFirst("<Font ref=\"style:ВажнаяНадписьШрифт\" kind=\"StyleItem\"/>",
      "<Font ref=\"sys:DefaultGUIFont\" height=\"10.5\" bold=\"false\" kind=\"WindowsFont\"/>");
    assertThat(text(file)).isEqualTo(fontOnly);

    FormStructuredProperty color = FormStructuredProperty.color("rgb", "#0a1bc3", null);
    FormItemPropertyEdit.apply(file, VERSION, List.of(appearance("TextColor", color)));
    assertThat(appearanceOnButton(file, VERSION, "TextColor")).isEqualTo(color);
    assertThat(text(file)).contains("<TextColor>#0A1BC3</TextColor>");
    FormItemPropertyEdit.apply(file, VERSION, List.of(change("1012", "TextColor", null)));
    assertThat(text(file)).isEqualTo(fontOnly);
  }

  @Test
  void writesAbsoluteFontWithDesignerDefaultsAfterTextColor() throws Exception {
    Path file = reportForm();
    FormItemPropertyEdit.apply(file, VERSION, List.of(change("1012", "Font", null)));
    FormStructuredProperty font = new FormStructuredProperty("absolute", null, null, "Arial",
      BigDecimal.valueOf(12), null, null, true, null, null, null);
    FormItemPropertyEdit.apply(file, VERSION, List.of(appearance("Font", font),
      appearance("TextColor", FormStructuredProperty.color("rgb", "#234567", null))));

    String written = text(file);
    String fontTag = "<Font faceName=\"Arial\" height=\"12\" bold=\"true\" italic=\"false\" underline=\"false\""
      + " strikeout=\"false\" kind=\"Absolute\" scale=\"100\"/>";
    assertThat(written).contains(fontTag);
    assertThat(written.indexOf("<TextColor>#234567</TextColor>")).isBetween(0, written.indexOf(fontTag) - 1);
  }

  @Test
  void advertisesAndValidatesTheFieldsOfTheSelectedDesignerVersion() throws Exception {
    Path file = reportForm();
    String before = text(file);
    FormStructuredProperty font = new FormStructuredProperty("auto", null, null, null, null, null,
      new BigDecimal("1.25"), true, null, null, null);
    assertThatThrownBy(() -> FormItemPropertyEdit.apply(file, VERSION, List.of(appearance("Font", font))))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("форматом формы");
    assertThat(text(file)).isEqualTo(before);

    Files.writeString(file, before.replace("version=\"2.20\"", "version=\"2.21\""));
    FormItemPropertyEdit.apply(file, SchemaVersion.V2_21, List.of(appearance("Font", font)));
    assertThat(appearanceOnButton(file, SchemaVersion.V2_21, "Font")).isEqualTo(font);
    assertThat(text(file)).contains("kind=\"AutoFont\" lineHeight=\"1.25\"");
  }

  @Test
  void changesOnlyTheDesignerPictureReference() throws Exception {
    Path file = reportForm();
    String before = text(file);
    FormItemPropertyChangeDto change = change("506", "Picture", null);
    change.structuredValue = FormStructuredProperty.picture("StdPicture.DialogExclamation");

    FormItemPropertyEdit.apply(file, VERSION, List.of(change));

    assertThat(text(file)).isEqualTo(before.replaceFirst("<xr:Ref>CommonPicture\\.СохранитьКак</xr:Ref>",
      "<xr:Ref>StdPicture.DialogExclamation</xr:Ref>"));
    assertThat(item(FormContentRead.read(file, VERSION), "СохранитьВариантКак").structuredProperties.get("Picture"))
      .isEqualTo(change.structuredValue);
  }

  private FormStructuredProperty appearanceOnButton(Path file, SchemaVersion version, String name) throws Exception {
    return item(FormContentRead.read(file, version), "СдвинутьПериодНазад1").structuredProperties.get(name);
  }

  private Path reportForm() throws Exception {
    Path source = Path.of(System.getProperty("fixtures.ssl31.root"), "src", "cf", "CommonForms", "ФормаОтчета",
      "Ext", "Form.xml");
    return Files.copy(source, tempDir.resolve("Form.xml"));
  }

  private static FormItemDto item(FormContentDto content, String name) {
    return find(content.items, name);
  }

  private static FormItemDto find(List<FormItemDto> items, String name) {
    for (FormItemDto item : items) {
      if (name.equals(item.name)) {
        return item;
      }
      FormItemDto nested = find(item.items, name);
      if (nested != null) {
        return nested;
      }
    }
    return null;
  }

  private static String text(Path form) throws Exception {
    return Files.readString(form, StandardCharsets.UTF_8);
  }

  @Test
  void changesFormTitleWithoutRewritingItsChildren() throws Exception {
    Path file = form();
    String before = text(file);
    FormItemPropertyEdit.apply(file, VERSION, List.of(change(null, "Title", "Новый заголовок формы")));
    assertThat(FormContentRead.read(file, VERSION).title).isEqualTo("Новый заголовок формы");
    assertThat(text(file)).contains("</Title>\r\n\t<UseForFoldersAndItems>Items</UseForFoldersAndItems>");
    FormItemPropertyEdit.apply(file, VERSION, List.of(change(null, "Title", null)));
    assertThat(text(file)).isEqualTo(before);
  }

  @Test
  void changesOnlyTheActiveTranslationInSsl31Tooltip() throws Exception {
    Path file = multilingualForm();
    String before = text(file);

    FormItemPropertyEdit.apply(file, VERSION, List.of(change("488", "ToolTip", "Страна & регион")));

    assertThat(text(file)).isEqualTo(before.replace("<v8:content>Страна адреса</v8:content>",
      "<v8:content>Страна &amp; регион</v8:content>"));
    assertThat(item(FormContentRead.read(file, VERSION), "Страна").properties.get("ToolTip"))
      .isEqualTo("Страна & регион");
  }

  @Test
  void clearingTitlePreservesOtherTranslationsAndFormattingFlag() throws Exception {
    Path file = form();
    FormItemPropertyEdit.apply(file, VERSION, List.of(change("151", "Title", "Русский")));
    String english = "<v8:item><v8:lang>en</v8:lang><v8:content>English</v8:content></v8:item>";
    String added = text(file);
    MdObjectXmlRegions.Region title = FormXmlRegions.findItem(added, "151").properties().get("Title");
    String before = added.substring(0, title.start())
      + added.substring(title.start(), title.end()).replace("<Title formatted=\"false\">",
        "<Title formatted=\"true\">" + english)
      + added.substring(title.end());
    Files.writeString(file, before);

    FormItemPropertyEdit.apply(file, VERSION, List.of(change("151", "Title", null)));

    assertThat(text(file)).isEqualTo(before.replaceFirst(
      "(?s)(</v8:item>)\\r?\\n[\\t ]*<v8:item>\\s*<v8:lang>ru</v8:lang>\\s*<v8:content>Русский</v8:content>\\s*</v8:item>",
      "$1"));
    assertThat(text(file)).contains("<Title formatted=\"true\">" + english);
    assertThat(item(FormContentRead.read(file, VERSION), "ГруппаШапкаРасширеннаяПодсказка").title).isNull();
  }

  @Test
  void appendsTranslationWhenOnlyAnotherLanguageExists() throws Exception {
    Path file = form();
    FormItemPropertyEdit.apply(file, VERSION, List.of(change(null, "Title", "Anglais")));
    String before = text(file).replace("<v8:lang>ru</v8:lang>\r\n\t\t\t<v8:content>Anglais</v8:content>",
      "<v8:lang>en</v8:lang>\r\n\t\t\t<v8:content>Anglais</v8:content>");
    Files.writeString(file, before);

    FormItemPropertyEdit.apply(file, VERSION, List.of(change(null, "Title", "Заголовок")));

    assertThat(text(file)).contains("<v8:lang>en</v8:lang>\r\n\t\t\t<v8:content>Anglais</v8:content>");
    assertThat(FormContentRead.read(file, VERSION).title).isEqualTo("Заголовок");
  }

  @Test
  void changingCommandTooltipPreservesOtherTranslations() throws Exception {
    Path file = multilingualForm();
    String before = text(file);

    FormCompositionEdit.setCommand(file, VERSION, "КомандаОК", "{\"toolTip\":\"Подтвердить & закрыть\"}");

    assertThat(text(file)).isEqualTo(before.replace("<v8:content>Подтвердить изменения и закрыть форму</v8:content>",
      "<v8:content>Подтвердить &amp; закрыть</v8:content>"));
  }

  private Path multilingualForm() throws Exception {
    Path source = Path.of(System.getProperty("fixtures.ssl31.root"), "src", "cf", "DataProcessors",
      "ВводКонтактнойИнформации", "Forms", "ВводАдреса", "Ext", "Form.xml");
    return Files.copy(source, tempDir.resolve("Form.xml"));
  }

  @Test
  void меняетЗаписанноеСвойствоНеТрогаяОстальнойФайл() throws Exception {
    Path form = form();
    String before = text(form);

    FormItemPropertyEdit.apply(form, VERSION, List.of(change("150", "ShowTitle", "true")));

    String after = text(form);
    assertThat(after).contains("<ShowTitle>true</ShowTitle>");
    assertThat(after.replace("<ShowTitle>true</ShowTitle>", "<ShowTitle>false</ShowTitle>")).isEqualTo(before);
    assertThat(item(FormContentRead.read(form, VERSION), "ГруппаШапка").showTitle).isEqualTo("true");
  }

  @Test
  void добавляетНезаписанноеСвойствоПередСоставомЭлемента() throws Exception {
    Path form = form();

    FormItemPropertyEdit.apply(form, VERSION, List.of(change("4", "ReadOnly", "true")));

    assertThat(text(form)).contains(
      "\t\t\t\t\t<ReadOnly>true</ReadOnly>\r\n"
        + "\t\t\t\t\t<ContextMenu name=\"НаименованиеПолноеКонтекстноеМеню\" id=\"23\"/>");
    assertThat(item(FormContentRead.read(form, VERSION), "НаименованиеПолное").readOnly).isTrue();
  }

  /** Подсказка в файле - пустой тег: чтобы дописать свойство, его надо раскрыть. */
  @Test
  void раскрываетПустойТегЭлемента() throws Exception {
    Path form = form();

    FormItemPropertyEdit.apply(form, VERSION, List.of(change("151", "Title", "Подсказка шапки")));

    assertThat(text(form)).contains(
      "\t\t\t<ExtendedTooltip name=\"ГруппаШапкаРасширеннаяПодсказка\" id=\"151\">\r\n"
        + "\t\t\t\t<Title formatted=\"false\">\r\n"
        + "\t\t\t\t\t<v8:item>\r\n"
        + "\t\t\t\t\t\t<v8:lang>ru</v8:lang>\r\n"
        + "\t\t\t\t\t\t<v8:content>Подсказка шапки</v8:content>\r\n"
        + "\t\t\t\t\t</v8:item>\r\n"
        + "\t\t\t\t</Title>\r\n"
        + "\t\t\t</ExtendedTooltip>");
    assertThat(item(FormContentRead.read(form, VERSION), "ГруппаШапкаРасширеннаяПодсказка").title)
      .isEqualTo("Подсказка шапки");
  }

  @Test
  void убираетСвойствоКогдаЗначениеНеЗадано() throws Exception {
    Path form = form();

    FormItemPropertyEdit.apply(form, VERSION, List.of(change("150", "ShowTitle", null)));

    assertThat(text(form)).contains(
      "\t\t\t<Representation>None</Representation>\r\n"
        + "\t\t\t<ExtendedTooltip name=\"ГруппаШапкаРасширеннаяПодсказка\" id=\"151\"/>");
    assertThat(item(FormContentRead.read(form, VERSION), "ГруппаШапка").showTitle).isNull();
  }

  @Test
  void меняетНесколькоСвойствЗаОдинВызов() throws Exception {
    Path form = form();

    FormItemPropertyEdit.apply(form, VERSION, List.of(
      change("150", "ShowTitle", "true"),
      change("150", "Title", "Новая шапка"),
      change("4", "Width", "40")));

    FormContentDto content = FormContentRead.read(form, VERSION);
    assertThat(item(content, "ГруппаШапка").showTitle).isEqualTo("true");
    assertThat(item(content, "ГруппаШапка").title).isEqualTo("Новая шапка");
    assertThat(item(content, "НаименованиеПолное").width).isEqualTo("40");
  }

  @Test
  void значенияПеречисленияСверяетСоСловарём() throws Exception {
    Path form = form();

    FormItemPropertyEdit.apply(form, VERSION, List.of(change("150", "Group", "Horizontal")));
    assertThat(item(FormContentRead.read(form, VERSION), "ГруппаШапка").group).isEqualTo("Horizontal");

    assertThatThrownBy(() -> FormItemPropertyEdit.apply(form, VERSION, List.of(change("150", "Group", "Поперёк"))))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("Vertical");
  }

  @Test
  void неПишетТогоЧегоУВидаЭлементаНет() throws Exception {
    Path form = form();

    assertThatThrownBy(() -> FormItemPropertyEdit.apply(form, VERSION, List.of(change("150", "Mask", "999"))))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("UsualGroup");
    assertThatThrownBy(() -> FormItemPropertyEdit.apply(form, VERSION, List.of(change("150", "name", "Другая"))))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("атрибутом");
    assertThatThrownBy(() -> FormItemPropertyEdit.apply(form, VERSION, List.of(change("4", "Font", "sys:Dialog"))))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("составное");
    assertThatThrownBy(() -> FormItemPropertyEdit.apply(form, VERSION, List.of(change("4", "Width", "широко"))))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("числовое");
  }

  /** Идентификатор уникален среди элементов, но не по всему файлу: у реквизита он может совпасть. */
  @Test
  void ищетТолькоСредиЭлементовФормы() throws Exception {
    Path form = form();

    assertThatThrownBy(() -> FormItemPropertyEdit.apply(form, VERSION, List.of(change("9999", "Visible", "false"))))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessageContaining("9999");
  }
}
