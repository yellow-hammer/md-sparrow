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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

class SpreadsheetReadTest {

  private static final Path INVOICE_MXL = Path.of("src/test/resources/spreadsheet/invoice.mxl");

  @Test
  void readsPrintTemplateFromModel() throws Exception {
    Map<String, Object> sheet = SpreadsheetRead.read(invoiceXml(), SchemaVersion.V2_20);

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
  @SuppressWarnings("unchecked")
  void keepsZeroFontSizeAndLineWidth() throws Exception {
    Path template = Ssl31SubmodulePaths.projectRoot().resolve(
      "src/cf/Documents/_ДемоОтпускаСотрудников/Templates/ПФ_MXL_Т6а/Ext/Template.xml");
    var sheet = SpreadsheetRead.read(template, SchemaVersion.V2_20);
    var fonts = (List<Map<String, Object>>) sheet.get("fonts");
    var font = fonts.get((int) cell(sheet, 5, 6).get("font"));
    assertThat(font).containsEntry("face", "Verdana").containsEntry("sizePt", 0d);
    var lines = (List<Map<String, Object>>) sheet.get("lines");
    assertThat(lines.get(0)).containsEntry("style", "none").containsEntry("width", 1);
    assertThat(lines.get(3)).containsEntry("style", "none").containsEntry("width", 0);
  }

  @Test
  @SuppressWarnings("unchecked")
  void changesOneSideOfCommonBorder(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path template = Ssl31SubmodulePaths.projectRoot().resolve(
      "src/cf/Reports/АнализОпроса/Templates/МакетОтветы/Ext/Template.xml");
    Path file = Files.copy(template, temp.resolve(template.getFileName()));
    Map<String, Object> sheet = SpreadsheetRead.read(file, SchemaVersion.V2_20);
    var rows = (List<Map<String, Object>>) sheet.get("rows");
    assertThat(rows).filteredOn(row -> (int) row.get("index") >= 22 && (int) row.get("index") <= 33)
      .hasSize(12).allSatisfy(row -> assertThat(row).containsEntry("empty", true));
    var formats = (List<Map<String, Object>>) sheet.get("formats");
    assertThat(formats.get(13)).containsEntry("border", 0).doesNotContainKeys("leftBorder", "topBorder");
    assertThat(formats.get(15)).containsEntry("border", 1);
    assertThat(formats.get(18)).containsEntry("leftBorder", 1).containsEntry("bottomBorder", 1)
      .doesNotContainKey("border");

    SpreadsheetRead.setCell(file, new SpreadsheetRead.Change(8, 1, null, true, Map.of("rightBorder", -1)));

    var after = SpreadsheetRead.read(file, SchemaVersion.V2_20);
    var updated = (List<Map<String, Object>>) after.get("formats");
    assertThat(updated.get((int) cell(after, 8, 1).get("formatIndex") - 1)).containsEntry("leftBorder", 0)
      .containsEntry("topBorder", 0).containsEntry("bottomBorder", 0).doesNotContainKeys("border", "rightBorder");
    assertThat(parameter(after, 8, 1)).isEqualTo(parameter(sheet, 8, 1));
  }

  @Test
  void refusesCellOfTemplateClosedBySupport(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path source = Ssl31SubmodulePaths.configurationXml().getParent();
    String template = "Documents/_ДемоСписаниеТоваров/Templates/ПФ_MXL_АктОСписанииТоваров";
    copy(source, temp, "Configuration.xml");
    copy(source, temp, "Ext/ParentConfigurations.bin");
    copy(source, temp, template + ".xml");

    assertProtected(copy(source, temp, template + "/Ext/Template.xml"));
  }

  @Test
  void refusesCellOfEdtTemplateClosedBySupport(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path source = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src");
    copy(source, temp, "Configuration/Configuration.mdo");
    copy(source, temp, "Configuration/Configuration.distr");
    copy(source, temp, "Documents/_ДемоСписаниеТоваров/_ДемоСписаниеТоваров.mdo");

    Path template = copy(source, temp, "Documents/_ДемоСписаниеТоваров/Templates/ПФ_MXL_АктОСписанииТоваров/Template.mxlx");
    assertProtected(template);
  }

  @Test
  void writesCellText(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path file = Files.createTempFile(temp, "sheet", ".xml");
    Files.copy(Path.of("src/test/resources/spreadsheet/cell-text.xml"), file, StandardCopyOption.REPLACE_EXISTING);
    setCellText(file, 2, 0, "Стало <&>", false);
    assertThat(cellText(SpreadsheetRead.read(file, SchemaVersion.V2_10), 2, 0)).isEqualTo("Стало <&>");
    setCellText(file, 2, 0, "", false);
    setCellText(file, 2, 3, "", true);
    Map<String, Object> cleared = SpreadsheetRead.read(file, SchemaVersion.V2_10);
    assertThat(cell(cleared, 2, 0)).containsEntry("editable", true).containsEntry("text", "");
    assertThat(cell(cleared, 2, 3)).containsEntry("parameter", true).containsEntry("text", "");
    setCellText(file, 2, 0, "Первая\nВторая", false);
    setCellText(file, 2, 3, "Номер", true);

    Map<String, Object> sheet = SpreadsheetRead.read(file, SchemaVersion.V2_10);
    assertThat(sheet).containsEntry("defaultFormatIndex", 2);
    assertThat(cellText(sheet, 2, 0)).isEqualTo("Первая\nВторая");
    assertThat(parameter(sheet, 2, 3)).isEqualTo("Номер");
    String xml = Files.readString(file);
    assertThat(xml).contains("Vorher").doesNotContain("Было");
    assertThatThrownBy(() -> setCellText(file, 2, 4, "Текст", false))
      .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> setCellText(file, 2, 0, "Текст\u000Bстроки", false))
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

    setCellText(file, 2, 4, "", false);
    assertThat(cellText(SpreadsheetRead.read(file, SchemaVersion.V2_21), 2, 4)).isEmpty();
    setCellText(file, 2, 4, "Neu", false);

    Map<String, Object> sheet = SpreadsheetRead.read(file, SchemaVersion.V2_21);
    assertThat(cellText(sheet, 2, 0)).isEqualTo("Vorher");
    assertThat(cellText(sheet, 2, 4)).isEqualTo("Neu");
    setCellText(file, 2, 0, "Nachher", false);
    assertThat(cellText(SpreadsheetRead.read(file, SchemaVersion.V2_21), 2, 0)).isEqualTo("Nachher");
    assertThat(Files.readString(file)).contains("Было");
  }

  @Test
  @SuppressWarnings("unchecked")
  void readsMxlInvoiceLikeItsXmlTemplate() throws Exception {
    Map<String, Object> xml = SpreadsheetRead.read(invoiceXml(), SchemaVersion.V2_20);
    Map<String, Object> sheet = SpreadsheetRead.read(INVOICE_MXL, SchemaVersion.V2_20);

    for (String key : List.of("rowCount", "areas", "fonts", "lines", "merges")) {
      assertThat(sheet.get(key)).as(key).isEqualTo(xml.get(key));
    }
    var formats = (List<Map<String, Object>>) sheet.get("formats");
    assertThat(formats.get((int) sheet.get("defaultFormatIndex") - 1)).containsEntry("width", 24);
    var sets = (List<Map<String, Object>>) sheet.get("columnSets");
    assertThat(sets).extracting(set -> set.get("size")).containsExactly(32L, 5L);
    var columns = (List<Map<String, Object>>) sets.get(1).get("columns");
    assertThat(columns)
      .extracting(column -> formats.get(((Number) column.get("formatIndex")).intValue() - 1).get("width"))
      .containsExactly(32, 517, 56, 54);
    var rows = (List<Map<String, Object>>) sheet.get("rows");
    assertThat(rows.get(16)).containsEntry("columnsId", sets.get(1).get("id"));
    assertThat(cellText(sheet, 8, 1)).isEqualTo("Организация:");
    assertThat(parameter(sheet, 10, 21)).isEqualTo("ПолучательПредставление");
    assertThat(cell(sheet, 10, 21)).containsEntry("detail", "Получатель");
  }

  /** Штамп подписи БСП, сохранённый в 1С из макета «Штамп» справочника сертификатов. */
  @Test
  void preservesMxlLineBreaks(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path source = Path.of("src/test/resources/spreadsheet/stamp.mxl");
    Path file = Files.copy(source, temp.resolve("stamp.mxl"));
    String caption = cellText(SpreadsheetRead.read(file, SchemaVersion.V2_20), 1, 2);
    assertThat(caption).isEqualTo("ДОКУМЕНТ ПОДПИСАН\r\nЭЛЕКТРОННОЙ ПОДПИСЬЮ");

    setCellText(file, 1, 2, caption, false);
    assertThat(Files.mismatch(file, source)).isEqualTo(-1);
  }

  @Test
  void writesMxlCellText(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path file = Files.copy(INVOICE_MXL, temp.resolve("invoice.mxl"));
    assertThatThrownBy(() -> setCellText(file, 10, 21, "Текст", false))
      .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.mismatch(file, INVOICE_MXL)).isEqualTo(-1);

    setCellText(file, 8, 1, "", false);
    assertThat(cell(SpreadsheetRead.read(file, SchemaVersion.V2_20), 8, 1)).containsEntry("editable", true);
    setCellText(file, 8, 1, "Поставщик:", false);
    setCellText(file, 10, 21, "ПолучательЗаказа", true);

    Map<String, Object> sheet = SpreadsheetRead.read(file, SchemaVersion.V2_20);
    assertThat(cellText(sheet, 8, 1)).isEqualTo("Поставщик:");
    assertThat(parameter(sheet, 10, 21)).isEqualTo("ПолучательЗаказа");
    assertThat(cell(sheet, 10, 21)).containsEntry("detail", "Получатель");
  }

  /**
   * В 1С сохранить новый табличный документ с текстом «Номенклатура» в R1C1 как single.mxl,
   * затем заменить текст на «Наименование», включить полужирный шрифт и сохранить как single-bold.mxl.
   */
  @Test
  void writesFirstMxlFormatLikePlatform(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path source = INVOICE_MXL.resolveSibling("single.mxl");
    Path expected = INVOICE_MXL.resolveSibling("single-bold.mxl");
    Path file = Files.copy(source, temp.resolve(source.getFileName()));
    String text = cellText(SpreadsheetRead.read(expected, SchemaVersion.V2_20), 0, 0);

    SpreadsheetRead.setCell(file, new SpreadsheetRead.Change(0, 0, text, false, Map.of("bold", true)));

    assertThat(Files.mismatch(file, expected)).isEqualTo(-1);
  }

  private static List<Path> invoices() {
    Path edt = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src",
      "Documents/_ДемоПеремещениеТоваров/Templates/ПФ_MXL_НакладнаяНаПеремещение/Template.mxlx");
    return List.of(invoiceXml(), edt, INVOICE_MXL);
  }

  @ParameterizedTest
  @MethodSource("invoices")
  @SuppressWarnings("unchecked")
  void formatsOneParameterWithoutChangingSharedStyle(Path source, @org.junit.jupiter.api.io.TempDir Path temp)
    throws Exception {
    Path file = Files.copy(source, temp.resolve(source.getFileName()));
    var before = SpreadsheetRead.read(file, SchemaVersion.V2_20);
    var neighbor = cell(before, 8, 5);
    assertThat(cell(before, 10, 21)).containsEntry("formatIndex", neighbor.get("formatIndex"));
    var lines = (List<Map<String, Object>>) before.get("lines");
    assertThat(lines.get(3)).containsEntry("drawing", true);
    assertThatThrownBy(() -> SpreadsheetRead.setCell(file,
      new SpreadsheetRead.Change(10, 21, null, false, Map.of("rightBorder", 3))))
      .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.mismatch(file, source)).isEqualTo(-1);

    var change = new SpreadsheetRead.Change(10, 21, null, false,
      Map.of("hAlign", "right", "vAlign", "center", "placement", "cut", "underline", true, "rightBorder", 0));
    SpreadsheetRead.setCell(file, change);

    var sheet = SpreadsheetRead.read(file, SchemaVersion.V2_20);
    var target = cell(sheet, 10, 21);
    assertThat(target).containsEntry("hAlign", "right").containsEntry("vAlign", "center")
      .containsEntry("placement", "cut").containsEntry("detail", "Получатель");
    assertThat(parameter(sheet, 10, 21)).isEqualTo(parameter(before, 10, 21));
    var formats = (List<Map<String, Object>>) sheet.get("formats");
    assertThat(formats.get((int) target.get("formatIndex") - 1)).containsEntry("rightBorder", 0);
    var fonts = (List<Map<String, Object>>) sheet.get("fonts");
    assertThat(fonts.get((int) target.get("font"))).containsEntry("underline", true).containsEntry("sizePt", 9.8);
    assertThat(cell(sheet, 8, 5)).isEqualTo(neighbor);
    assertThat(fonts.get((int) neighbor.get("font"))).containsEntry("underline", false);

    byte[] first = Files.readAllBytes(file);
    SpreadsheetRead.setCell(file, change);
    assertThat(Files.readAllBytes(file)).isEqualTo(first);
  }

  /** Для invoice.mxl сохранить этот макет в 1С через ТабличныйДокумент.Записать в формате MXL. */
  private static Path invoiceXml() {
    return Ssl31SubmodulePaths.projectRoot().resolve(
      "src/cf/Documents/_ДемоПеремещениеТоваров/Templates/ПФ_MXL_НакладнаяНаПеремещение/Ext/Template.xml");
  }

  private static Path copy(Path source, Path temp, String relative) throws IOException {
    Path file = temp.resolve(relative);
    Files.createDirectories(file.getParent());
    return Files.copy(source.resolve(relative), file);
  }

  private static void assertProtected(Path template) throws Exception {
    byte[] before = Files.readAllBytes(template);
    assertThatThrownBy(() -> SpreadsheetRead.setCell(template,
      new SpreadsheetRead.Change(9, 1, "Организация", false, Map.of("bold", true))))
      .isInstanceOf(IllegalStateException.class)
      .hasMessageContaining("на поддержке поставщика");
    assertThat(Files.readAllBytes(template)).isEqualTo(before);

    SupportRules.setEnforced(false);
    try {
      setCellText(template, 9, 1, "Организация", false);
    } finally {
      SupportRules.setEnforced(true);
    }
    assertThat(cellText(SpreadsheetRead.read(template, SchemaVersion.V2_20), 9, 1)).isEqualTo("Организация");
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

  private static void setCellText(Path file, int row, int column, String text, boolean parameter) throws IOException {
    SpreadsheetRead.setCell(file, new SpreadsheetRead.Change(row, column, text, parameter, Map.of()));
  }

  private static String cellText(Map<String, Object> sheet, int row, int column) {
    return (String) cell(sheet, row, column).get("text");
  }

  private static String parameter(Map<String, Object> sheet, int row, int column) {
    Map<String, Object> cell = cell(sheet, row, column);
    assertThat(cell).containsEntry("parameter", true);
    return (String) cell.get("text");
  }
}
