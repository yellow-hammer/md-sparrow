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

import com.google.gson.Gson;
import io.github.yellowhammer.designerxml.SamplesSubmodulePaths;
import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.Ssl31SubmodulePaths;
import io.github.yellowhammer.designerxml.cli.DesignerXmlCli;
import io.github.yellowhammer.edt.EdtSupportRules;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

class SpreadsheetReadTest {

  @AfterEach
  void enforceSupportAgain() {
    SupportRules.setEnforced(true);
  }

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
  void writesCellText() throws Exception {
    Path file = Files.createTempFile("sheet", ".xml");
    Files.copy(Path.of("src/test/resources/spreadsheet/cell-text.xml"), file, StandardCopyOption.REPLACE_EXISTING);
    SpreadsheetRead.setCellText(file, 2, 0, "Стало <&>", false);
    SpreadsheetRead.setCellText(file, 2, 3, "Номер", true);
    String xml = Files.readString(file);
    assertThat(xml).contains("<v8:content>Стало &lt;&amp;&gt;</v8:content>");
    assertThat(xml).contains("<parameter>Номер</parameter>");
    assertThat(xml).doesNotContain("Было");
    assertThat(xml).doesNotContain(">Имя<");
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

    SpreadsheetRead.setCellText(file, 9, 1, "Отправитель:", false);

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
    SpreadsheetRead.setCellText(file, 0, 0, "Подвал", false);
    Map<String, Object> sheet = SpreadsheetRead.read(file, SchemaVersion.V2_20);
    assertThat(cellText(sheet, 0, 0)).isEqualTo("Подвал");
    assertThat(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)).contains("MOXCEL");
  }

  @Test
  void readsBorderOfFormat() throws Exception {
    Map<String, Object> sheet = SpreadsheetRead.read(Path.of("src/test/resources/spreadsheet/border.xml"), SchemaVersion.V2_20);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> formats = (List<Map<String, Object>>) sheet.get("formats");
    assertThat(formats.get(0)).containsEntry("border", 1).doesNotContainKeys("leftBorder", "topBorder");
    assertThat(formats.get(1)).containsEntry("leftBorder", 0).containsEntry("bottomBorder", 1).doesNotContainKey("border");
  }

  @Test
  void refusesCellOfTemplateClosedBySupport(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path template = lockedCommonTemplate(temp);
    byte[] before = Files.readAllBytes(template);

    assertThatThrownBy(() -> SpreadsheetRead.setCellText(template, 2, 0, "Стало", false))
      .isInstanceOf(IllegalStateException.class)
      .hasMessageStartingWith("Объект на поддержке поставщика «Поставщик» без возможности изменения.");
    assertThat(Files.readAllBytes(template)).isEqualTo(before);

    SupportRules.setEnforced(false);
    SpreadsheetRead.setCellText(template, 2, 0, "Стало", false);
    assertThat(Files.readString(template)).contains("<v8:content>Стало</v8:content>");
  }

  @Test
  void applyMutationChannelRefusesCellOfTemplateClosedBySupport(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path template = lockedCommonTemplate(temp);
    byte[] before = Files.readAllBytes(template);
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("op", "cf-spreadsheet-set-cell");
    params.put("objectXml", template.toString());
    params.put("payloadJson", new Gson().toJson(Map.of("row", 2, "column", 0, "text", "Стало", "parameter", false)));

    assertThat(applyMutation(temp, params)).isEqualTo(2);
    assertThat(Files.readAllBytes(template)).isEqualTo(before);

    params.put("ignoreSupport", true);
    assertThat(applyMutation(temp, params)).isZero();
    assertThat(Files.readString(template)).contains("<v8:content>Стало</v8:content>");
  }

  @Test
  void refusesCellOfEdtTemplateClosedBySupport(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path template = edtTemplate(temp, SupportRules.MODE_EDITABLE, "ChangesNotAllowed");
    byte[] before = Files.readAllBytes(template);

    assertThatThrownBy(() -> SpreadsheetRead.setCellText(template, 2, 0, "Стало", false))
      .isInstanceOf(IllegalStateException.class)
      .hasMessageStartingWith("Объект на поддержке поставщика «Фирма \"1С\"» без возможности изменения.");
    assertThat(Files.readAllBytes(template)).isEqualTo(before);

    SupportRules.setEnforced(false);
    SpreadsheetRead.setCellText(template, 2, 0, "Стало", false);
    assertThat(Files.readString(template)).contains("<v8:content>Стало</v8:content>");
  }

  @Test
  void writesCellOfEdtTemplateOpenInClosedDocument(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path template = edtTemplate(temp, SupportRules.MODE_NOT_EDITABLE, "ChangesAllowed");

    SpreadsheetRead.setCellText(template, 2, 0, "Стало", false);

    assertThat(Files.readString(template)).contains("<v8:content>Стало</v8:content>");
  }

  @Test
  void writesMxlInsideConfigurationWithUnreadableSupportRules(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
    Path root = SamplesSubmodulePaths.copy(SamplesSubmodulePaths.bareObjects(SchemaVersion.V2_20), temp.resolve("cf"));
    Files.createDirectories(SupportRules.rulesPath(root).getParent());
    Files.writeString(SupportRules.rulesPath(root), "не правила поддержки", StandardCharsets.UTF_8);
    Path file = Files.createDirectories(root.resolve("docs")).resolve("Образец.mxl");
    Files.copy(mxl("cell.txt"), file);

    SpreadsheetRead.setCellText(file, 0, 0, "Подвал", false);

    assertThat(cellText(SpreadsheetRead.read(file, SchemaVersion.V2_20), 0, 0)).isEqualTo("Подвал");
  }

  private static Path lockedCommonTemplate(Path temp) throws IOException {
    Path root = SamplesSubmodulePaths.copy(SamplesSubmodulePaths.bareObjects(SchemaVersion.V2_20), temp.resolve("cf"));
    Path templates = root.resolve("CommonTemplates");
    Matcher uuid = Pattern.compile("<CommonTemplate uuid=\"([^\"]+)\"")
      .matcher(Files.readString(templates.resolve("ОбщийМакет1.xml"), StandardCharsets.UTF_8));
    assertThat(uuid.find()).isTrue();
    Path template = Files.createDirectories(templates.resolve("ОбщийМакет1").resolve("Ext")).resolve("Template.xml");
    Files.copy(Path.of("src/test/resources/spreadsheet/cell-text.xml"), template);
    lock(root, uuid.group(1));
    return template;
  }

  /** Макет документа Заказ проекта EDT: режим документа и режим макета в файле поставки. */
  private static Path edtTemplate(Path temp, int ownerMode, String templateMode) throws IOException {
    Path project = SamplesSubmodulePaths.copy(Path.of("src/test/resources/edt-support/Основа"), temp.resolve("Основа"));
    Path document = project.resolve("src/Documents/Заказ/Заказ.mdo");
    String uuid = "ffffffff-6666-4666-8666-666666666666";
    Files.writeString(document, Files.readString(document).replace("</mdclass:Document>",
      "  <templates uuid=\"" + uuid + "\">\n    <name>Макет</name>\n  </templates>\n</mdclass:Document>"));
    EdtSupportRules.setModeForFile(document, ownerMode, false, null);
    Path distr = project.resolve("src/Configuration/Configuration.distr");
    Files.writeString(distr, Files.readString(distr).replace("  </parentConfigurationInfos>",
      "    <items userId=\"" + uuid + "\" parentId=\"" + uuid + "\" userMode=\"" + templateMode + "\" used=\"true\"/>\n"
        + "  </parentConfigurationInfos>"));
    Path template = Files.createDirectories(document.resolveSibling("Templates").resolve("Макет")).resolve("Template.mxlx");
    Files.copy(Path.of("src/test/resources/spreadsheet/cell-text.xml"), template);
    return template;
  }

  private static int applyMutation(Path temp, Map<String, ?> params) throws IOException {
    Path paramsFile = Files.createTempFile(temp, "params", ".json");
    Files.writeString(paramsFile, new Gson().toJson(params), StandardCharsets.UTF_8);
    return new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", paramsFile.toString());
  }

  /** Правила поддержки выгрузки с одним объектом поставщика без возможности изменения. */
  private static void lock(Path root, String uuid) throws IOException {
    String rules = "﻿{6,0,1,"
      + "dddddddd-4444-4444-8444-444444444444,0,"
      + "eeeeeeee-5555-4555-8555-555555555555,"
      + "\"1.0.0.1\",\"Поставщик\",\"Поставка\",1,"
      + "0,0," + uuid + "," + uuid + ","
      + "0,0,0,0,0,0,0,0,0,0,0,0,0,0,0}";
    Files.createDirectories(SupportRules.vendorPayloadDir(root));
    Files.writeString(SupportRules.vendorPayloadDir(root).resolve("Поставка.cf"), "поставка");
    Files.writeString(SupportRules.rulesPath(root), rules, StandardCharsets.UTF_8);
  }

  @SuppressWarnings("unchecked")
  private static List<String> areas(Map<String, Object> sheet) {
    return ((List<Map<String, Object>>) sheet.get("areas")).stream()
      .map(area -> String.valueOf(area.get("name")))
      .toList();
  }

  @SuppressWarnings("unchecked")
  private static String cellText(Map<String, Object> sheet, int row, int column) {
    for (Map<String, Object> item : (List<Map<String, Object>>) sheet.get("rows")) {
      if (((Number) item.get("index")).intValue() != row) {
        continue;
      }
      for (Map<String, Object> cell : (List<Map<String, Object>>) item.get("cells")) {
        if (((Number) cell.get("column")).intValue() == column) {
          return String.valueOf(cell.get("text"));
        }
      }
    }
    return "";
  }

  @SuppressWarnings("unchecked")
  private static String parameter(Map<String, Object> sheet, int row, int column) {
    for (Map<String, Object> item : (List<Map<String, Object>>) sheet.get("rows")) {
      if (((Number) item.get("index")).intValue() != row) {
        continue;
      }
      for (Map<String, Object> cell : (List<Map<String, Object>>) item.get("cells")) {
        if (((Number) cell.get("column")).intValue() == column && Boolean.TRUE.equals(cell.get("parameter"))) {
          return String.valueOf(cell.get("text"));
        }
      }
    }
    return "";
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
