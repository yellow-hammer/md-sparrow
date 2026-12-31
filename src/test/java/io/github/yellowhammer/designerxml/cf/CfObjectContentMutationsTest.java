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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import javax.xml.XMLConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Содержимое объекта переезжает вместе с описанием.
 *
 * <p>Формы, макеты, команды и модули лежат в каталоге рядом с описанием, и описание
 * ссылается на них именами. Каталог, оставшийся под прежним именем, делает выгрузку
 * незагружаемой, поэтому переименование, копирование и удаление ведут его за собой.
 */
class CfObjectContentMutationsTest {

  private static final SchemaVersion VERSION = SchemaVersion.V2_20;
  private static final Pattern FORM_UUID = Pattern.compile("<Form uuid=\"([^\"]+)\"");
  private static final Pattern GENERATED_TYPE_NAME = Pattern.compile("<xr:GeneratedType\\s+name=\"([^\"]+)\"");

  @TempDir
  Path workspace;

  private Path cf;
  private Path configurationXml;
  private Path objectXml;

  @BeforeEach
  void createDumpWithContent() throws Exception {
    cf = workspace.resolve("cf");
    EmptyCfScaffold.writeEmptyTree(cf, CfLayout.DEFAULT_CONFIGURATION_NAME, null, null, null, VERSION);
    configurationXml = cf.resolve(CfLayout.CONFIGURATION_XML);
    MdObjectAdd.add(configurationXml, "Заказы", VERSION, MdObjectAddType.CATALOG, null, false);
    objectXml = CfLayout.catalogObjectXml(cf, "Заказы");
    copyContent(Path.of("src", "test", "resources", "cf-object-content").toAbsolutePath(), content("Заказы"));
  }

  @Test
  void переименованиеВедётКаталогСодержимогоЗаСобой() throws Exception {
    CfMdObjectMutations.rename(configurationXml, objectXml, "Catalog", "Заказы", "Продажи");

    assertThat(content("Заказы")).doesNotExist();
    assertThat(content("Продажи").resolve("Forms/ФормаСписка.xml")).exists();
    assertThat(content("Продажи").resolve("Ext/ManagerModule.bsl")).exists();
  }

  @Test
  void кавычкиВКомментарияхСохраняютсяКакВВыгрузке() throws Exception {
    Path constants = Ssl31SubmodulePaths.configurationXml().getParent().resolve("Constants");
    Path source = constants.resolve("ПараметрыАдминистрированияИБ.xml");
    Path file = Files.copy(source, workspace.resolve(source.getFileName()));
    var dto = MdObjectPropertiesEdit.readDto(file, VERSION);
    String original = dto.comment;
    assertThat(original).contains("\"");
    dto.comment = dto.internalName;
    MdObjectPropertiesEdit.writeDto(file, VERSION, dto);
    dto = MdObjectPropertiesEdit.readDto(file, VERSION);
    assertThat(dto.comment).isEqualTo(dto.internalName);
    dto.comment = original;
    MdObjectPropertiesEdit.writeDto(file, VERSION, dto);
    assertThat(Files.readAllBytes(file)).isEqualTo(Files.readAllBytes(source));
  }

  @ParameterizedTest
  @CsvSource({
    "Catalog,Catalogs,_ДемоОрганизации,TabularSection.КонтактнаяИнформация",
    "Document,Documents,_ДемоЗаказПокупателя,Attribute.Контрагент",
    "Document,Documents,ТелефонныйЗвонок,Form.",
    "ChartOfAccounts,ChartsOfAccounts,_ДемоОсновной,StandardAttribute.Code",
    "Task,Tasks,ЗадачаИсполнителя,AddressingAttribute."
  })
  void обновляетСобственныеПутиИСохраняетЧужие(String kind, String folder, String name, String path) throws Exception {
    Path designer = Path.of(System.getProperty("fixtures.ssl31.root"), "src", "cf", folder, name + ".xml");
    Path edt = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src", folder, name, name + ".mdo");
    String ref = kind + "." + name;
    for (Path file : List.of(designer, edt)) {
      String original = Files.readString(file);
      assertThat(original).contains(ref + "." + path);
      String updated = ObjectSelfReferences.rename(original, kind, name, name + "Копия");
      assertThat(updated).as(file.toString()).isEqualTo(original
        .replaceAll("(" + kind + "(?:Ref|Object|RecordSet|RecordKey|List|Manager|Selection)?\\." + name + ")(?=[.<])",
          "$1Копия"));
    }
  }

  static List<Arguments> documentFormsWithJournal() throws IOException {
    Path documents = Ssl31SubmodulePaths.configurationXml().getParent().resolve("Documents");
    Path edt = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src", "Documents");
    Pattern journal = Pattern.compile("DocumentJournal\\.([^.]+)");
    List<Arguments> cases = new ArrayList<>();
    try (var forms = Files.find(documents, 5, (p, a) -> p.endsWith("Form.xml"))) {
      for (Path source : forms.toList()) {
        Path relative = documents.relativize(source);
        String document = relative.getName(0).toString();
        var root = XmlGraphReader.parse(source).getDocumentElement();
        for (var parameter : XmlGraphReader.descendantsLocal(root, "Parameter")) {
          String type = parameter.getAttributeNS(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "type");
          Matcher match = journal.matcher(parameter.getTextContent().trim());
          if (type.endsWith(":MDObjectRef") && match.matches() && !document.equalsIgnoreCase(match.group(1))) {
            cases.add(Arguments.of(documents, relative, match.group(1)));
            cases.add(Arguments.of(edt, relative.subpath(0, 3).resolve("Form.form"), match.group(1)));
          }
        }
      }
    }
    assertThat(cases).as("формы документов со ссылкой на журнал").isNotEmpty();
    return cases;
  }

  @ParameterizedTest(name = "{1}")
  @MethodSource("documentFormsWithJournal")
  void переименованиеДокументаНеМеняетСсылкуНаОдноимённыйЖурнал(Path documents, Path relative, String journal)
      throws IOException {
    String document = relative.getName(0).toString();
    Path owner = workspace.resolve(document);
    Path form = workspace.resolve(relative);
    Files.createDirectories(form.getParent());
    Files.copy(documents.resolve(relative), form);
    String before = Files.readString(form);
    assertThat(before).contains("DocumentObject." + document + "<", "DocumentJournal." + journal + "<");

    ObjectSelfReferences.renameInForms(owner, "Document", document, journal);
    assertThat(Files.readString(form)).contains("DocumentObject." + journal + "<", "DocumentJournal." + journal + "<")
      .doesNotContain("DocumentObject." + document + "<");
    ObjectSelfReferences.renameInForms(owner, "Document", journal, document);
    assertThat(Files.readString(form)).isEqualTo(before);
  }

  @Test
  void ссылкиНаВладельцаСледуютЗаКопиейИПереименованием() throws Exception {
    Path source = Ssl31SubmodulePaths.configurationXml().getParent().resolve("Catalogs/Валюты.xml");
    String name = MetaDataObjectHeadReader.readObject(source).name();
    Path catalog = CfLayout.catalogObjectXml(cf, name);
    MdObjectAdd.add(configurationXml, name, VERSION, MdObjectAddType.CATALOG, null, false);
    Files.copy(source, catalog, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    copyContent(source.resolveSibling(name).resolve("Forms"), content(name).resolve("Forms"));
    Path list = content(name).resolve("Forms/ФормаСписка/Ext/Form.xml");
    String table = MdObjectAddType.CATALOG.namePrefix() + "." + name;
    String comment = "// ИЗ " + table;
    String literal = "\"ИЗ " + table + "\"";
    Files.writeString(list, Files.readString(list).replace("ВЫБРАТЬ", comment + "\nВЫБРАТЬ " + literal + " КАК Текст,"));
    String copy = name + "Копия";
    String renamed = name + "Новые";
    CfMdObjectMutations.duplicate(configurationXml, catalog, "Catalog", name, copy);
    CfMdObjectMutations.rename(configurationXml, CfLayout.catalogObjectXml(cf, copy), "Catalog", copy, renamed);

    assertThat(Files.readString(catalog)).isEqualTo(Files.readString(source));
    assertThat(Files.readString(CfLayout.catalogObjectXml(cf, renamed)))
      .contains("Catalog." + renamed + ".Form.", "cfg:CatalogRef." + renamed, "Catalog." + renamed + ".EmptyRef")
      .doesNotContain("Catalog." + name + ".");
    assertThat(Files.readString(content(renamed).resolve("Forms/ФормаСписка/Ext/Form.xml")))
      .contains("Catalog." + renamed + "<", "Справочник." + renamed + " КАК " + name, comment, literal);
    assertThat(Files.readString(content(renamed).resolve("Forms/ФормаЭлемента/Ext/Form.xml")))
      .contains("cfg:CatalogObject." + renamed + "<");
  }

  @Test
  void переименованиеОбновляетИменаПорождаемыхТипов() throws Exception {
    String oldName = "Заказы";
    String newName = "Продажи";
    MdObjectChildMutations.addTabularSection(objectXml, VERSION, oldName);
    List<String> before = generatedTypeNames(objectXml);

    CfMdObjectMutations.rename(configurationXml, objectXml, "Catalog", oldName, newName);

    List<String> actual = generatedTypeNames(CfLayout.catalogObjectXml(cf, newName));
    List<String> expected = before.stream()
      .map(name -> name.replaceFirst("\\." + Pattern.quote(oldName) + "(?=\\.|$)", "." + newName))
      .toList();
    assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);
    assertThat(actual).contains("CatalogTabularSection." + newName + "." + oldName);
  }

  @Test
  void переименованиеВЗанятоеИмяОтклоняется() throws Exception {
    MdObjectAdd.add(configurationXml, "Продажи", VERSION, MdObjectAddType.CATALOG, null, false);

    assertThatThrownBy(() -> CfMdObjectMutations.rename(configurationXml, objectXml, "Catalog", "Заказы", "Продажи"))
      .isInstanceOf(IllegalArgumentException.class)
      .hasMessage("Справочник «Продажи» уже есть.");
    assertThat(objectXml).exists();
  }

  @Test
  void другойФайлИлиКонфигурацияНеМеняютсяПриОшибкеВПути() throws Exception {
    var object = MetaDataObjectHeadReader.readObject(objectXml);
    String other = MdObjectAdd.addWithNextAvailableName(configurationXml, VERSION, MdObjectAddType.CATALOG, null, false);
    Path second = CfLayout.catalogObjectXml(cf, other);
    Path foreign = workspace.resolve("other").resolve(cf.relativize(objectXml));
    Files.createDirectories(foreign.getParent());
    Files.copy(objectXml, foreign);
    byte[] before = Files.readAllBytes(configurationXml);
    for (Path wrong : List.of(second, foreign)) {
      assertThatThrownBy(() -> CfMdObjectMutations.delete(configurationXml, wrong, object.type(), object.name()))
        .isInstanceOf(IllegalArgumentException.class);
      assertThat(wrong).exists();
      assertThat(content(object.name())).isDirectory();
    }
    Files.copy(second, objectXml, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    assertThatThrownBy(() -> CfMdObjectMutations.delete(configurationXml, objectXml, object.type(), object.name()))
      .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readAllBytes(configurationXml)).isEqualTo(before);
    assertThat(objectXml).exists();
  }

  @Test
  void удалениеУноситКаталогСодержимого() throws Exception {
    CfMdObjectMutations.delete(configurationXml, objectXml, "Catalog", "Заказы");

    assertThat(content("Заказы")).doesNotExist();
    assertThat(objectXml).doesNotExist();
  }

  @Test
  void копияПолучаетСвоёСодержимоеСоСвоимиИдентификаторами() throws Exception {
    String before = formUuid(content("Заказы"));

    CfMdObjectMutations.duplicate(configurationXml, objectXml, "Catalog", "Заказы", "ЗаказыКопия");

    assertThat(content("Заказы").resolve("Forms/ФормаСписка.xml")).exists();
    assertThat(content("ЗаказыКопия").resolve("Ext/ManagerModule.bsl")).exists();
    assertThat(formUuid(content("ЗаказыКопия"))).isNotEqualTo(before);
    assertThat(formUuid(content("Заказы"))).isEqualTo(before);
  }

  @Test
  void модульКопииОстаётсяБайтВБайт() throws Exception {
    byte[] before = Files.readAllBytes(content("Заказы").resolve("Ext/ManagerModule.bsl"));

    CfMdObjectMutations.duplicate(configurationXml, objectXml, "Catalog", "Заказы", "ЗаказыКопия");

    assertThat(Files.readAllBytes(content("ЗаказыКопия").resolve("Ext/ManagerModule.bsl"))).isEqualTo(before);
  }

  private Path content(String objectName) {
    return cf.resolve("Catalogs").resolve(objectName);
  }

  private static String formUuid(Path contentDir) throws IOException {
    String xml = Files.readString(contentDir.resolve("Forms/ФормаСписка.xml"), StandardCharsets.UTF_8);
    Matcher uuid = FORM_UUID.matcher(xml);
    assertThat(uuid.find()).isTrue();
    return uuid.group(1);
  }

  private static List<String> generatedTypeNames(Path xmlFile) throws IOException {
    String xml = Files.readString(xmlFile, StandardCharsets.UTF_8);
    return GENERATED_TYPE_NAME.matcher(xml).results().map(match -> match.group(1)).toList();
  }

  private static void copyContent(Path source, Path target) throws IOException {
    if (Files.isDirectory(source)) {
      Files.createDirectories(target);
      try (Stream<Path> children = Files.list(source)) {
        for (Path child : children.toList()) {
          copyContent(child, target.resolve(child.getFileName().toString()));
        }
      }
      return;
    }
    Files.createDirectories(target.getParent());
    Files.copy(source, target);
  }
}
