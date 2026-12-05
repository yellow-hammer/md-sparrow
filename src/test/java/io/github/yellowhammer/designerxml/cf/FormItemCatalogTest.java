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
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.edt.EdtFormContent;
import io.github.yellowhammer.edt.EdtFormItemStructureEdit;
import io.github.yellowhammer.edt.EdtModel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Все предлагаемые виды записываются и читаются на поддерживаемых схемах. */
class FormItemCatalogTest {

  @TempDir
  Path temp;

  @ParameterizedTest
  @EnumSource(SchemaVersion.class)
  void designerCatalogMatchesWritableKinds(SchemaVersion version) throws Exception {
    Path form = temp.resolve("Form.xml");
    Files.writeString(form, GoldenScaffold.generateFormContent(version));
    List<FormItemKind.Option> options = FormItemKind.available(version, null);
    assertThat(options).extracting(FormItemKind.Option::type)
      .contains("SearchStringAddition", "SearchControlAddition", "ViewStatusAddition");
    String id = FormItemStructureEdit.add(form, version, null, null, allKinds(options).toString());
    checkKinds(FormContentRead.read(form, version), options, true);
    FormItemStructureEdit.delete(form, version, id);
    assertThat(Files.readString(form)).isEqualTo(GoldenScaffold.generateFormContent(version));
  }

  @ParameterizedTest
  @ValueSource(strings = {"8.3.17", "8.3.20", "8.3.27", "8.5.1"})
  void edtCatalogMatchesWritableKinds(String version) throws Exception {
    Path fixture = Path.of("src", "test", "resources", "edt-forms-platform", version, "Формы");
    Path manifest = temp.resolve("DT-INF/PROJECT.PMF");
    Files.createDirectories(manifest.getParent());
    Files.copy(fixture.resolve("DT-INF/PROJECT.PMF"), manifest);
    String relative = "src/Catalogs/Спр/Forms/Форма/Form.form";
    Path form = temp.resolve(relative);
    Files.createDirectories(form.getParent());
    String before = Files.readString(fixture.resolve(relative)).replace("<form:Form xmlns:form",
      "<form:Form xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xmlns:form");
    Files.writeString(form, before);
    EdtModel model = EdtModel.bundled();
    List<FormItemKind.Option> options = EdtFormItemStructureEdit.itemKinds(form, model);
    assertThat(options).extracting(FormItemKind.Option::type).contains("UsualGroup", "InputField", "Button", "Table");
    assertThat(options).extracting(FormItemKind.Option::type)
      .contains("SearchStringAddition", "SearchControlAddition", "ViewStatusAddition");
    String id = EdtFormItemStructureEdit.add(form, model, null, null, allKinds(options).toString());
    checkKinds(EdtFormContent.read(form, model), options, false);
    EdtFormItemStructureEdit.delete(form, model, id);
    assertThat(Files.readString(form)).isEqualTo(before);
  }

  @Test
  void oldSchemaRefusesUnknownKindWithoutWriting() throws Exception {
    Path form = temp.resolve("Form.xml");
    String before = GoldenScaffold.generateFormContent(SchemaVersion.V2_10);
    Files.writeString(form, before);
    assertThat(FormItemKind.available(SchemaVersion.V2_10, null))
      .extracting(FormItemKind.Option::type).doesNotContain("PDFDocumentField", "RowActionsPanel", "SelectedItemsActionsPanel");
    assertThat(FormItemKind.available(SchemaVersion.V2_22, null))
      .extracting(FormItemKind.Option::type)
      .contains("PDFDocumentField", "RepresentableDocumentField", "RowActionsPanel", "SelectedItemsActionsPanel");
    assertThatThrownBy(() -> FormItemStructureEdit.add(form, SchemaVersion.V2_10, null, null,
      item("PDFDocumentField", "Файл").toString())).hasMessageContaining("PDFDocumentField");
    assertThat(Files.readString(form)).isEqualTo(before);
  }

  @Test
  void designerChangesAndTracksStandaloneAdditionSource() throws Exception {
    Path form = temp.resolve("Form.xml");
    Path real = Path.of(System.getProperty("fixtures.ssl31.root"), "src", "cf", "Catalogs", "Валюты", "Forms",
      "ФормаСписка", "Ext", "Form.xml");
    Files.copy(real, form);
    String before = Files.readString(form);
    JsonObject element = item("SearchStringAddition", "ОтдельныйПоиск");
    element.addProperty("additionSource", "Валюты");
    String id = FormItemStructureEdit.add(form, SchemaVersion.V2_20, null, null, element.toString());
    assertThat(findById(FormContentRead.read(form, SchemaVersion.V2_20), id).additionSource).isEqualTo("Валюты");
    String added = Files.readString(form);
    assertThatThrownBy(() -> FormItemStructureEdit.bind(form, SchemaVersion.V2_20, id, "НеТаблица"))
      .hasMessageContaining("НеТаблица");
    assertThat(Files.readString(form)).isEqualTo(added);
    String table = FormItemStructureEdit.add(form, SchemaVersion.V2_20, null, null, item("Table", "ИсточникПоиска").toString());
    FormItemStructureEdit.bind(form, SchemaVersion.V2_20, id, "ИсточникПоиска");
    FormItemStructureEdit.rename(form, SchemaVersion.V2_20, table, "НовыйИсточник");
    assertThat(findById(FormContentRead.read(form, SchemaVersion.V2_20), id).additionSource).isEqualTo("НовыйИсточник");
    FormItemStructureEdit.delete(form, SchemaVersion.V2_20, id);
    FormItemStructureEdit.delete(form, SchemaVersion.V2_20, table);
    assertThat(Files.readString(form)).isEqualTo(before);
  }

  @Test
  void edtChangesAndTracksStandaloneAdditionSource() throws Exception {
    Path form = temp.resolve("Form.form");
    Path real = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src", "Catalogs", "Валюты",
      "Forms", "ФормаСписка", "Form.form");
    Files.copy(real, form);
    String before = Files.readString(form);
    EdtModel model = EdtModel.bundled();
    JsonObject element = item("SearchControlAddition", "ОтдельноеУправлениеПоиском");
    element.addProperty("additionSource", "Валюты");
    String id = EdtFormItemStructureEdit.add(form, model, null, null, element.toString());
    assertThat(findById(EdtFormContent.read(form, model), id).additionSource).isEqualTo("Валюты");
    String added = Files.readString(form);
    assertThatThrownBy(() -> EdtFormItemStructureEdit.bind(form, model, id, "НеТаблица"))
      .hasMessageContaining("НеТаблица");
    assertThat(Files.readString(form)).isEqualTo(added);
    String table = EdtFormItemStructureEdit.add(form, model, null, null, item("Table", "ИсточникПоиска").toString());
    EdtFormItemStructureEdit.bind(form, model, id, "ИсточникПоиска");
    EdtFormItemStructureEdit.rename(form, model, table, "НовыйИсточник");
    assertThat(findById(EdtFormContent.read(form, model), id).additionSource).isEqualTo("НовыйИсточник");
    EdtFormItemStructureEdit.delete(form, model, id);
    EdtFormItemStructureEdit.delete(form, model, table);
    assertThat(Files.readString(form)).isEqualTo(before);
  }

  private static FormItemDto findById(FormContentDto form, String id) {
    List<FormItemDto> items = new ArrayList<>();
    collect(form.items, items);
    return items.stream().filter(item -> id.equals(item.id)).findFirst().orElseThrow();
  }

  private static JsonObject allKinds(List<FormItemKind.Option> options) {
    JsonObject wrapper = item("UsualGroup", "ПроверкаЭлементов");
    JsonArray children = new JsonArray();
    wrapper.add("items", children);
    children.add(item("Table", "ИсточникДополнений"));
    for (FormItemKind.Option option : options) {
      JsonObject node = item(option.type(), "Проверка" + option.type());
      if (option.type().endsWith("Addition")) {
        node.addProperty("additionSource", "ИсточникДополнений");
      }
      if (!option.parents().contains("UsualGroup")) {
        String parent = option.parents().getFirst();
        JsonObject container = item(parent, "Контейнер" + option.type());
        JsonArray nested = new JsonArray();
        nested.add(node);
        container.add("items", nested);
        node = container;
      }
      children.add(node);
    }
    return wrapper;
  }

  private static JsonObject item(String type, String name) {
    JsonObject item = new JsonObject();
    item.addProperty("type", type);
    item.addProperty("name", name);
    return item;
  }

  private static void checkKinds(FormContentDto form, List<FormItemKind.Option> options, boolean designer) {
    List<FormItemDto> items = new ArrayList<>();
    collect(form.items, items);
    for (FormItemKind.Option kind : options) {
      assertThat(items).filteredOn(item -> ("Проверка" + kind.type()).equals(item.name)).singleElement()
        .satisfies(item -> {
          assertThat(item.type).isEqualToIgnoringCase(kind.type());
          assertThat(item.attached).isEqualTo(designer && FormItemKind.tableActionPanel(kind.type()));
        });
    }
  }

  private static void collect(List<FormItemDto> children, List<FormItemDto> items) {
    for (FormItemDto node : children) {
      items.add(node);
      collect(node.items, items);
    }
  }
}
