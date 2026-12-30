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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.edt.EdtBorrow;
import io.github.yellowhammer.edt.EdtFormCompositionEdit;
import io.github.yellowhammer.edt.EdtFormContent;
import io.github.yellowhammer.edt.EdtFormItemPropertyEdit;
import io.github.yellowhammer.edt.EdtFormItemStructureEdit;
import io.github.yellowhammer.edt.EdtModel;

class AdoptedFormEditTest {
  private static final String COMMON_FORM = "CommonForms/РедактированиеТабличногоДокумента";
  private static final String OWN_ITEM = "{\"label\":\"ДополнительнаяНадпись\"}";
  private static final String INHERITED_GROUP_ID = "91";
  private static final String INHERITED_COMMAND = "ЗаписатьИЗакрыть";
  private static final String OWN_ATTRIBUTE = """
    {"name":"РабочийРеквизит","type":{"types":["xs:string"]}}
    """;

  @TempDir
  Path temp;

  @ParameterizedTest
  @EnumSource(value = SchemaVersion.class, names = {"V2_20", "V2_22"})
  void designerChangesMainFormAndPreservesSavedBase(SchemaVersion version) throws Exception {
    Path source = Path.of(System.getProperty("fixtures.ssl31.root"), "src/cfe/_ДемоРасширение",
      COMMON_FORM, "Ext/Form.xml");
    Path form = Files.copy(source, temp.resolve("Form.xml"));
    if (version == SchemaVersion.V2_22) {
      Files.writeString(form, Files.readString(form).replace("version=\"2.20\"", "version=\"2.22\""));
    }
    String original = Files.readString(form);
    String savedBase = savedBase(original);

    FormCompositionEdit.setAttribute(form, version, "ТабличныйДокумент", "{\"title\":\"В расширении\"}");
    FormItemPropertyEdit.apply(form, version, List.of(hiddenGroup()));
    assertThat(FormContentRead.read(form, version).attributes)
      .anySatisfy(attribute -> assertThat(attribute.title).isEqualTo("В расширении"));
    assertThat(savedBase(Files.readString(form))).isEqualTo(savedBase);

    assertThatThrownBy(() -> FormItemStructureEdit.rename(form, version, INHERITED_GROUP_ID, "ДругаяГруппа"))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThatThrownBy(() -> FormItemStructureEdit.delete(form, version, INHERITED_GROUP_ID))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThatThrownBy(() -> FormCompositionEdit.deleteCommand(form, version, INHERITED_COMMAND))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThatThrownBy(() -> FormCompositionEdit.renameAttribute(form, version, "ТабличныйДокумент", "НовыйДокумент"))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");

    String id = FormItemStructureEdit.add(form, version, INHERITED_GROUP_ID, null, OWN_ITEM);
    FormItemStructureEdit.delete(form, version, id);
    FormCompositionEdit.addAttribute(form, version, OWN_ATTRIBUTE);
    checkBorrowed(FormContentRead.read(form, version));
    FormCompositionEdit.renameAttribute(form, version, "РабочийРеквизит", "РеквизитРасширения");
    FormCompositionEdit.deleteAttribute(form, version, "РеквизитРасширения");
    assertThat(savedBase(Files.readString(form))).isEqualTo(savedBase);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void заимствуетОтдельныеРеквизитыСПривязкамиИЗависимостями(boolean edt) throws Exception {
    Path fixture = edt ? Path.of(System.getProperty("fixtures.ssl31edt.root"))
      : Path.of(System.getProperty("fixtures.ssl31.root"), "src");
    Path source = fixture.resolve(edt ? "ssl31/src" : "cf");
    Path extension = fixture.resolve(edt ? "ssl31._ДемоПустоеРасширение/src" : "cfe/_ДемоПустоеРасширение");
    String config = edt ? "Configuration/Configuration.mdo" : "Configuration.xml";
    Path main = source.resolve(config);
    Path target = temp.resolve(config);
    Files.createDirectories(target.getParent());
    Files.copy(extension.resolve(config), target);
    String order = "Documents/_ДемоЗаказПокупателя";
    Path document = source.resolve(order + (edt ? "/_ДемоЗаказПокупателя.mdo" : ".xml"));
    SchemaVersion version = SchemaVersion.V2_20;
    Path owner = edt ? EdtBorrow.borrowObject(document, target, EdtModel.bundled(), "ФормаДокумента")
      : CfeBorrow.borrowObject(document, target, version, "ФормаДокумента");
    Path form = temp.resolve(order + "/Forms/ФормаДокумента/" + (edt ? "Form.form" : "Ext/Form.xml"));
    Path base = edt ? form.resolveSibling("BaseForm/Form.form") : form;
    String original = Files.readString(source.resolve(temp.relativize(form)));
    String before = Files.readString(form);
    byte[] configBefore = Files.readAllBytes(target);
    byte[] ownerBefore = Files.readAllBytes(owner);
    String name = "КомментарийАдресаДоставки";
    assertThat(BorrowedFormAttribute.borrow(form, target, main, name, version)).isEqualTo("1000001");
    assertThat(Files.readAllBytes(target)).isEqualTo(configBefore);
    assertThat(Files.readAllBytes(owner)).isEqualTo(ownerBefore);
    String link = edt ? "<segments>" + name + "</segments>" : "<DataPath>" + name + "</DataPath>";
    String after = Files.readString(form);
    String snapshot = edt ? Files.readString(base) : savedBase(after);
    assertThat(snapshot).containsOnlyOnce(link).contains("1000001", edt ? "<savedData>true" : "<SavedData>true");
    assertThat(after).contains(link).doesNotContain("Объект.СтатусЗаказа");
    if (edt) {
      assertThat(after).isEqualTo(snapshot);
    }
    String stripped = edt
      ? after.replaceAll("(?s)  <attributes>.*?</attributes>\\R| +<dataPath .*?</dataPath>\\R", "")
      : after.replaceAll("(?s)<Attributes>.*?</Attributes>", "<Attributes/>")
        .replaceAll("\\t+<DataPath>[^<]+</DataPath>\\R", "");
    assertThat(stripped).isEqualTo(before);
    for (String invalid : List.of(name.toLowerCase(java.util.Locale.ROOT), "НетТакогоРеквизита", "Объект.Дата")) {
      assertThatThrownBy(() -> BorrowedFormAttribute.borrow(form, target, main, invalid, version))
        .isInstanceOf(IllegalArgumentException.class);
    }
    assertThat(Files.readString(form)).isEqualTo(after);
    assertThat(BorrowedFormAttribute.borrow(form, target, main, "ВзаимодействиеОснование", version))
      .isEqualTo("1000002");
    assertThat(Files.readString(target)).contains("ЗапланированноеВзаимодействие", "ТелефонныйЗвонок",
      "Встреча", "ЭлектронноеПисьмоВходящее", "ЭлектронноеПисьмоИсходящее");
    assertThat(BorrowedFormAttribute.borrow(form, target, main, "Объект", version)).isEqualTo("1000003");
    assertThat(Files.readString(form)).contains("Объект.СтатусЗаказа", "Объект.СчетаНаОплату.Счет");
    assertThat(Files.readString(owner)).contains("СтатусЗаказа", "СчетаНаОплату", "КонтактноеЛицо")
      .doesNotContain("ДоменноеИмяСервера");
    assertThat(Files.readString(target)).contains("ДенежнаяСуммаНеотрицательная", "_ДемоСтатусыЗаказовПокупателей");
    assertThat(Files.readString(source.resolve(temp.relativize(form)))).isEqualTo(original);
    assertThatThrownBy(() -> BorrowedFormAttribute.borrow(base, target, main, name, version))
      .isInstanceOf(IllegalArgumentException.class);

    String withListOwnerForm = Files.readString(form);
    if (edt) {
      EdtBorrow.borrowObject(document, target, EdtModel.bundled(), "ФормаСписка");
    } else {
      CfeBorrow.borrowObject(document, target, version, "ФормаСписка");
    }
    Path list = temp.resolve(order + "/Forms/ФормаСписка/" + (edt ? "Form.form" : "Ext/Form.xml"));
    assertThat(BorrowedFormAttribute.borrow(list, target, main, "Список", version)).isEqualTo("1000001");
    assertThat(Files.readString(list)).contains("Список.DefaultPicture", "Список.Организация")
      .doesNotContain("CommonPicture.Скрепка");
    assertThat(Files.readString(target)).contains("НаличиеФайлов", "ВладелецПрисоединенныхФайлов");
    if (edt) {
      String settings = "Attributes/Список/ExtInfo/ListSettings.dcss";
      byte[] expected = Files.readAllBytes(source.resolve(temp.relativize(list)).resolveSibling(settings));
      assertThat(Files.readAllBytes(list.resolveSibling(settings))).isEqualTo(expected);
      assertThat(Files.readAllBytes(list.resolveSibling("BaseForm/" + settings))).isEqualTo(expected);
    } else {
      assertThat(Files.readString(list)).containsSubsequence("<DataPath>Список</DataPath>", "<RowPictureDataPath>");
    }
    String option = "_ДемоИспользоватьНесколькоОрганизаций";
    String optionPath = option + (edt ? "/" + option + ".mdo" : ".xml");
    Path functionalOption = temp.resolve("FunctionalOptions").resolve(optionPath);
    Path constant = temp.resolve("Constants").resolve(optionPath);
    assertThat(functionalOption).doesNotExist();
    assertThat(constant).doesNotExist();
    String ownerWithList = Files.readString(owner);
    assertThat(BorrowedFormAttribute.borrow(list, target, main, "Организация", version)).isEqualTo("1000002");
    assertThat(Files.readString(owner)).isEqualTo(ownerWithList);
    String reference = "FunctionalOption." + option;
    String storage = "Constant." + option;
    String configAfter = Files.readString(target);
    assertThat(configAfter).containsOnlyOnce(edt ? reference : "<FunctionalOption>" + option + "</FunctionalOption>")
      .containsOnlyOnce(edt ? storage : "<Constant>" + option + "</Constant>");
    assertThat(Files.readString(functionalOption)).contains(storage).doesNotContain("privilegedGetMode", "PrivilegedGetMode", "<Content>", "<content>");
    if (edt) {
      assertThat(Files.readString(functionalOption)).contains("<location>Checked</location>");
      assertThat(Files.readString(constant)).containsSubsequence("<typeExtension>", "<state>Checked</state>",
        "<type>Boolean</type>");
      assertThat(Files.readString(list)).containsOnlyOnce(reference);
      assertThat(Files.readString(list.resolveSibling("BaseForm/Form.form"))).containsOnlyOnce(reference);
    } else {
      assertThat(Files.readString(constant)).contains("<v8:Type>xs:boolean</v8:Type>");
      assertThat(Files.readString(list)).containsSubsequence(reference, "<BaseForm", reference);
    }
    assertThat(Files.readString(form)).isEqualTo(withListOwnerForm);
  }

  @Test
  void designerInsertsVisibilityBeforeButtonProperties() throws Exception {
    Path source = Path.of(System.getProperty("fixtures.ssl31.root"), "src/cfe/_ДемоРасширение",
      COMMON_FORM, "Ext/Form.xml");
    Path form = Files.copy(source, temp.resolve("Form.xml"));
    String original = Files.readString(source);
    var change = new FormItemPropertyChangeDto();
    change.itemId = "51";
    change.property = "Visible";
    change.value = "false";
    FormItemPropertyEdit.apply(form, SchemaVersion.V2_20, List.of(change));

    String updated = Files.readString(form);
    int position = original.indexOf("<DefaultButton>", original.indexOf("id=\"51\""));
    assertThat(position).isPositive();
    assertThat(updated).isEqualTo(original.substring(0, position) + "<Visible>false</Visible>"
        + original.substring(original.lastIndexOf("</Type>", position) + "</Type>".length()));
  }

  @Test
  void designerDoesNotRenameReferencesInSavedBase() throws Exception {
    Path source = Path.of(System.getProperty("fixtures.ssl31.root"), "src/cfe/_ДемоРасширение",
      COMMON_FORM, "Ext/Form.xml");
    Path form = Files.copy(source, temp.resolve("Form.xml"));
    FormCompositionEdit.addAttribute(form, SchemaVersion.V2_20, OWN_ATTRIBUTE);
    String original = Files.readString(form);
    int start = original.indexOf("<BaseForm");
    String saved = original.substring(start).replace("<DataPath>ТабличныйДокумент</DataPath>",
      "<DataPath>РабочийРеквизит</DataPath>");
    Files.writeString(form, original.substring(0, start) + saved);

    FormCompositionEdit.renameAttribute(form, SchemaVersion.V2_20, "РабочийРеквизит", "РеквизитРасширения");
    assertThat(Files.readString(form)).endsWith(saved);
  }

  @Test
  void designerPropertyEditDoesNotFindItemsPresentOnlyInSavedBase() throws Exception {
    Path source = Path.of(System.getProperty("fixtures.ssl31.root"), "src/cfe/_ДемоРасширение",
      COMMON_FORM, "Ext/Form.xml");
    Path form = Files.copy(source, temp.resolve("Form.xml"));
    String original = Files.readString(form);
    FormTree.Node removed = FormTree.parse(original).item(INHERITED_GROUP_ID);
    String withoutMainItem = original.substring(0, removed.start) + original.substring(removed.end);
    Files.writeString(form, withoutMainItem);

    assertThatThrownBy(() -> FormItemPropertyEdit.apply(form, SchemaVersion.V2_20, List.of(hiddenGroup())))
      .hasMessageContaining(INHERITED_GROUP_ID);
    assertThat(Files.readString(form)).isEqualTo(withoutMainItem);
  }

  @ParameterizedTest
  @ValueSource(strings = {"8.3.27", "8.5.1"})
  void edtEditsExtensionAndRefusesToChangeTheSnapshot(String runtime) throws Exception {
    Path sourceProject = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31._ДемоРасширение");
    Path source = sourceProject.resolve("src").resolve(COMMON_FORM);
    Path directory = Files.createDirectories(temp.resolve("src").resolve(COMMON_FORM));
    Path manifest = Files.createDirectories(temp.resolve("DT-INF")).resolve("PROJECT.PMF");
    Files.writeString(manifest, Files.readString(sourceProject.resolve("DT-INF/PROJECT.PMF"))
      .replaceFirst("(?m)^Runtime-Version: .*$", "Runtime-Version: " + runtime));
    String descriptor = "РедактированиеТабличногоДокумента.mdo";
    Files.copy(source.resolve(descriptor), directory.resolve(descriptor));
    Path form = Files.copy(source.resolve("Form.form"), directory.resolve("Form.form"));
    Path base = Files.createDirectories(directory.resolve("BaseForm")).resolve("Form.form");
    Files.copy(source.resolve("BaseForm/Form.form"), base);
    byte[] originalBase = Files.readAllBytes(base);
    EdtModel model = EdtModel.bundled();

    EdtFormCompositionEdit.setAttribute(form, model, "ТабличныйДокумент", "{\"title\":\"В расширении\"}");
    EdtFormItemPropertyEdit.apply(form, model, List.of(hiddenGroup()));
    assertThat(Files.readString(form)).contains("В расширении");

    assertThatThrownBy(() -> EdtFormItemStructureEdit.rename(form, model, INHERITED_GROUP_ID, "ДругаяГруппа"))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThatThrownBy(() -> EdtFormItemStructureEdit.delete(form, model, INHERITED_GROUP_ID))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThatThrownBy(() -> EdtFormCompositionEdit.deleteCommand(form, model, INHERITED_COMMAND))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThatThrownBy(() -> EdtFormCompositionEdit.renameAttribute(form, model, "ТабличныйДокумент", "НовыйДокумент"))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");

    assertThatThrownBy(() -> EdtFormItemPropertyEdit.apply(base, model, List.of(hiddenGroup())))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("BaseForm");
    assertThatThrownBy(() -> EdtFormCompositionEdit.addAttribute(base, model, OWN_ATTRIBUTE))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("BaseForm");
    assertThatThrownBy(() -> EdtFormItemStructureEdit.add(base, model, null, null, OWN_ITEM))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("BaseForm");

    String id = EdtFormItemStructureEdit.add(form, model, INHERITED_GROUP_ID, null, OWN_ITEM);
    EdtFormItemStructureEdit.delete(form, model, id);
    EdtFormCompositionEdit.addAttribute(form, model, OWN_ATTRIBUTE);
    checkBorrowed(EdtFormContent.read(form, model));
    EdtFormCompositionEdit.renameAttribute(form, model, "РабочийРеквизит", "РеквизитРасширения");
    EdtFormCompositionEdit.deleteAttribute(form, model, "РеквизитРасширения");
    assertThat(Files.readAllBytes(base)).isEqualTo(originalBase);
  }

  private static void checkBorrowed(FormContentDto form) {
    assertThat(form.adopted).isTrue();
    assertThat(form.items).anyMatch(item -> Boolean.TRUE.equals(item.borrowed));
    assertThat(form.attributes).anyMatch(a -> Boolean.TRUE.equals(a.borrowed))
      .anyMatch(a -> "РабочийРеквизит".equals(a.name) && a.borrowed == null);
    assertThat(form.commands).anyMatch(c -> INHERITED_COMMAND.equals(c.name) && Boolean.TRUE.equals(c.borrowed));
  }

  @Test
  void firstExtensionOwnedAttributeAndCommandUseExtensionIds() throws Exception {
    Path designer = temp.resolve("Form.xml");
    Files.writeString(designer, """
      <Form xmlns="http://v8.1c.ru/8.3/xcf/logform" xmlns:v8="http://v8.1c.ru/8.1/data/core"
        xmlns:xs="http://www.w3.org/2001/XMLSchema" version="2.20">
      \t<Attributes/>
      \t<BaseForm version="2.20">
      \t\t<Attributes/>
      \t</BaseForm>
      </Form>
      """);
    String command = """
      {"name":"РабочаяКоманда"}
      """;

    assertThat(FormCompositionEdit.addAttribute(designer, SchemaVersion.V2_20, OWN_ATTRIBUTE)).isEqualTo("1000001");
    assertThat(FormCompositionEdit.addCommand(designer, SchemaVersion.V2_20, command)).isEqualTo("1000001");
    String input = """
      {"input":"ПолеПроверки","dataPath":"РабочийРеквизит"}
      """;
    String missing = input.replace("РабочийРеквизит", "ЧужойРеквизит");
    String before = Files.readString(designer);
    assertThatThrownBy(() -> FormItemStructureEdit.add(designer, SchemaVersion.V2_20, null, null, missing))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("нет реквизита");
    assertThat(Files.readString(designer)).isEqualTo(before);
    String field = FormItemStructureEdit.add(designer, SchemaVersion.V2_20, null, null, input);
    FormItemPropertyChangeDto title = new FormItemPropertyChangeDto();
    title.itemId = field;
    title.property = "Title";
    title.value = "Итог";
    FormItemPropertyEdit.apply(designer, SchemaVersion.V2_20, List.of(title));
    assertThat(Files.readString(designer)).containsSubsequence("<DataPath>", "<Title>",
      "<ExtendedEditMultipleValues>true</ExtendedEditMultipleValues>", "<ContextMenu");

    Path edt = temp.resolve("Form.form");
    Path base = Files.createDirectories(temp.resolve("BaseForm")).resolve("Form.form");
    String emptyEdtForm = """
      <form:Form xmlns:form="http://g5.1c.ru/v8/dt/form">
      </form:Form>
      """;
    Files.writeString(edt, emptyEdtForm);
    Files.writeString(base, emptyEdtForm);
    EdtModel model = EdtModel.bundled();

    assertThat(EdtFormCompositionEdit.addAttribute(edt, model, OWN_ATTRIBUTE)).isEqualTo("1000001");
    assertThat(EdtFormCompositionEdit.addCommand(edt, model, command)).isEqualTo("1000001");
    String beforeEdt = Files.readString(edt);
    assertThatThrownBy(() -> EdtFormItemStructureEdit.add(edt, model, null, null, missing))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("нет реквизита");
    assertThat(Files.readString(edt)).isEqualTo(beforeEdt);
    EdtFormItemStructureEdit.add(edt, model, null, null, input);
    assertThat(Files.readString(edt)).contains("<extendedEditMultipleValues>true</extendedEditMultipleValues>");
    assertThat(Files.readString(base)).isEqualTo(emptyEdtForm);
  }

  private static FormItemPropertyChangeDto hiddenGroup() {
    FormItemPropertyChangeDto change = new FormItemPropertyChangeDto();
    change.itemId = INHERITED_GROUP_ID;
    change.property = "Enabled";
    change.value = "false";
    return change;
  }

  private static String savedBase(String xml) {
    return xml.substring(xml.indexOf("<BaseForm"), xml.indexOf("</BaseForm>") + "</BaseForm>".length());
  }
}
