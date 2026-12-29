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

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.google.gson.Gson;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.cf.FormCommandInterface.Edit;
import io.github.yellowhammer.designerxml.cf.FormCommandInterface.Item;
import io.github.yellowhammer.edt.EdtFormCompositionEdit;
import io.github.yellowhammer.edt.EdtFormContent;
import io.github.yellowhammer.edt.EdtModel;

class FormCommandInterfaceTest {

  private static final String DEMO = "Catalogs/_ДемоКонтрагенты/Forms/ФормаГруппы";
  private static final String EMPTY = "DataProcessors/ИнформационныйЦентр/Forms/ВзаимодействияПоОбращению";
  private static final String REMIND = "CommonCommand.Напомнить";
  private static final String NOTE = "CommonCommand.СоздатьЗаметкуПоПредмету";
  private static final String NOTES = "CommonCommand.МоиЗаметкиПоПредмету";
  private static final String GO_TO = "FormNavigationPanelGoTo";
  private static final SchemaVersion FIXTURE_VERSION = SchemaVersion.V2_20;

  @TempDir
  Path temp;

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void readsOrdersAndUpdatesActualForm(boolean edt) throws Exception {
    Path form = copy(DEMO, edt);
    List<Item> initial = read(form, edt);
    assertThat(initial).hasSize(3);
    Item navigation = initial.getFirst();
    assertThat(navigation.command()).isEqualTo(NOTES);
    assertThat(navigation.parameter()).isEqualTo("Объект.Ref");
    assertThat(navigation.group()).isEqualTo(GO_TO);
    assertThat(navigation.kind()).isEqualTo("Added");

    edit(form, edt, new Edit("up", "bar", 0, REMIND, null, null, null));
    List<Item> reordered = read(form, edt);
    assertThat(reordered.get(1).index()).isEqualByComparingTo(BigDecimal.ZERO);
    assertThat(reordered.get(2).index()).isEqualByComparingTo(BigDecimal.ONE);
    assertThat(reordered.get(2).command()).isEqualTo(NOTE);
    assertThat(reordered.getFirst()).isEqualTo(navigation);

    String beforeVisibility = Files.readString(form);
    edit(form, edt, new Edit("visibility", "navigation", 0, NOTES, null, null, false));
    assertThat(read(form, edt).getFirst().visible()).isFalse();
    assertThat(Files.readString(form).substring(Files.readString(form).lastIndexOf(edt ? "<commandBar>" : "<CommandBar>")))
        .isEqualTo(beforeVisibility.substring(beforeVisibility.lastIndexOf(edt ? "<commandBar>" : "<CommandBar>")));
    edit(form, edt, new Edit("visibility", "navigation", 0, NOTES, null, null, true));
    assertThat(read(form, edt).getFirst().visible()).isTrue();
    assertThat(read(form, edt).getFirst().parameter()).isEqualTo("Объект.Ref");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void changesPlacementAndResetsVisibility(boolean edt) throws Exception {
    Path form = copy(DEMO, edt);
    Item initial = read(form, edt).getFirst();
    edit(form, edt, new Edit("edit", "navigation", 0, NOTES, "", "FormNavigationPanelSeeAlso", null));
    Item moved = read(form, edt).getFirst();
    assertThat(moved.parameter()).isEmpty();
    assertThat(moved.group()).isEqualTo("FormNavigationPanelSeeAlso");
    assertThat(moved.visible()).isEqualTo(initial.visible());
    edit(form, edt, new Edit("edit", "navigation", 0, NOTES, initial.parameter(), initial.group(), null));
    edit(form, edt, new Edit("visibility", "navigation", 0, NOTES, null, null, false));
    edit(form, edt, new Edit("resetVisibility", "navigation", 0, NOTES, null, null, null));
    Item result = read(form, edt).getFirst();
    assertThat(result.visible()).isNull();
    assertThat(result.defaultVisible()).isEqualTo(initial.defaultVisible());
    assertThat(result.parameter()).isEqualTo(initial.parameter());
    assertThat(result.group()).isEqualTo(initial.group());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void commonVisibilityDoesNotRemoveRoleSettings(boolean edt) throws Exception {
    Path form = copy(DEMO, edt);
    String source = Files.readString(form);
    String role = edt ? "<for><value>true</value><role>Role.ПолныеПрава</role></for>"
        : "<xr:Value name=\"Role.ПолныеПрава\">false</xr:Value>";
    String marker = edt ? "</common>" : "</DefaultVisible>";
    int at = source.indexOf(marker, source.indexOf(edt ? "<navigationPanel>" : "<NavigationPanel>")) + marker.length();
    String visibility = edt ? "\n          " + role : "\r\n\t\t\t\t<Visible><xr:Common>true</xr:Common>" + role + "</Visible>";
    Files.writeString(form, source.substring(0, at) + visibility + source.substring(at));

    edit(form, edt, new Edit("visibility", "navigation", 0, NOTES, null, null, false));
    assertThat(read(form, edt).getFirst().visible()).isFalse();
    assertThat(Files.readString(form)).contains(role);
    edit(form, edt, new Edit("visibility", "navigation", 0, NOTES, null, null, true));
    assertThat(read(form, edt).getFirst().visible()).isTrue();
    assertThat(Files.readString(form)).contains(role);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void placementCanBeRoundTrippedOnActualEmptyInterface(boolean edt) throws Exception {
    Path form = copy(EMPTY, edt);
    byte[] original = Files.readAllBytes(form);
    assertThat(read(form, edt)).isEmpty();
    assertThatThrownBy(() -> edit(form, edt, new Edit("add", "navigation", null, NOTES, "НетТакогоРеквизита.Ref", GO_TO, null)))
        .hasMessageContaining("В форме нет реквизита");
    assertThat(Files.readAllBytes(form)).isEqualTo(original);
    Edit add = new Edit("add", "navigation", null, NOTES, "Объект.Ref", GO_TO, null);
    edit(form, edt, add);
    assertThat(read(form, edt)).singleElement().satisfies(item -> {
      assertThat(item.command()).isEqualTo(NOTES);
      assertThat(item.parameter()).isEqualTo("Объект.Ref");
      assertThat(item.group()).isEqualTo(GO_TO);
      assertThat(item.visible()).isTrue();
    });
    byte[] placed = Files.readAllBytes(form);
    assertThatThrownBy(() -> edit(form, edt, add)).hasMessageContaining("уже есть");
    assertThat(Files.readAllBytes(form)).isEqualTo(placed);
    assertThatThrownBy(() -> edit(form, edt, new Edit("remove", "navigation", 0, NOTE, null, null, null)))
        .hasMessageContaining("изменился");
    assertThat(Files.readAllBytes(form)).isEqualTo(placed);
    edit(form, edt, new Edit("remove", "navigation", 0, NOTES, null, null, null));
    assertThat(Files.readAllBytes(form)).isEqualTo(original);
  }

  @ParameterizedTest
  @EnumSource(value = SchemaVersion.class, names = {"V2_10", "V2_17", "V2_22"})
  void olderAndNewerDesignerSchemasCanAddAndRemoveCommand(SchemaVersion version) throws Exception {
    String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\r\n"
        + "<Form xmlns=\"http://v8.1c.ru/8.3/xcf/logform\" version=\""
        + version.metadataObjectVersionAttribute() + "\">\r\n</Form>";
    Path form = temp.resolve("Form.xml");
    Files.writeString(form, xml);
    Edit add = new Edit("add", "navigation", null, NOTES, "", GO_TO, null);
    FormCommandInterface.edit(form, version, new Gson().toJson(add));
    assertThat(FormContentRead.read(form, version).commandInterface).hasSize(1);
    FormCommandInterface.edit(form, version, new Gson().toJson(
        new Edit("remove", "navigation", 0, NOTES, null, null, null)));
    assertThat(Files.readString(form)).isEqualTo(xml);
  }

  private Path copy(String fixture, boolean edt) throws Exception {
    Path source = edt ? Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src", fixture, "Form.form")
        : Path.of(System.getProperty("fixtures.ssl31.root"), "src", "cf", fixture, "Ext", "Form.xml");
    return Files.copy(source, temp.resolve(source.getFileName()));
  }

  private static List<Item> read(Path file, boolean edt) throws Exception {
    return edt ? EdtFormContent.read(file, EdtModel.bundled()).commandInterface
        : FormContentRead.read(file, FIXTURE_VERSION).commandInterface;
  }

  private static void edit(Path file, boolean edt, Edit request) throws Exception {
    String payload = new Gson().toJson(request);
    if (edt) {
      EdtFormCompositionEdit.editCommandInterface(file, EdtModel.bundled(), payload);
    } else {
      FormCommandInterface.edit(file, FIXTURE_VERSION, payload);
    }
  }
}
