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

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.Ssl31SubmodulePaths;
import io.github.yellowhammer.edt.EdtFormItemStructureEdit;
import io.github.yellowhammer.edt.EdtModel;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FormItemReferencesTest {

  @TempDir
  Path temp;

  @Test
  void renameChangesOnlyTableNameInCommandsAndCurrentData() throws Exception {
    String path = "Catalogs/ВариантыОтчетов/Forms/ФормаСписка";
    Path xml = copyXml(path);
    Path edt = copyEdt(path);
    FormItemStructureEdit.rename(xml, SchemaVersion.V2_20, "1", "Таблица");
    EdtFormItemStructureEdit.rename(edt, EdtModel.bundled(), "1", "Таблица");
    for (Path file : List.of(xml, edt)) {
      assertThat(Files.readString(file))
        .contains("Form.Item.Таблица.StandardCommand.Choose", ">Item.Таблица<", "Items.Таблица.CurrentData.Ссылка")
        .doesNotContain("Form.Item.Список.", ">Item.Список<", "Items.Список.CurrentData");
    }
    assertThat(Files.readString(xml)).contains("<DataPath>Список</DataPath>");
    assertThat(Files.readString(edt)).contains("<segments>Список</segments>");
  }

  @ParameterizedTest
  @CsvSource({
    "Documents/ЭлектронноеПисьмоИсходящее/Forms/ФормаДокумента,399,CommandName,commandName",
    "Documents/_ДемоОтпускаСотрудников/Forms/ФормаДокумента,16,CommandSource,commandSource",
    "ExchangePlans/_ДемоОбменВРаспределеннойИнформационнойБазе/Forms/ФормаСписка,1,DataPath,segments"
  })
  void referenceOutsideTablePreventsDeletion(String path, String id, String xmlTag, String edtTag) throws Exception {
    Path xml = copyXml(path);
    Path edt = copyEdt(path);
    String beforeXml = Files.readString(xml);
    String beforeEdt = Files.readString(edt);
    assertThatThrownBy(() -> FormItemStructureEdit.delete(xml, SchemaVersion.V2_20, id))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(xmlTag);
    assertThatThrownBy(() -> EdtFormItemStructureEdit.delete(edt, EdtModel.bundled(), id))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(edtTag);
    assertThat(Files.readString(xml)).isEqualTo(beforeXml);
    assertThat(Files.readString(edt)).isEqualTo(beforeEdt);
  }

  private Path copyXml(String path) throws Exception {
    return Files.copy(Ssl31SubmodulePaths.projectRoot().resolve("src/cf").resolve(path).resolve("Ext/Form.xml"),
      temp.resolve("Form.xml"));
  }

  private Path copyEdt(String path) throws Exception {
    return Files.copy(Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src", path, "Form.form"),
      temp.resolve("Form.form"));
  }
}
