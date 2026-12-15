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

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

class SpreadsheetReadTest {

  @Test
  void readsPrintTemplateFromModel() throws Exception {
    Path template = Ssl31SubmodulePaths.projectRoot().resolve(
      "src/cf/Documents/_ДемоПеремещениеТоваров/Templates/ПФ_MXL_НакладнаяНаПеремещение/Ext/Template.xml");
    Map<String, Object> sheet = SpreadsheetRead.read(template, SchemaVersion.V2_20);

    assertThat(sheet.get("rowCount")).isEqualTo(24);
    assertThat(areas(sheet)).contains("Заголовок", "ШапкаТаблицы", "Строка", "Подвал");
    assertThat(cellText(sheet, 8, 1)).isEqualTo("Организация:");
    assertThat(parameter(sheet, 8, 5)).isEqualTo("ОрганизацияПредставление");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> fonts = (List<Map<String, Object>>) sheet.get("fonts");
    assertThat(fonts).isNotEmpty();
    assertThat(fonts.get(0).get("bold")).isEqualTo(true);
    assertThat(((Number) fonts.get(0).get("sizePt")).doubleValue()).isEqualTo(14d);
  }

  @Test
  void writesCellText(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path file = Files.createTempFile(temp, "sheet", ".xml");
    Files.copy(Path.of("src/test/resources/spreadsheet/cell-text.xml"), file, StandardCopyOption.REPLACE_EXISTING);
    SpreadsheetRead.setCellText(file, 2, 0, "Стало <&>", false);
    assertThat(cellText(SpreadsheetRead.read(file, SchemaVersion.V2_10), 2, 0)).isEqualTo("Стало <&>");
    SpreadsheetRead.setCellText(file, 2, 0, "", false);
    SpreadsheetRead.setCellText(file, 2, 3, "", true);
    Map<String, Object> cleared = SpreadsheetRead.read(file, SchemaVersion.V2_10);
    assertThat(cell(cleared, 2, 0)).containsEntry("editable", true).containsEntry("text", "");
    assertThat(cell(cleared, 2, 3)).containsEntry("parameter", true).containsEntry("text", "");
    SpreadsheetRead.setCellText(file, 2, 0, "Первая\nВторая", false);
    SpreadsheetRead.setCellText(file, 2, 3, "Номер", true);

    Map<String, Object> sheet = SpreadsheetRead.read(file, SchemaVersion.V2_10);
    assertThat(sheet).containsEntry("defaultFormatIndex", 2);
    assertThat(cellText(sheet, 2, 0)).isEqualTo("Первая\nВторая");
    assertThat(parameter(sheet, 2, 3)).isEqualTo("Номер");
    String xml = Files.readString(file);
    assertThat(xml).contains("Vorher").doesNotContain("Было");
    assertThatThrownBy(() -> SpreadsheetRead.setCellText(file, 2, 4, "Текст", false))
      .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> SpreadsheetRead.setCellText(file, 2, 0, "Текст\u000Bстроки", false))
      .isInstanceOf(IOException.class);
    assertThat(Files.readString(file)).isEqualTo(xml);
  }

  @Test
  void editsEmptyContentInConfigurationLanguage(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path source = Path.of("src/test/resources/cf-language-de");
    Files.copy(source.resolve("Configuration.xml"), temp.resolve("Configuration.xml"));
    Files.createDirectory(temp.resolve("Languages"));
    Files.copy(source.resolve("Languages/Немецкий.xml"), temp.resolve("Languages/Немецкий.xml"));
    Path file = Files.copy(Path.of("src/test/resources/spreadsheet/cell-text.xml"), temp.resolve("Template.xml"));

    SpreadsheetRead.setCellText(file, 2, 4, "", false);
    assertThat(cellText(SpreadsheetRead.read(file, SchemaVersion.V2_21), 2, 4)).isEmpty();
    SpreadsheetRead.setCellText(file, 2, 4, "Neu", false);

    Map<String, Object> sheet = SpreadsheetRead.read(file, SchemaVersion.V2_21);
    assertThat(cellText(sheet, 2, 0)).isEqualTo("Vorher");
    assertThat(cellText(sheet, 2, 4)).isEqualTo("Neu");
    SpreadsheetRead.setCellText(file, 2, 0, "Nachher", false);
    assertThat(cellText(SpreadsheetRead.read(file, SchemaVersion.V2_21), 2, 0)).isEqualTo("Nachher");
    assertThat(Files.readString(file)).contains("Было");
  }

  @Test
  void writesCellOfGroupedRowOnly(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot().resolve(
      "src/cf/Documents/_ДемоПеремещениеТоваров/Templates/ПФ_MXL_НакладнаяНаПеремещение/Ext/Template.xml");
    Map<String, Object> before = SpreadsheetRead.read(source, SchemaVersion.V2_20);
    String label = cellText(before, 8, 1);
    assertThat(label).isNotEmpty();

    // Платформа пишет одинаковые строки подряд одним rowsItem с indexTo: строка 8
    // описывает строки 8..10, их собственные описания убираются
    String xml = Files.readString(source);
    String rowsItem = "<rowsItem>\r\n\t\t<index>";
    xml = xml.replace(rowsItem + "8</index>", rowsItem + "8</index>\r\n\t\t<indexTo>10</indexTo>");
    for (int row = 9; row <= 10; row++) {
      int index = xml.indexOf(rowsItem + row + "</index>");
      int start = xml.lastIndexOf("\t<rowsItem>", index);
      int end = xml.indexOf("</rowsItem>", index) + "</rowsItem>\r\n".length();
      xml = xml.substring(0, start) + xml.substring(end);
    }
    Path file = temp.resolve("Template.xml");
    Files.writeString(file, xml);

    @SuppressWarnings("unchecked")
    var rows = (List<Map<String, Object>>) SpreadsheetRead.read(file, SchemaVersion.V2_20).get("rows");
    var middle = rows.stream().filter(row -> row.get("index").equals(9)).findFirst().orElseThrow();
    SpreadsheetRead.setCellText(file, (int) middle.get("sourceIndex"), 1, "Отправитель:", false);

    Map<String, Object> after = SpreadsheetRead.read(file, SchemaVersion.V2_20);
    assertThat(cellText(after, 8, 1)).isEqualTo(label);
    assertThat(cellText(after, 9, 1)).isEqualTo("Отправитель:");
    assertThat(cellText(after, 10, 1)).isEqualTo(label);
    assertThat(parameter(after, 10, 5)).isEqualTo(parameter(before, 8, 5));
    String written = Files.readString(file);
    assertThat(written).contains(rowsItem + "8</index>\r\n\t\t<row>", rowsItem + "9</index>\r\n\t\t<row>",
      rowsItem + "10</index>\r\n\t\t<row>");
  }

  @Test
  void readsMxlAreasAndCell() throws Exception {
    Map<String, Object> sheet = SpreadsheetRead.read(mxl("areas.txt"), SchemaVersion.V2_20);
    assertThat(cellText(sheet, 0, 0)).isEqualTo("Шапка");
    assertThat(areaKind(sheet, "Заголовок")).isEqualTo("rows");
    assertThat(areaKind(sheet, "Колонка")).isEqualTo("columns");
  }

  @Test
  void writesMxlCellText() throws Exception {
    Path file = mxl("cell.txt");
    SpreadsheetRead.setCellText(file, 0, 0, "", false);
    assertThat(cell(SpreadsheetRead.read(file, SchemaVersion.V2_20), 0, 0)).containsEntry("editable", true);
    SpreadsheetRead.setCellText(file, 0, 0, "Подвал", false);
    Map<String, Object> sheet = SpreadsheetRead.read(file, SchemaVersion.V2_20);
    assertThat(cellText(sheet, 0, 0)).isEqualTo("Подвал");
    assertThat(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)).contains("MOXCEL");
  }

  @SuppressWarnings("unchecked")
  private static List<String> areas(Map<String, Object> sheet) {
    return ((List<Map<String, Object>>) sheet.get("areas")).stream()
      .map(area -> String.valueOf(area.get("name")))
      .toList();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> cell(Map<String, Object> sheet, int row, int column) {
    for (Map<String, Object> item : (List<Map<String, Object>>) sheet.get("rows")) {
      if (((Number) item.get("index")).intValue() != row) {
        continue;
      }
      for (Map<String, Object> cell : (List<Map<String, Object>>) item.get("cells")) {
        if (((Number) cell.get("column")).intValue() == column) {
          return cell;
        }
      }
    }
    return Map.of();
  }

  private static String cellText(Map<String, Object> sheet, int row, int column) {
    return (String) cell(sheet, row, column).get("text");
  }

  private static String parameter(Map<String, Object> sheet, int row, int column) {
    Map<String, Object> cell = cell(sheet, row, column);
    assertThat(cell).containsEntry("parameter", true);
    return (String) cell.get("text");
  }

  @SuppressWarnings("unchecked")
  private static String areaKind(Map<String, Object> sheet, String name) {
    for (Map<String, Object> area : (List<Map<String, Object>>) sheet.get("areas")) {
      if (name.equals(area.get("name"))) {
        return String.valueOf(area.get("kind"));
      }
    }
    return "";
  }

  /** Файл *.mxl из текстового тела в ресурсах теста. */
  private static Path mxl(String bodyName) throws IOException {
    byte[] text = Files.readAllBytes(Path.of("src/test/resources/spreadsheet", bodyName));
    byte[] header = new byte[] {
      'M', 'O', 'X', 'C', 'E', 'L', 0,
      8, 0, 1, 0, 12, 0,
      (byte) 0xef, (byte) 0xbb, (byte) 0xbf
    };
    byte[] out = new byte[header.length + text.length];
    System.arraycopy(header, 0, out, 0, header.length);
    System.arraycopy(text, 0, out, header.length, text.length);
    Path file = Files.createTempFile("sheet", ".mxl");
    Files.write(file, out);
    return file;
  }
}
