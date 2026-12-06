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

import com.google.gson.Gson;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.staging.WriteSession;
import io.github.yellowhammer.edt.EdtFormCompositionEdit;
import io.github.yellowhammer.edt.EdtFormContent;
import io.github.yellowhammer.edt.EdtFormItemStructureEdit;
import io.github.yellowhammer.edt.EdtModel;

class FormDynamicListAttributeTest {

  private static final String SAMPLE = "Catalogs/Валюты/Forms/ФормаСписка/";
  private static final String DIRECT_SAMPLE =
    "ChartsOfCalculationTypes/_ДемоОсновныеНачисления/Forms/ФормаСписка/";
  private static final String NAME = "НовыйСписок";
  private static final String TABLE = "Catalog.Валюты";
  private static final String QUERY = "ВЫБРАТЬ\n\t&Параметр КАК Значение\nГДЕ 1 < 2";
  private static final String ADD = """
    {"name":"НовыйСписок","type":{"types":["cfg:DynamicList"]},"dynamicList":{"mainTable":"Catalog.Валюты"}}
    """;
  private static final Gson JSON = new Gson();

  @TempDir
  Path temp;

  @ParameterizedTest
  @EnumSource(value = SchemaVersion.class, names = {"V2_10", "V2_20", "V2_22"})
  void designerStoresSourceAndInitialListSettings(SchemaVersion version) throws Exception {
    Path form = temp.resolve("Form.xml");
    Files.writeString(form, GoldenScaffold.generateFormContent(version));

    FormCompositionEdit.addAttribute(form, version, ADD);

    assertThat(attribute(FormContentRead.read(form, version), NAME).dynamicList)
      .isEqualTo(new FormDynamicListDto(TABLE, false, "", true));
    assertThat(Files.readString(form)).contains("<Settings xsi:type=\"DynamicList\">",
      "<ListSettings>", "<dcsset:itemsUserSettingID>911b6018-f537-43e8-a417-da56b22f9aec</dcsset:itemsUserSettingID>");

    FormCompositionEdit.setAttribute(form, version, NAME, source("", true, QUERY, false));
    assertThat(attribute(FormContentRead.read(form, version), NAME).dynamicList)
      .isEqualTo(new FormDynamicListDto("", true, QUERY, false));
    assertThat(Files.readString(form)).contains("&amp;Параметр", "1 &lt; 2");

    FormItemStructureEdit.add(form, version, null, null, """
        {"table":"Результат","dataPath":"НовыйСписок"}
        """);
    assertThat(Files.readString(form)).contains("<AutoRefreshPeriod>60</AutoRefreshPeriod>")
      .doesNotContain("<RowFilter xsi:nil=\"true\"/>");
  }

  @Test
  void designerEditsNativeQueryWithoutChangingOtherSettings() throws Exception {
    Path nativeForm = Path.of(System.getProperty("fixtures.ssl31.root"), "src/cf", SAMPLE, "Ext/Form.xml");
    Path form = Files.copy(nativeForm, temp.resolve("Form.xml"));
    SchemaVersion version = SchemaVersion.V2_20;
    FormDynamicListDto nativeSource = attribute(FormContentRead.read(form, version), "Список").dynamicList;
    assertThat(nativeSource.customQuery()).isTrue();
    assertThat(nativeSource.mainTable()).isEqualTo(TABLE);
    assertThat(nativeSource.queryText()).contains("Кратность", "\n");
    byte[] original = Files.readAllBytes(form);
    String originalSettings = settingsXml(Files.readString(form));

    FormCompositionEdit.setAttribute(form, version, "Список", source(null, null, QUERY, null));
    assertThat(attribute(FormContentRead.read(form, version), "Список").dynamicList.queryText()).isEqualTo(QUERY);
    assertThat(settingsXml(Files.readString(form))).isEqualTo(originalSettings);

    FormCompositionEdit.setAttribute(form, version, "Список", source(null, null, nativeSource.queryText(), null));
    assertThat(Files.readAllBytes(form)).isEqualTo(original);
  }

  @ParameterizedTest
  @ValueSource(strings = {"8.3.17", "8.3.27"})
  void edtCreatesAndTracksNativeSettingsFile(String runtime) throws Exception {
    Path project = edtProject();
    Path nativeForm = project.resolve("src").resolve(SAMPLE).resolve("Form.form");
    Path form = temp.resolve("src").resolve(SAMPLE).resolve("Form.form");
    Files.createDirectories(form.getParent());
    Files.copy(nativeForm, form);
    Files.createDirectories(temp.resolve("DT-INF"));
    Files.writeString(temp.resolve("DT-INF/PROJECT.PMF"), "Runtime-Version: " + runtime + "\n");
    EdtModel model = EdtModel.bundled();

    EdtFormCompositionEdit.addAttribute(form, model, ADD);

    assertThat(attribute(EdtFormContent.read(form, model), NAME).dynamicList)
      .isEqualTo(new FormDynamicListDto(TABLE, false, "", true));
    Path standaloneSettings = settings(form.getParent(), NAME);
    byte[] initial = Files.readAllBytes(standaloneSettings);
    Path nativeSettings = settings(project.resolve("src").resolve(DIRECT_SAMPLE), "Список");
    assertThat(Files.readString(standaloneSettings)).isEqualTo(Files.readString(nativeSettings).replace("\r\n", "\n"));

    EdtFormCompositionEdit.setAttribute(form, model, NAME, source(null, true, QUERY, false));
    assertThat(attribute(EdtFormContent.read(form, model), NAME).dynamicList)
      .isEqualTo(new FormDynamicListDto(TABLE, true, QUERY, false));
    assertThat(Files.readAllBytes(standaloneSettings)).isEqualTo(initial);

    EdtFormItemStructureEdit.add(form, model, null, null, """
        {"table":"Результат","dataPath":"НовыйСписок"}
        """);
    EdtFormCompositionEdit.renameAttribute(form, model, NAME, "Выборка");
    assertThat(standaloneSettings).doesNotExist();
    assertThat(Files.readAllBytes(settings(form.getParent(), "Выборка"))).isEqualTo(initial);
    FormContentDto content = EdtFormContent.read(form, model);
    String id = content.items.stream().filter(item -> "Результат".equals(item.name)).findFirst().orElseThrow().id;
    assertThat(content.items).anySatisfy(item -> assertThat(item.dataPath).isEqualTo("Выборка"));
    EdtFormItemStructureEdit.delete(form, model, id);
    EdtFormCompositionEdit.deleteAttribute(form, model, "Выборка");
    assertThat(settings(form.getParent(), "Выборка")).doesNotExist();
  }

  @Test
  void edtEditsOnlySourceAndPreservesNativeQuerySettings() throws Exception {
    Path source = edtProject().resolve("src").resolve(SAMPLE);
    Path form = Files.copy(source.resolve("Form.form"), temp.resolve("Form.form"));
    Path settings = settings(temp, "Список");
    Files.createDirectories(settings.getParent());
    Files.copy(settings(source, "Список"), settings);
    byte[] before = Files.readAllBytes(settings);
    byte[] formBefore = Files.readAllBytes(form);
    EdtModel model = EdtModel.bundled();
    FormDynamicListDto original = attribute(EdtFormContent.read(form, model), "Список").dynamicList;

    EdtFormCompositionEdit.setAttribute(form, model, "Список", source("Document.Новый", null, null, null));
    assertThat(attribute(EdtFormContent.read(form, model), "Список").dynamicList)
      .isEqualTo(new FormDynamicListDto("Document.Новый", true, original.queryText(), original.dynamicDataRead()));
    assertThat(Files.readAllBytes(settings)).isEqualTo(before);

    EdtFormCompositionEdit.setAttribute(form, model, "Список", source(original.mainTable(), null, null, null));
    assertThat(Files.readAllBytes(form)).isEqualTo(formBefore);

    Path unrelated = settings(temp, NAME);
    Files.createDirectories(unrelated.getParent());
    Files.writeString(unrelated, "локальные настройки");
    assertThatThrownBy(() -> EdtFormCompositionEdit.addAttribute(form, model, ADD))
      .hasMessageContaining("уже существуют");
    assertThat(Files.readAllBytes(form)).isEqualTo(formBefore);
    assertThat(Files.readString(unrelated)).isEqualTo("локальные настройки");
  }

  @Test
  void edtStagedEditPublishesFormAndSettingsTogether() throws Exception {
    Path nativeForm = edtProject().resolve("src").resolve(SAMPLE).resolve("Form.form");
    Path form = Files.copy(nativeForm, temp.resolve("Form.form"));
    byte[] original = Files.readAllBytes(form);
    Path listSettings = settings(temp, NAME);
    EdtModel model = EdtModel.bundled();

    try (WriteSession session = WriteSession.open()) {
      Path staged = session.path(form);
      EdtFormCompositionEdit.addAttribute(staged, model, ADD);
      assertThat(session.changes()).contains(form, listSettings);
      assertThatThrownBy(() -> EdtFormCompositionEdit.setAttribute(staged, model, NAME,
        source(null, true, "", null))).hasMessageContaining("текст произвольного запроса");
    }

    assertThat(Files.readAllBytes(form)).isEqualTo(original);
    assertThat(listSettings).doesNotExist();
    try (WriteSession session = WriteSession.open()) {
      EdtFormCompositionEdit.addAttribute(session.path(form), model, ADD);
      session.publish();
    }
    assertThat(attribute(EdtFormContent.read(form, model), NAME).dynamicList.mainTable()).isEqualTo(TABLE);
    assertThat(listSettings).isRegularFile();
  }

  private static String settingsXml(String xml) {
    return xml.substring(xml.indexOf("<ListSettings>"), xml.indexOf("</ListSettings>"));
  }

  private static Path edtProject() {
    return Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31");
  }

  private static Path settings(Path directory, String attribute) {
    return directory.resolve("Attributes").resolve(attribute).resolve("ExtInfo").resolve("ListSettings.dcss");
  }

  private static FormAttributeDto attribute(FormContentDto content, String name) {
    return content.attributes.stream().filter(a -> name.equals(a.name)).findFirst().orElseThrow();
  }

  private static String source(String table, Boolean custom, String query, Boolean dynamic) {
    return JSON.toJson(java.util.Map.of("dynamicList", new FormDynamicListDto(table, custom, query, dynamic)));
  }
}
