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
import io.github.yellowhammer.edt.EdtFormCompositionEdit;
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

    assertThatThrownBy(() -> FormItemStructureEdit.delete(form, version, INHERITED_GROUP_ID))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThatThrownBy(() -> FormCompositionEdit.deleteCommand(form, version, INHERITED_COMMAND))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");
    assertThatThrownBy(() -> FormCompositionEdit.renameAttribute(form, version, "ТабличныйДокумент", "НовыйДокумент"))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("заимствован");

    String id = FormItemStructureEdit.add(form, version, INHERITED_GROUP_ID, null, OWN_ITEM);
    FormItemStructureEdit.delete(form, version, id);
    FormCompositionEdit.addAttribute(form, version, OWN_ATTRIBUTE);
    FormCompositionEdit.renameAttribute(form, version, "РабочийРеквизит", "РеквизитРасширения");
    FormCompositionEdit.deleteAttribute(form, version, "РеквизитРасширения");
    assertThat(savedBase(Files.readString(form))).isEqualTo(savedBase);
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
    EdtFormCompositionEdit.renameAttribute(form, model, "РабочийРеквизит", "РеквизитРасширения");
    EdtFormCompositionEdit.deleteAttribute(form, model, "РеквизитРасширения");
    assertThat(Files.readAllBytes(base)).isEqualTo(originalBase);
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

    assertThat(FormCompositionEdit.addAttribute(designer, SchemaVersion.V2_20, OWN_ATTRIBUTE)).isEqualTo("1000000");
    assertThat(FormCompositionEdit.addCommand(designer, SchemaVersion.V2_20, command)).isEqualTo("1000000");

    Path edt = temp.resolve("Form.form");
    Path base = Files.createDirectories(temp.resolve("BaseForm")).resolve("Form.form");
    String emptyEdtForm = """
      <form:Form xmlns:form="http://g5.1c.ru/v8/dt/form">
      </form:Form>
      """;
    Files.writeString(edt, emptyEdtForm);
    Files.writeString(base, emptyEdtForm);
    EdtModel model = EdtModel.bundled();

    assertThat(EdtFormCompositionEdit.addAttribute(edt, model, OWN_ATTRIBUTE)).isEqualTo("1000000");
    assertThat(EdtFormCompositionEdit.addCommand(edt, model, command)).isEqualTo("1000000");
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
