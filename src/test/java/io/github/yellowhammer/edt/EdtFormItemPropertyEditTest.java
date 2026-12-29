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
package io.github.yellowhammer.edt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.yellowhammer.designerxml.cf.FormContentDto;
import io.github.yellowhammer.designerxml.cf.FormItemDto;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyChangeDto;
import io.github.yellowhammer.designerxml.cf.FormNestedProperty;
import io.github.yellowhammer.designerxml.cf.FormCommandSelection;
import io.github.yellowhammer.designerxml.cf.FormStructuredProperty;

/**
 * Свойства элементов формы EDT правятся точечно и в записи конфигуратора.
 */
class EdtFormItemPropertyEditTest {

  /** Группа пользовательских настроек формы списка валют. */
  private static final String GROUP_ID = "66";
  /** Кнопка подбора из классификатора в командной панели той же формы. */
  private static final String BUTTON_ID = "44";

  private static EdtModel model;
  private static Path fixture;

  @TempDir
  Path workDir;

  @BeforeAll
  static void locate() throws Exception {
    model = EdtModel.bundled();
    fixture = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src",
        "Catalogs", "Валюты", "Forms", "ФормаСписка", "Form.form");
    assertThat(fixture).exists();
  }

  private Path form() throws IOException {
    Path copy = workDir.resolve("Form.form");
    Files.copy(fixture, copy);
    return copy;
  }

  private static FormItemPropertyChangeDto change(String itemId, String property, String value) {
    FormItemPropertyChangeDto change = new FormItemPropertyChangeDto();
    change.itemId = itemId;
    change.property = property;
    change.value = value;
    return change;
  }

  @Test
  void restoresHiddenFormCommandsAndChecksTheOriginalSet() throws Exception {
    Path file = workDir.resolve("Form.form");
    Files.copy(Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src", "Tasks", "ЗадачаИсполнителя",
        "Forms", "ФормаЗадачи", "Form.form"), file);
    var commands = EdtFormContent.read(file, model).excludedCommands;
    assertThat(commands).contains("Execute", "Activate", "Delete");
    var request = change(null, "CommandSet", null);
    request.commandSet = new FormCommandSelection(commands, List.of("Activate"));
    EdtFormItemPropertyEdit.apply(file, model, List.of(request));
    assertThat(EdtFormContent.read(file, model).excludedCommands).containsExactly("Activate");
    var saved = Files.readString(file);
    assertThatThrownBy(() -> EdtFormItemPropertyEdit.apply(file, model, List.of(request)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readString(file)).isEqualTo(saved);
    request.commandSet = new FormCommandSelection(List.of("Activate"), List.of());
    EdtFormItemPropertyEdit.apply(file, model, List.of(request));
    assertThat(EdtFormContent.read(file, model).excludedCommands).isEmpty();
    request.commandSet = new FormCommandSelection(List.of(), commands);
    EdtFormItemPropertyEdit.apply(file, model, List.of(request));
    assertThat(EdtFormContent.read(file, model).excludedCommands).isEqualTo(commands);
  }

  @Test
  void changesOnlyPresentationOfChoiceAndRejectsAnOutdatedRow() throws Exception {
    Path file = Files.copy(fixture.getParent().resolveSibling("ФормаЭлемента").resolve("Form.form"),
        workDir.resolve("Form.form"));
    String original = Files.readString(file);
    var choice = item(EdtFormContent.read(file, model), "101");
    var fields = choice.nestedProperties.get("ChoiceList");
    assertThat(fields).extracting(FormNestedProperty.Field::name).containsExactly("presentation", "value");
    assertThat(fields.getFirst().detail()).isEqualTo("ru");
    var request = change(choice.id, "ChoiceList", null);
    String title = "Задать <курс> & сумму";
    request.nestedValue = new FormNestedProperty.Change(fields, List.of(title, fields.getLast().value()));
    EdtFormItemPropertyEdit.apply(file, model, List.of(request));
    var written = item(EdtFormContent.read(file, model), "101");
    assertThat(written.choicePresentation).isEqualTo(title);
    assertThat(written.nestedProperties.get("ChoiceList").getLast()).isEqualTo(fields.getLast());
    String saved = Files.readString(file);
    assertThat(saved).isEqualTo(original.replace("вводится вручную", "Задать &lt;курс&gt; &amp; сумму"));
    assertThatThrownBy(() -> EdtFormItemPropertyEdit.apply(file, model, List.of(request)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readString(file)).isEqualTo(saved);
  }

  @Test
  void rejectsInvalidNestedNumberWithoutApplyingOtherChanges() throws Exception {
    Path file = Files.copy(fixture.getParent().resolveSibling("ФормаЭлемента").resolve("Form.form"),
        workDir.resolve("Form.form"));
    String original = Files.readString(file);
    var field = item(EdtFormContent.read(file, model), "6");
    var request = change(field.id, "MinValue", null);
    request.nestedValue = new FormNestedProperty.Change(field.nestedProperties.get("MinValue"), List.of("вчера"));
    var edits = List.of(change(field.id, "Visible", "false"), request);
    assertThatThrownBy(() -> EdtFormItemPropertyEdit.apply(file, model, edits))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readString(file)).isEqualTo(original);
  }

  @Test
  void spreadsheetKeepsBorderColorInThePaletteAfterSaving() throws Exception {
    Path original = EdtSupportRules.sourceRoot(fixture).resolve(
        "DataProcessors/УправлениеПодключениемDSS/Forms/ПодтверждениеПользователя/Form.form");
    Path file = Files.copy(original, workDir.resolve("Form.form"));
    FormItemDto field = item(EdtFormContent.read(file, model), "11");
    assertThat(EdtFormItemProperties.all(model).get(field.type)).extracting(property -> property.name)
        .contains("BorderColor");
    var initial = FormStructuredProperty.color("style", null, "FormBackColor");
    assertThat(field.structuredProperties).containsEntry("BorderColor", initial);
    var edit = change(field.id, "BorderColor", null);
    for (var color : List.of(FormStructuredProperty.color("rgb", "#123400", null), initial)) {
      edit.structuredValue = color;
      EdtFormItemPropertyEdit.apply(file, model, List.of(edit));
      FormItemDto saved = item(EdtFormContent.read(file, model), field.id);
      assertThat(saved.structuredProperties).containsEntry("BorderColor", color);
      assertThat(saved.dataPath).isEqualTo(field.dataPath);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void запретПоставщикаЗащищаетСвойстваФормыОбъектаИОбщейФормы(boolean common) throws Exception {
    Path source = EdtSupportRules.sourceRoot(fixture);
    Path original = common ? source.resolve("CommonForms/ФормаОтчета/Form.form") : fixture;
    for (Path path : List.of(source.resolve("Configuration/Configuration.mdo"),
        EdtSupportRules.rulesFile(original), EdtFormItemStructureEdit.ownerMdo(original), original)) {
      Path copy = workDir.resolve(source.relativize(path));
      Files.createDirectories(copy.getParent());
      Files.copy(path, copy);
    }
    Path file = workDir.resolve(source.relativize(original));
    assertThat(EdtSupportRules.objectState(EdtFormItemStructureEdit.ownerMdo(file))).isEqualTo("locked");
    var edit = common ? change("506", "Picture", null) : change("25", "RowPictureDataPath", null);
    assertThatThrownBy(() -> EdtFormItemPropertyEdit.apply(file, model, List.of(edit)))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("поддержке");
    assertThat(file).hasSameBinaryContentAs(original);

    EdtSupportRules.removeSupport(file, null);
    EdtFormItemPropertyEdit.apply(file, model, List.of(edit));
    var updated = item(EdtFormContent.read(file, model), edit.itemId);
    assertThat(updated.properties).doesNotContainKey(edit.property);
    assertThat(updated.structuredProperties).doesNotContainKey(edit.property);
    assertThat(Files.mismatch(file, original)).isNotEqualTo(-1);
  }

  @Test
  void путьККартинкеСтрокиТаблицыМеняетсяОтдельноОтОсновногоПути() throws Exception {
    Path file = form();
    String key = "RowPictureDataPath";
    var original = item(EdtFormContent.read(file, model), "25");
    assertThat(original.properties).containsEntry(key, "Список.DefaultPicture");
    assertThat(EdtFormItemProperties.all(model, file).get("Table"))
        .anyMatch(spec -> key.equals(spec.name) && "string".equals(spec.kind));
    EdtFormItemPropertyEdit.apply(file, model, List.of(change("25", key, null)));
    assertThat(item(EdtFormContent.read(file, model), "25").properties).doesNotContainKey(key);
    EdtFormItemPropertyEdit.apply(file, model, List.of(change("25", key, "Список.DefaultPicture")));
    var restored = item(EdtFormContent.read(file, model), "25");
    assertThat(restored.properties).isEqualTo(original.properties);
    assertThat(restored.dataPath).isEqualTo(original.dataPath);
  }

  @Test
  void автоотметкаВозвращаетсяКПроверкеИсточникаБезЗаписиЛитералаАвто() throws Exception {
    Path file = Files.copy(fixture.getParent().resolveSibling("ФормаЭлемента").resolve("Form.form"),
        workDir.resolve("Form.form"));
    String before = Files.readString(file);
    String id = EdtFormContent.read(file, model).items.stream()
        .flatMap(group -> group.items.stream())
        .filter(field -> "НаименованиеПолное".equals(field.name)).findFirst().orElseThrow().id;
    String property = "AutoMarkIncomplete";
    for (String mode : List.of("false", "true")) {
      EdtFormItemPropertyEdit.apply(file, model, List.of(change(id, property, mode)));
      assertThat(item(EdtFormContent.read(file, model), id).properties).containsEntry(property, mode);
    }
    EdtFormItemPropertyEdit.apply(file, model, List.of(change(id, property, null)));
    assertThat(Files.readString(file)).isEqualTo(before);
  }

  @Test
  void editsNativeAppearanceWithoutRewritingTheRestOfTheSsl31EdtForm() throws Exception {
    Path file = reportForm();
    String before = Files.readString(file);
    FormStructuredProperty old = item(EdtFormContent.read(file, model), "1012").structuredProperties.get("Font");
    assertThat(old.variant()).isEqualTo("style");
    assertThat(old.reference()).isEqualTo("ВажнаяНадписьШрифт");
    assertThat(old.bold()).isNull();

    FormItemPropertyChangeDto font = change("1012", "Font", null);
    font.structuredValue = new FormStructuredProperty("system", null, "DefaultGUIFont", null,
        new BigDecimal("11"), new BigDecimal("120"), null, false, null, null, null);
    EdtFormItemPropertyEdit.apply(file, model, List.of(font));
    assertThat(item(EdtFormContent.read(file, model), "1012").structuredProperties.get("Font"))
        .isEqualTo(font.structuredValue);
    String eol = before.contains("\r\n") ? "\r\n" : "\n";
    String fontOnly = before.replaceFirst("<font>Style.ВажнаяНадписьШрифт</font>",
        String.join(eol, "<font>System.DefaultGUIFont</font>",
            "          <height>11.0</height>", "          <bold>false</bold>", "          <scale>120</scale>"));
    assertThat(Files.readString(file)).isEqualTo(fontOnly);

    FormItemPropertyChangeDto color = change("1012", "TextColor", null);
    color.structuredValue = FormStructuredProperty.color("rgb", "#123400", null);
    EdtFormItemPropertyEdit.apply(file, model, List.of(color));
    assertThat(item(EdtFormContent.read(file, model), "1012").structuredProperties.get("TextColor"))
        .isEqualTo(color.structuredValue);
    assertThat(Files.readString(file)).contains("<textColor xsi:type=\"core:ColorDef\">", "<red>18</red>", "<green>52</green>");
    EdtFormItemPropertyEdit.apply(file, model, List.of(change("1012", "TextColor", null)));
    assertThat(Files.readString(file)).isEqualTo(fontOnly);
  }

  @Test
  void changesOnlyTheEdtPictureReference() throws Exception {
    Path file = reportForm();
    String before = Files.readString(file);
    FormItemPropertyChangeDto change = change("506", "Picture", null);
    change.structuredValue = FormStructuredProperty.picture("StdPicture.DialogExclamation");

    EdtFormItemPropertyEdit.apply(file, model, List.of(change));

    assertThat(Files.readString(file)).isEqualTo(before.replaceFirst("<picture>CommonPicture\\.СохранитьКак</picture>",
        "<picture>StdPicture.DialogExclamation</picture>"));
    assertThat(item(EdtFormContent.read(file, model), "506").structuredProperties.get("Picture"))
        .isEqualTo(change.structuredValue);
  }

  private Path reportForm() throws IOException {
    Path source = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src", "CommonForms",
        "ФормаОтчета", "Form.form");
    return Files.copy(source, workDir.resolve("Form.form"));
  }

  private static FormItemDto item(FormContentDto content, String id) {
    List<FormItemDto> all = new ArrayList<>();
    collect(content.items, all);
    return all.stream().filter(item -> id.equals(item.id)).findFirst().orElseThrow();
  }

  private static EdtObjectReader.EdtNode findNode(EdtObjectReader.EdtNode owner, String id) {
    for (EdtObjectReader.EdtNode child : owner.children()) {
      if (id.equals(child.property("id")) && !child.name().isEmpty()) {
        return child;
      }
      EdtObjectReader.EdtNode nested = findNode(child, id);
      if (nested != null) {
        return nested;
      }
    }
    return null;
  }

  private static void collect(List<FormItemDto> items, List<FormItemDto> out) {
    for (FormItemDto item : items) {
      out.add(item);
      collect(item.items, out);
    }
  }

  @Test
  void changesFormTitleWithoutRewritingItsChildren() throws Exception {
    Path file = form();
    String before = Files.readString(file);
    EdtFormItemPropertyEdit.apply(file, model, List.of(change(null, "Title", "Новый заголовок формы")));
    var content = EdtFormContent.read(file, model);
    assertThat(content.title).isEqualTo("Новый заголовок формы");
    assertThat(content.properties).containsEntry("Title", content.title);
    EdtFormItemPropertyEdit.apply(file, model, List.of(change(null, "Title", null)));
    assertThat(Files.readString(file)).isEqualTo(before);
  }

  @Test
  void флагЭлементаМеняетсяОднойСтрокой() throws Exception {
    Path form = form();
    List<String> before = Files.readAllLines(form, StandardCharsets.UTF_8);

    EdtFormItemPropertyEdit.apply(form, model, List.of(change(GROUP_ID, "Visible", "false")));

    List<String> after = Files.readAllLines(form, StandardCharsets.UTF_8);
    assertThat(after).hasSameSizeAs(before);
    assertThat(changedLines(before, after)).containsExactly("    <visible>false</visible>");
    assertThat(item(EdtFormContent.read(form, model), GROUP_ID).visible).isFalse();
  }

  @Test
  void свойствоВидаПишетсяВОписаниеВида() throws Exception {
    Path form = form();

    EdtFormItemPropertyEdit.apply(form, model, List.of(change(GROUP_ID, "Group", "Horizontal")));

    String xml = Files.readString(form, StandardCharsets.UTF_8);
    int info = xml.indexOf("<extInfo xsi:type=\"form:UsualGroupExtInfo\">");
    assertThat(info).isPositive();
    assertThat(xml.indexOf("<group>Horizontal</group>", info)).isLessThan(xml.indexOf("</extInfo>", info));
    assertThat(item(EdtFormContent.read(form, model), GROUP_ID).properties).containsEntry("Group", "Horizontal");
  }

  @Test
  void новоеСвойствоВстаётПоПорядкуСхемы() throws Exception {
    Path form = form();

    EdtFormItemPropertyEdit.apply(form, model, List.of(change(BUTTON_ID, "DefaultButton", "true")));

    EdtObjectReader.EdtNode button = findNode(EdtObjectReader.read(form), BUTTON_ID);
    List<String> written = button.children().stream().map(EdtObjectReader.EdtNode::kind).toList();
    assertThat(written).contains("defaultButton");
    // Соседи нового свойства стоят так, как их перечисляет схема кнопки
    List<String> order = new ArrayList<>();
    org.eclipse.emf.ecore.EClass buttonClass =
        (org.eclipse.emf.ecore.EClass) model.packageOf("http://g5.1c.ru/v8/dt/form").getEClassifier("Button");
    buttonClass.getEAllStructuralFeatures().forEach(feature -> order.add(feature.getName()));
    int place = order.indexOf("defaultButton");
    int at = written.indexOf("defaultButton");
    for (int i = 0; i < written.size(); i++) {
      int other = order.indexOf(written.get(i));
      if (other >= 0 && other != place) {
        assertThat(i < at).as(written.get(i)).isEqualTo(other < place);
      }
    }
    assertThat(item(EdtFormContent.read(form, model), BUTTON_ID).properties).containsEntry("DefaultButton", "true");
  }

  @Test
  void заголовокПишетсяПаройЯзыкЗначение() throws Exception {
    Path form = form();

    EdtFormItemPropertyEdit.apply(form, model, List.of(change(BUTTON_ID, "Title", "По справочнику")));

    String xml = Files.readString(form, StandardCharsets.UTF_8);
    String eol = xml.contains("\r\n") ? "\r\n" : "\n";
    int start = xml.indexOf("<id>" + BUTTON_ID + "</id>");
    assertThat(xml.substring(start)).contains(
        "<title>" + eol + "          <key>ru</key>" + eol + "          <value>По справочнику</value>" + eol + "        </title>");
    var button = item(EdtFormContent.read(form, model), BUTTON_ID);
    assertThat(button.title).isEqualTo("По справочнику");
    assertThat(button.properties).containsEntry("Title", button.title);
  }

  @Test
  void пустоеЗначениеУбираетЗапись() throws Exception {
    Path form = form();
    List<String> before = Files.readAllLines(form, StandardCharsets.UTF_8);

    EdtFormItemPropertyEdit.apply(form, model, List.of(change(GROUP_ID, "Visible", "")));

    List<String> after = Files.readAllLines(form, StandardCharsets.UTF_8);
    assertThat(after).hasSize(before.size() - 1);
    assertThat(item(EdtFormContent.read(form, model), GROUP_ID).visible).isNull();
  }

  @Test
  void чужоеСвойствоИЧужойЛитералОтклоняются() throws Exception {
    Path form = form();
    String before = Files.readString(form, StandardCharsets.UTF_8);

    assertThatThrownBy(() -> EdtFormItemPropertyEdit.apply(form, model, List.of(change(GROUP_ID, "Mask", "99"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("нет свойства");
    assertThatThrownBy(() -> EdtFormItemPropertyEdit.apply(form, model, List.of(change(GROUP_ID, "Group", "Sideways"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("нет значения");
    assertThatThrownBy(() -> EdtFormItemPropertyEdit.apply(form, model, List.of(change("999", "Visible", "true"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("нет элемента");
    assertThat(Files.readString(form, StandardCharsets.UTF_8)).isEqualTo(before);
  }

  private static List<String> changedLines(List<String> before, List<String> after) {
    List<String> changed = new ArrayList<>();
    for (int i = 0; i < after.size(); i++) {
      if (!after.get(i).equals(before.get(i))) {
        changed.add(after.get(i));
      }
    }
    return changed;
  }
}
