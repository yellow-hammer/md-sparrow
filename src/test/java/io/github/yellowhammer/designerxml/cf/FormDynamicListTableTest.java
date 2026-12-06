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

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.edt.EdtFormContent;
import io.github.yellowhammer.edt.EdtFormItemStructureEdit;
import io.github.yellowhammer.edt.EdtModel;

class FormDynamicListTableTest {

  private static final String CATALOG_FORM = "Catalogs/_ДемоКонтрагенты/Forms/ДокументыКонтрагентов/";
  private static final String DEFINITION = """
      {"group":"НоваяГруппа","items":[
        {"table":"НовыйСписок","dataPath":"Список","items":[
          {"input":"НоваяДата","dataPath":"Список.Дата"}
        ]}
      ]}
      """;

  @TempDir
  Path temp;

  @Test
  void designerStoresDynamicListDefaultsAndColumns() throws Exception {
    Path source = Path.of(System.getProperty("fixtures.ssl31.root"), "src/cf", CATALOG_FORM, "Ext/Form.xml");
    Path form = Files.copy(source, temp.resolve("Form.xml"));
    byte[] original = Files.readAllBytes(form);

    String id = FormItemStructureEdit.add(form, SchemaVersion.V2_20, null, null, DEFINITION);

    assertBindings(FormContentRead.read(form, SchemaVersion.V2_20), id);
    String table = designerTable(form);
    String nativeTable = Files.readString(source);
    assertThat(table).contains("<AutoRefreshPeriod>60</AutoRefreshPeriod>",
        "<v8:variant xsi:type=\"v8:StandardPeriodVariant\">Custom</v8:variant>",
        "<TopLevelParent xsi:nil=\"true\"/>", "<AllowGettingCurrentRowURL>true</AllowGettingCurrentRowURL>")
      .doesNotContain("<RowFilter");
    assertThat(table.substring(table.indexOf("<AutoRefresh>"), table.indexOf("<ContextMenu")).strip()
        .lines().map(String::strip).toList())
      .isEqualTo(nativeTable.substring(nativeTable.indexOf("<AutoRefresh>"), nativeTable.indexOf("<ContextMenu")).strip()
        .lines().map(String::strip).toList());

    FormItemStructureEdit.delete(form, SchemaVersion.V2_20, id);
    assertThat(Files.readAllBytes(form)).isEqualTo(original);
  }

  @ParameterizedTest
  @CsvSource({"8.3.27,true", "8.3.17,false"})
  void edtStoresDynamicListExtensionAndColumns(String runtime, boolean hasCurrentRowUrl) throws Exception {
    Path source = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31");
    Path form = temp.resolve("src").resolve(CATALOG_FORM).resolve("Form.form");
    Files.createDirectories(form.getParent());
    Files.createDirectories(temp.resolve("DT-INF"));
    String manifest = Files.readString(source.resolve("DT-INF/PROJECT.PMF"))
      .replaceFirst("(?m)^Runtime-Version: .*$", "Runtime-Version: " + runtime);
    Files.writeString(temp.resolve("DT-INF/PROJECT.PMF"), manifest);
    Path nativeForm = source.resolve("src").resolve(CATALOG_FORM).resolve("Form.form");
    Files.copy(nativeForm, form);
    byte[] original = Files.readAllBytes(form);
    EdtModel model = EdtModel.bundled();

    String id = EdtFormItemStructureEdit.add(form, model, null, null, DEFINITION);

    assertBindings(EdtFormContent.read(form, model), id);
    String xml = Files.readString(form);
    String added = xml.substring(xml.indexOf("<name>НовыйСписок</name>"));
    String dynamicExt = "<extInfo xsi:type=\"form:DynamicListTableExtInfo\">";
    assertThat(added).contains(dynamicExt);
    String extension = added.substring(added.indexOf(dynamicExt), added.indexOf("</extInfo>", added.indexOf(dynamicExt)));
    String nativeXml = Files.readString(nativeForm);
    int start = nativeXml.indexOf("<autoRefreshPeriod>60</autoRefreshPeriod>", nativeXml.indexOf(dynamicExt));
    var expected = nativeXml.substring(start, nativeXml.indexOf("</extInfo>", start)).strip()
      .lines().map(String::strip).filter(line -> hasCurrentRowUrl || !line.startsWith("<allowGettingCurrentRowURL>"))
      .toList();
    assertThat(extension.substring(extension.indexOf("<autoRefreshPeriod>")).strip().lines().map(String::strip))
      .containsExactlyElementsOf(expected);
    assertThat(added.substring(0, added.indexOf(dynamicExt))).doesNotContain("<rowFilter");

    EdtFormItemStructureEdit.delete(form, model, id);
    assertThat(Files.readAllBytes(form)).isEqualTo(original);
  }

  @Test
  void designerOmitsTheCurrentRowUrlPropertyInOlderFormats() throws Exception {
    SchemaVersion version = SchemaVersion.V2_10;
    Path form = temp.resolve("Form.xml");
    String original = GoldenScaffold.generateFormContent(version).replace("</Form>", """
        <Attributes>
          <Attribute name="Список" id="1">
            <Type><v8:Type>cfg:DynamicList</v8:Type></Type>
          </Attribute>
        </Attributes>
        </Form>""");
    Files.writeString(form, original);

    String id = FormItemStructureEdit.add(form, version, null, null, DEFINITION);

    assertBindings(FormContentRead.read(form, version), id);
    assertThat(designerTable(form)).contains("<AutoRefreshPeriod>60</AutoRefreshPeriod>")
      .doesNotContain("<AllowGettingCurrentRowURL>", "<RowFilter");
  }

  private static String designerTable(Path form) throws Exception {
    String xml = Files.readString(form);
    int start = xml.indexOf("<Table name=\"НовыйСписок\"");
    return xml.substring(start, xml.indexOf("</Table>", start));
  }

  private static void assertBindings(FormContentDto form, String groupId) {
    FormItemDto group = form.items.stream().filter(item -> groupId.equals(item.id)).findFirst().orElseThrow();
    FormItemDto table = group.items.stream().filter(item -> "НовыйСписок".equals(item.name)).findFirst().orElseThrow();
    assertThat(table.dataPath).isEqualTo("Список");
    assertThat(table.items).filteredOn(item -> "НоваяДата".equals(item.name))
      .singleElement().extracting(item -> item.dataPath).isEqualTo("Список.Дата");
  }
}
