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

import io.github.yellowhammer.designerxml.SchemaVersion;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Файл версий меняется только по явному вызову публичного API сверки. */
class ConfigDumpInfoSyncTest {

  private static final SchemaVersion VERSION = SchemaVersion.V2_20;
  private static final Pattern ENTRY_NAME = Pattern.compile("<Metadata name=\"([^\"]+)\"");

  @TempDir
  Path workspace;

  private Path cf;
  private Path configurationXml;

  @BeforeEach
  void createDump() throws Exception {
    cf = workspace.resolve("cf");
    EmptyCfScaffold.writeEmptyTree(cf, CfLayout.DEFAULT_CONFIGURATION_NAME, null, null, null, VERSION);
    configurationXml = cf.resolve(CfLayout.CONFIGURATION_XML);
    ConfigDumpInfoXml.write(cf, VERSION);
  }

  @Test
  void изменениеСоставаНеПерезаписываетФайлВерсий() throws Exception {
    Path info = cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML);
    byte[] empty = Files.readAllBytes(info);
    String name = MdObjectAdd.addWithNextAvailableName(configurationXml, VERSION, MdObjectAddType.CATALOG, null, false);
    assertThat(Files.readAllBytes(info)).isEqualTo(empty);

    ConfigDumpInfoSync.sync(cf);
    byte[] before = Files.readAllBytes(info);
    assertThat(before).isNotEqualTo(empty);
    String tag = MdObjectAddType.CATALOG.configurationXmlTag();
    Path original = CfLayout.catalogObjectXml(cf, name);
    String copy = name + "Копия";
    CfMdObjectMutations.duplicate(configurationXml, original, tag, name, copy);
    assertThat(Files.readAllBytes(info)).isEqualTo(before);

    String renamed = name + "НовоеИмя";
    CfMdObjectMutations.rename(configurationXml, original, tag, name, renamed);
    assertThat(Files.readAllBytes(info)).isEqualTo(before);
    CfMdObjectMutations.delete(configurationXml, CfLayout.catalogObjectXml(cf, renamed), tag, renamed);
    assertThat(Files.readAllBytes(info)).isEqualTo(before);
    assertThat(CfLayout.catalogObjectXml(cf, copy)).isRegularFile();
  }

  @Test
  void общийМакетСкдНеПерезаписываетФайлВерсий() throws Exception {
    String name = MdObjectAddType.COMMON_TEMPLATE.namePrefix() + "1";
    byte[] before = Files.readAllBytes(cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML));
    DcsTemplateScaffold.add(configurationXml, VERSION, name, false);
    assertThat(Files.readAllBytes(cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML))).isEqualTo(before);
    DcsTemplateScaffold.remove(configurationXml, VERSION, name);
    assertThat(Files.readAllBytes(cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML))).isEqualTo(before);
  }

  @Test
  void добавленныйОбъектПопадаетВСлужебныйФайл() throws Exception {
    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    ConfigDumpInfoSync.sync(cf);

    assertThat(entryNames()).contains("Catalog.Валюты");
  }

  @Test
  void идентификаторЗаписиСовпадаетСИдентификаторомОбъекта() throws Exception {
    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    ConfigDumpInfoSync.sync(cf);

    String objectXml = Files.readString(CfLayout.catalogObjectXml(cf, "Валюты"), StandardCharsets.UTF_8);
    Matcher uuid = Pattern.compile("uuid=\"([^\"]+)\"").matcher(objectXml);
    assertThat(uuid.find()).isTrue();

    assertThat(dumpInfo()).contains("<Metadata name=\"Catalog.Валюты\" id=\"" + uuid.group(1) + "\"");
  }

  @Test
  void версияНовойЗаписиЗаполненаНулями() throws Exception {
    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    ConfigDumpInfoSync.sync(cf);

    assertThat(dumpInfo()).contains("configVersion=\"" + ConfigDumpInfoSync.UNKNOWN_CONFIG_VERSION + "\"");
  }

  @Test
  void удалённыйОбъектИзСлужебногоФайлаУходит() throws Exception {
    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    MdObjectAdd.add(configurationXml, "Организации", VERSION, MdObjectAddType.CATALOG, null, false);
    ConfigDumpInfoSync.sync(cf);

    CfMdObjectMutations.delete(configurationXml, CfLayout.catalogObjectXml(cf, "Валюты"), "Catalog", "Валюты");
    ConfigDumpInfoSync.sync(cf);

    assertThat(entryNames()).containsExactlyInAnyOrder("Language.Русский", "Catalog.Организации");
  }

  @Test
  void переименованныйОбъектЗаписанПодНовымИменем() throws Exception {
    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    ConfigDumpInfoSync.sync(cf);

    CfMdObjectMutations.rename(
      configurationXml, CfLayout.catalogObjectXml(cf, "Валюты"), "Catalog", "Валюты", "Деньги");
    ConfigDumpInfoSync.sync(cf);

    assertThat(entryNames()).containsExactlyInAnyOrder("Language.Русский", "Catalog.Деньги");
  }

  @Test
  void послеСерииМутацийСоставСовпадает() throws Exception {
    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    MdObjectAdd.add(configurationXml, "Организации", VERSION, MdObjectAddType.CATALOG, null, false);
    MdObjectAdd.add(configurationXml, "СтавкаНДС", VERSION, MdObjectAddType.ENUM, null, false);
    ConfigDumpInfoSync.sync(cf);
    CfMdObjectMutations.delete(
      configurationXml, CfLayout.catalogObjectXml(cf, "Организации"), "Catalog", "Организации");
    ConfigDumpInfoSync.sync(cf);
    CfMdObjectMutations.rename(
      configurationXml, CfLayout.objectXmlInSubdir(cf, "Enums", "СтавкаНДС"), "Enum", "СтавкаНДС", "СтавкиНДС");
    ConfigDumpInfoSync.sync(cf);

    assertThat(entryNames()).containsExactlyInAnyOrder("Catalog.Валюты", "Enum.СтавкиНДС", "Language.Русский");
  }

  @Test
  void записиСуществующихОбъектовПереносятсяВместеСВложенными() throws Exception {
    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    ConfigDumpInfoSync.sync(cf);
    Path dumpInfo = cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML);
    String withChild = dumpInfo()
      .replaceFirst(
        "<Metadata name=\"Catalog\\.Валюты\"([^/]*)/>",
        "<Metadata name=\"Catalog.Валюты\"$1>\n"
          + "\t\t\t<Metadata name=\"Catalog.Валюты.Attribute.Код\" id=\"вложенный\"/>\n"
          + "\t\t</Metadata>");
    Files.writeString(dumpInfo, withChild, StandardCharsets.UTF_8);

    MdObjectAdd.add(configurationXml, "Организации", VERSION, MdObjectAddType.CATALOG, null, false);
    ConfigDumpInfoSync.sync(cf);

    assertThat(dumpInfo()).contains("<Metadata name=\"Catalog.Валюты.Attribute.Код\" id=\"вложенный\"/>");
    assertThat(entryNames()).contains("Catalog.Валюты", "Catalog.Организации");
  }

  @Test
  void записьСамойКонфигурацииОстаётся() throws Exception {
    Path dumpInfo = cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML);
    Files.writeString(
      dumpInfo,
      Files.readString(dumpInfo, StandardCharsets.UTF_8).replace(
        "<ConfigVersions/>",
        "<ConfigVersions>\n\t\t<Metadata name=\"Configuration.Конфигурация\" id=\"корень\"/>\n\t</ConfigVersions>"),
      StandardCharsets.UTF_8);

    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    ConfigDumpInfoSync.sync(cf);

    // в ChildObjects записи конфигурации нет и быть не может: сверка состава её не касается
    assertThat(dumpInfo()).contains("<Metadata name=\"Configuration.Конфигурация\" id=\"корень\"/>");
    assertThat(entryNames()).contains("Catalog.Валюты");
  }

  @Test
  void записиЧастейОбъектаЖивутВместеСНим() throws Exception {
    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    MdObjectAdd.add(configurationXml, "Организации", VERSION, MdObjectAddType.CATALOG, null, false);
    ConfigDumpInfoSync.sync(cf);
    Path dumpInfo = cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML);
    // платформа держит записи частей объекта рядом с ним, на том же уровне
    Files.writeString(
      dumpInfo,
      dumpInfo().replace(
        "</ConfigVersions>",
        "\t<Metadata name=\"Catalog.Валюты.Form.ФормаСписка\" id=\"форма\"/>\n"
          + "\t<Metadata name=\"Catalog.Организации.Help\" id=\"справка\"/>\n"
          + "\t</ConfigVersions>"),
      StandardCharsets.UTF_8);

    CfMdObjectMutations.delete(
      configurationXml, CfLayout.catalogObjectXml(cf, "Организации"), "Catalog", "Организации");
    ConfigDumpInfoSync.sync(cf);

    String after = dumpInfo();
    assertThat(after).contains("Catalog.Валюты.Form.ФормаСписка");
    assertThat(after).doesNotContain("Catalog.Организации");

    // В том числе когда платформа выгрузила запись формы без записи владельца.
    String crlf = after.replace("\r\n", "\n").replaceFirst("(?m)^\\t+<Metadata name=\"Catalog\\.Валюты\"[^>]+/>\\n", "")
      .replace("\n", "\r\n");
    assertThat(crlf).doesNotContain("name=\"Catalog.Валюты\"");
    Files.writeString(dumpInfo, crlf);
    CfMdObjectMutations.rename(configurationXml, CfLayout.catalogObjectXml(cf, "Валюты"),
      "Catalog", "Валюты", "ДенежныеЕдиницы");
    assertThat(dumpInfo()).isEqualTo(crlf);
  }

  @Test
  void безСлужебногоФайлаМутацииРаботаютКакРаньше() throws Exception {
    Files.delete(cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML));

    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);

    assertThat(cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML)).doesNotExist();
    assertThat(CfLayout.catalogObjectXml(cf, "Валюты")).exists();
  }

  private String dumpInfo() throws IOException {
    return Files.readString(cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML), StandardCharsets.UTF_8);
  }

  /** Имена записей верхнего уровня: вложенные содержат больше двух частей и сюда не попадают. */
  private List<String> entryNames() throws IOException {
    List<String> names = new ArrayList<>();
    Matcher matcher = ENTRY_NAME.matcher(dumpInfo());
    while (matcher.find()) {
      if (matcher.group(1).split("\\.").length == 2) {
        names.add(matcher.group(1));
      }
    }
    return names;
  }
}
