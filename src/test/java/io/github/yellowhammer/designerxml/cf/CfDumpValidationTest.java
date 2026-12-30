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
import io.github.yellowhammer.designerxml.Ssl31SubmodulePaths;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Проверка выгрузки: целая выгрузка находок не даёт, испорченная - даёт ровно ту, что ждём.
 *
 * <p>Выгрузка для проверок собирается тем же кодом, которым инструмент создаёт конфигурацию и
 * объекты: если проверка начнёт ругаться на собственный результат, тест это покажет.
 */
class CfDumpValidationTest {

  private static final SchemaVersion VERSION = SchemaVersion.V2_20;

  @TempDir
  Path workspace;

  private Path cf;
  private Path configurationXml;

  @BeforeEach
  void createDump() throws Exception {
    cf = workspace.resolve("cf");
    EmptyCfScaffold.writeEmptyTree(cf, CfLayout.DEFAULT_CONFIGURATION_NAME, null, null, null, VERSION);
    configurationXml = cf.resolve(CfLayout.CONFIGURATION_XML);
    MdObjectAdd.add(configurationXml, "Валюты", VERSION, MdObjectAddType.CATALOG, null, false);
    MdObjectAdd.add(configurationXml, "СтавкаНДС", VERSION, MdObjectAddType.ENUM, null, false);
  }

  @Test
  void целаяВыгрузкаНаходокНеДаёт() throws IOException {
    assertThat(CfDumpValidation.validate(cf)).isEmpty();
  }

  @Test
  void каталогБезConfigurationXmlНеСчитаетсяВыгрузкой() throws IOException {
    List<CfDumpFinding> findings = CfDumpValidation.validate(workspace.resolve("пусто"));

    assertThat(findings).singleElement()
      .extracting(CfDumpFinding::kind).isEqualTo(CfDumpValidation.KIND_CONFIGURATION_MISSING);
  }

  @Test
  void неподдерживаемаяВерсияФорматаОстанавливаетПроверку() throws IOException {
    replaceInConfiguration("version=\"2.20\"", "version=\"9.99\"");

    List<CfDumpFinding> findings = CfDumpValidation.validate(cf);

    assertThat(findings).singleElement()
      .extracting(CfDumpFinding::kind).isEqualTo(CfDumpValidation.KIND_VERSION_UNSUPPORTED);
    assertThat(findings.get(0).message()).contains("9.99");
  }

  @Test
  void объявленныйОбъектБезФайла() throws IOException {
    Files.delete(CfLayout.catalogObjectXml(cf, "Валюты"));

    assertThat(CfDumpValidation.validate(cf))
      .singleElement()
      .satisfies(finding -> {
        assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_MISSING_FILE);
        assertThat(finding.objectName()).isEqualTo("Валюты");
        assertThat(finding.path()).isEqualTo("Catalogs/Валюты.xml");
      });
  }

  @Test
  void файлОбъектаБезОбъявленияВСоставе() throws IOException {
    Files.copy(CfLayout.catalogObjectXml(cf, "Валюты"), CfLayout.catalogObjectXml(cf, "Забытый"));

    assertThat(CfDumpValidation.validate(cf))
      .singleElement()
      .satisfies(finding -> {
        assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_ORPHAN_FILE);
        assertThat(finding.objectType()).isEqualTo("Catalog");
        assertThat(finding.objectName()).isEqualTo("Забытый");
      });
  }

  @Test
  void объектОбъявленДважды() throws IOException {
    replaceInConfiguration("<Catalog>Валюты</Catalog>", "<Catalog>Валюты</Catalog><Catalog>Валюты</Catalog>");

    assertThat(CfDumpValidation.validate(cf))
      .singleElement()
      .extracting(CfDumpFinding::kind).isEqualTo(CfDumpValidation.KIND_DUPLICATE_ENTRY);
  }

  @Test
  void неизвестныйТипВСоставе() throws IOException {
    replaceInConfiguration("<Catalog>Валюты</Catalog>", "<Catalog>Валюты</Catalog><QuantumRegister>Кубиты</QuantumRegister>");

    assertThat(CfDumpValidation.validate(cf))
      .extracting(CfDumpFinding::kind)
      .containsOnlyOnce(CfDumpValidation.KIND_UNKNOWN_TYPE);
  }

  @Test
  void типыВСоставеИдутНеВТомПорядке() throws IOException {
    replaceInConfiguration(
      "<Language>Русский</Language>",
      "");
    replaceInConfiguration(
      "<Enum>СтавкаНДС</Enum>",
      "<Enum>СтавкаНДС</Enum><Language>Русский</Language>");

    assertThat(CfDumpValidation.validate(cf))
      .singleElement()
      .satisfies(finding -> {
        assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_CHILD_OBJECTS_ORDER);
        assertThat(finding.objectType()).isEqualTo("Language");
      });
  }

  @Test
  void одинИдентификаторПринадлежитДвумОбъектам() throws IOException {
    Path catalog = CfLayout.catalogObjectXml(cf, "Валюты");
    Path enumeration = cf.resolve("Enums/СтавкаНДС.xml");
    Files.writeString(catalog, Files.readString(catalog)
        .replace(ObjectHead.read(catalog).uuid(), ObjectHead.read(enumeration).uuid().toUpperCase(Locale.ROOT)));

    assertThat(CfDumpValidation.validate(cf)).singleElement().satisfies(finding -> {
      assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_DUPLICATE_UUID);
      assertThat(finding.message()).contains("Catalogs/Валюты.xml", "Enums/СтавкаНДС.xml");
    });
  }

  @Test
  void некорректныйИдентификатор() throws IOException {
    Path catalog = CfLayout.catalogObjectXml(cf, "Валюты");
    String original = Files.readString(catalog);
    String uuid = ObjectHead.read(catalog).uuid();
    for (String invalid : List.of("", uuid.substring(1), new UUID(0, 0).toString())) {
      Files.writeString(catalog, original.replace(uuid, invalid));
      assertThat(CfDumpValidation.validate(cf)).extracting(CfDumpFinding::kind)
        .containsExactly(CfDumpValidation.KIND_INVALID_UUID);
    }
  }

  @Test
  void описаниеНеСовпадаетСОбъявлением() throws IOException {
    Path catalog = CfLayout.catalogObjectXml(cf, "Валюты");
    Files.writeString(catalog, ScaffoldPropertyEdit.setLeaf(Files.readString(catalog), "Name", "ДругиеВалюты"));
    assertThat(CfDumpValidation.validate(cf)).singleElement().satisfies(finding -> {
      assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_OBJECT_MISMATCH);
      assertThat(finding.message()).contains("Catalog.Валюты", "Catalog.ДругиеВалюты");
    });

    Files.copy(cf.resolve("Enums/СтавкаНДС.xml"), catalog, StandardCopyOption.REPLACE_EXISTING);
    assertThat(CfDumpValidation.validate(cf)).anySatisfy(finding ->
        assertThat(finding.message()).contains("Catalog.Валюты", "Enum.СтавкаНДС"));
  }

  @Test
  void пустоеОписаниеОбъекта() throws IOException {
    Path catalog = CfLayout.catalogObjectXml(cf, "Валюты");
    String xml = Files.readString(catalog);
    XmlLines.Node object = XmlLines.children(xml, List.of("MetaDataObject")).getFirst();
    Files.writeString(catalog, xml.substring(0, object.start()) + xml.substring(object.end()));

    assertThat(CfDumpValidation.validate(cf)).singleElement().satisfies(finding -> {
      assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_OBJECT_MISMATCH);
      assertThat(finding.message()).contains("Catalog.Валюты").doesNotContain("null");
    });
  }

  @Test
  void вложеннуюПодсистемуИщемТолькоВСвоейВетке() throws Exception {
    String parent = "_ДемоАнкетирование";
    MdObjectAdd.add(configurationXml, parent, VERSION, MdObjectAddType.SUBSYSTEM, null, false);
    Path source = Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Subsystems");
    Path subsystems = cf.resolve("Subsystems");
    Files.copy(source.resolve(parent + ".xml"), subsystems.resolve(parent + ".xml"), StandardCopyOption.REPLACE_EXISTING);
    Path child = source.resolve(parent + "/Subsystems/Респонденты.xml");
    Files.copy(child, Files.createDirectories(subsystems.resolve("ДругаяВетка/Subsystems")).resolve(child.getFileName()));

    assertThat(CfDumpValidation.validate(cf)).anySatisfy(finding -> {
      assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_MISSING_FILE);
      assertThat(finding.path()).isEqualTo("Subsystems/" + parent + ".xml");
      assertThat(finding.objectName()).isEqualTo("Респонденты");
    });

    Path owner = subsystems.resolve(parent + ".xml");
    String xml = Files.readString(owner);
    var childNode = XmlTextRegions.parse(xml).child("Subsystem").child("ChildObjects")
      .children("Subsystem").getLast();
    String commented = xml.substring(0, childNode.start) + "<!--" + xml.substring(childNode.start, childNode.end)
      + "-->" + xml.substring(childNode.end);
    Files.writeString(owner, commented);
    assertThat(CfDumpValidation.validate(cf)).filteredOn(f -> f.kind().equals(CfDumpValidation.KIND_MISSING_FILE))
      .extracting(CfDumpFinding::objectName).doesNotContain(childNode.value());

    Files.writeString(owner, xml);
    Path nested = Files.createDirectories(CfLayout.objectDirectory(owner).resolve("Subsystems"))
      .resolve(child.getFileName());
    Files.writeString(nested, Files.readString(child)
      .replace(ObjectHead.read(child).uuid(), ObjectHead.read(owner).uuid()));
    assertThat(CfDumpValidation.validate(cf)).anySatisfy(finding -> {
      assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_DUPLICATE_UUID);
      assertThat(finding.message()).contains(owner.getFileName().toString(), child.getFileName().toString());
    });
  }

  @Test
  void версияФорматаОбъектаОтличаетсяОтКонфигурации() throws IOException {
    Path catalog = CfLayout.catalogObjectXml(cf, "Валюты");
    Files.writeString(
      catalog,
      Files.readString(catalog, StandardCharsets.UTF_8).replace("version=\"2.20\"", "version=\"2.19\""),
      StandardCharsets.UTF_8);

    assertThat(CfDumpValidation.validate(cf))
      .singleElement()
      .satisfies(finding -> {
        assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_VERSION_MISMATCH);
        assertThat(finding.message()).contains("2.19").contains("2.20");
      });
  }

  @Test
  void файлОбъектаБезВерсииФормата() throws IOException {
    Files.writeString(
      CfLayout.catalogObjectXml(cf, "Валюты"),
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Каша/>\n",
      StandardCharsets.UTF_8);

    assertThat(CfDumpValidation.validate(cf))
      .singleElement()
      .satisfies(finding -> {
        assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_VERSION_UNREADABLE);
        assertThat(finding.objectName()).isEqualTo("Валюты");
      });
  }

  @Test
  void ссылкаНаНесуществующийОбъект() throws IOException {
    replaceInConfiguration(
      "<ChildObjects>",
      "<DefaultRoles><xr:Item xsi:type=\"xr:MDObjectRef\">Role.ПолныеПрава</xr:Item></DefaultRoles><ChildObjects>");

    assertThat(CfDumpValidation.validate(cf))
      .singleElement()
      .satisfies(finding -> {
        assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_DANGLING_REFERENCE);
        assertThat(finding.objectName()).isEqualTo("ПолныеПрава");
      });
  }

  @Test
  void ссылкаНаЯзыкИзЭталонаЦелая() throws IOException {
    assertThat(Files.readString(configurationXml, StandardCharsets.UTF_8)).contains("Language.Русский");

    assertThat(CfDumpValidation.validate(cf)).isEmpty();
  }

  @Test
  void версияПредыдущейВыгрузкиНеВлияетНаПроверку() throws IOException {
    ConfigDumpInfoXml.write(cf, SchemaVersion.V2_19);

    assertThat(CfDumpValidation.validate(cf)).isEmpty();
  }

  @Test
  void послеПереименованияИУдаленияСнимокМожетСодержатьСтароеИмя() throws Exception {
    String name = MdObjectAdd.addWithNextAvailableName(configurationXml, VERSION, MdObjectAddType.CATALOG, null, false);
    String tag = MdObjectAddType.CATALOG.configurationXmlTag();
    ConfigDumpInfoXml.write(cf, VERSION);
    ConfigDumpInfoSync.sync(cf);
    Path info = cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML);
    byte[] before = Files.readAllBytes(info);
    assertThat(Files.readString(info)).contains(tag + "." + name);

    String renamed = name + "НовоеИмя";
    CfMdObjectMutations.rename(configurationXml, CfLayout.catalogObjectXml(cf, name), tag, name, renamed);
    assertThat(CfDumpValidation.validate(cf)).isEmpty();
    assertThat(Files.readAllBytes(info)).isEqualTo(before);

    ConfigDumpInfoSync.sync(cf);
    assertThat(Files.readString(info)).contains(tag + "." + renamed);
    CfMdObjectMutations.delete(configurationXml, CfLayout.catalogObjectXml(cf, renamed), tag, renamed);
    assertThat(CfDumpValidation.validate(cf)).isEmpty();
  }

  @Test
  void нечитаемыйСнимокНеМешаетНайтиОтсутствующийОбъект() throws Exception {
    String name = MdObjectAdd.addWithNextAvailableName(configurationXml, VERSION, MdObjectAddType.CATALOG, null, false);
    Files.delete(CfLayout.catalogObjectXml(cf, name));
    // Если проверка попытается прочитать файл как UTF-8, она завершится ошибкой декодирования.
    Files.write(cf.resolve(CfLayout.CONFIG_DUMP_INFO_XML), new byte[] {(byte) 0xff});

    assertThat(CfDumpValidation.validate(cf)).singleElement().satisfies(finding -> {
      assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_MISSING_FILE);
      assertThat(finding.objectName()).isEqualTo(name);
    });
  }

  private void replaceInConfiguration(String from, String to) throws IOException {
    String text = Files.readString(configurationXml, StandardCharsets.UTF_8);
    assertThat(text).contains(from);
    Files.writeString(configurationXml, text.replace(from, to), StandardCharsets.UTF_8);
  }
}
