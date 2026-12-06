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

import io.github.yellowhammer.designerxml.SchemaVersion;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FormListSchemaTest {

  @TempDir
  Path temp;

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void editsOrderInNativeListWithoutChangingOtherSettings(boolean edt) throws Exception {
    String form = "Catalogs/Валюты/Forms/ФормаСписка/";
    Path file = edt
      ? Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31/src", form, "Attributes/Список/ExtInfo/ListSettings.dcss")
      : Path.of(System.getProperty("fixtures.ssl31.root"), "src/cf", form, "Ext/Form.xml");
    String source = Files.readString(file);
    var version = SchemaVersion.V2_20;
    var input = new FormListSchema.Input(source, "ВЫБРАТЬ 1 КАК Код", List.of("Код"));
    String schema = FormListSchema.create("Список", input, version);
    assertThat(FormListSchema.preview("Список", new FormListSchema.Edit(source, schema))).isEqualTo(source);

    Path template = Files.writeString(temp.resolve("Template.xml"), schema);
    DcsSettingsEdit.setOrder(template, version, "Основной", Map.of("path", List.of(),
      "items", List.of(Map.of("kind", "field", "field", "Код", "orderType", "Desc"))));
    String result = FormListSchema.preview("Список", new FormListSchema.Edit(source, Files.readString(template)));
    assertThat(result).contains(">Код<", ">Desc<", "dfcece9d-5077-440b-b6b3-45a5cb4538eb");
    String reopened = FormListSchema.create("Список", new FormListSchema.Input(result, input.query(), input.fields()), version);
    Files.writeString(template, reopened);
    assertThat(DcsSettingsRead.info(template, version, "Основной")).isNotNull();
    assertThat(FormListSchema.preview("Список", new FormListSchema.Edit(result, reopened))).isEqualTo(result);
  }
}
