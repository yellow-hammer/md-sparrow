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
package io.github.yellowhammer.designerxml.cli;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.cf.ChildChoiceProperties;
import io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Проверяет канал {@code apply-mutation}: кириллические значения приходят из UTF-8 JSON без искажения
 * (в отличие от {@code argv}, который на Windows зависит от кодовой страницы ОС).
 */
class ApplyMutationCmdTest {

  private static final String CYRILLIC_NAME = "КириллическийРеквизитИзJson";

  @Test
  void adoptedObjectReadsMainPropertiesAndResetsOnlyTheOverrideInBothFormats() throws Exception {
    for (boolean edt : new boolean[] {false, true}) {
      String name = "_ДемоРеализацияТоваров";
      String relative = "Documents/" + name + (edt ? "/" + name + ".mdo" : ".xml");
      Path fixture = Path.of(edt ? "fixtures/ssl31-edt/ssl31._ДемоРасширение/src"
        : "fixtures/ssl31/src/cfe/_ДемоРасширение").resolve(relative);
      Path file = Files.copy(fixture, Files.createTempDirectory("adopted-reset-").resolve(fixture.getFileName()));
      Path configuration = Path.of(edt ? "fixtures/ssl31-edt/ssl31/src/Configuration/Configuration.mdo"
        : "fixtures/ssl31/src/cf/Configuration.xml");
      var gson = new com.google.gson.Gson();
      var params = new com.google.gson.JsonObject();
      params.addProperty("op", "cf-md-object-set");
      params.addProperty("objectXml", file.toString());
      params.addProperty("schemaVersion", "V2_20");
      params.addProperty("payloadJson", gson.toJson(java.util.Map.of(
        "kind", "document", "internalName", name, "synonym", "Изменённый синоним", "comment", "Свой комментарий")));
      var cli = new CommandLine(new DesignerXmlCli());
      assertThat(cli.execute("apply-mutation", "--params", writeParams(gson.toJson(params)).toString())).isZero();

      params.addProperty("configurationXml", configuration.toString());
      params.addProperty("op", "cf-md-object-inheritance-get");
      var output = new ByteArrayOutputStream();
      PrintStream previous = System.out;
      try {
        System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
        assertThat(cli.execute("read-json", "--params", writeParams(gson.toJson(params)).toString())).isZero();
      } finally {
        System.setOut(previous);
      }
      var model = gson.fromJson(output.toString(StandardCharsets.UTF_8), com.google.gson.JsonObject.class);
      assertThat(model.getAsJsonObject("base").get("internalName").getAsString()).isEqualTo(name);
      assertThat(model.getAsJsonObject("base").get("synonym").getAsString()).isNotEqualTo("Изменённый синоним");
      String snapshot = model.getAsJsonObject("resettable").get("synonym").getAsString();

      params.addProperty("op", "cf-md-object-inheritance-reset");
      params.addProperty("payloadJson", gson.toJson(java.util.Map.of("synonym", snapshot)));
      assertThat(cli.execute("apply-mutation", "--params", writeParams(gson.toJson(params)).toString())).isZero();
      assertThat(Files.readString(file)).contains("Свой комментарий").doesNotContain("Изменённый синоним");
      assertThat(cli.execute("apply-mutation", "--params", writeParams(gson.toJson(params)).toString())).isNotZero();
    }
  }

  @Test
  void childChoiceReadAndWriteKeepBooleanAndLinkInBothFormats() throws Exception {
    for (boolean edt : new boolean[] {false, true}) {
      String name = "_ДемоНоменклатура";
      Path source = Path.of(edt ? "fixtures/ssl31-edt/ssl31/src/Catalogs/" + name + "/" + name + ".mdo"
        : "fixtures/ssl31/src/cf/Catalogs/" + name + ".xml");
      Path file = Files.copy(source, Files.createTempDirectory("child-choice-").resolve(source.getFileName()));
      var gson = new com.google.gson.Gson();
      var params = new com.google.gson.JsonObject();
      params.addProperty("op", "cf-md-child-choice-get");
      params.addProperty("objectXml", file.toString());
      params.addProperty("schemaVersion", "V2_20");
      params.addProperty("kind", "attributes");
      params.addProperty("name", "ВидНоменклатуры");
      var cli = new CommandLine(new DesignerXmlCli());
      var output = new ByteArrayOutputStream();
      PrintStream previous = System.out;
      try {
        System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
        assertThat(cli.execute("read-json", "--params", writeParams(gson.toJson(params)).toString())).isZero();
      } finally {
        System.setOut(previous);
      }
      var model = gson.fromJson(output.toString(StandardCharsets.UTF_8), com.google.gson.JsonObject.class);
      var parameters = model.getAsJsonArray("parameters");
      var parameter = parameters.get(0).getAsJsonObject();
      assertThat(parameter.get("name").getAsString()).isEqualTo("Отбор.Предопределенный");
      var value = parameter.getAsJsonObject("value");
      assertThat(value.get("kind").getAsString()).isEqualTo("boolean");
      assertThat(value.get("text").getAsString()).isEqualTo("false");
      String before = Files.readString(file);
      value.addProperty("text", "true");
      model.getAsJsonArray("links").get(0).getAsJsonObject().addProperty("name", "Отбор.Склад");
      params.addProperty("op", "cf-md-child-choice-set");
      params.addProperty("payloadJson", gson.toJson(model));
      assertThat(cli.execute("apply-mutation", "--params", writeParams(gson.toJson(params)).toString())).isZero();
      assertThat(Files.readString(file)).contains("Отбор.Склад", "Отбор.ПометкаУдаления");
      assertThat(Files.readString(file)).doesNotContain("Отбор.НаОсновномСкладе");
      assertThat(Files.readString(file)).isNotEqualTo(before);
      assertThat(cli.execute("apply-mutation", "--params", writeParams(gson.toJson(params)).toString())).isNotZero();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void multilineForSameNamedAttributeAndColumnIsIndependent(boolean edt, @TempDir Path temp) throws Exception {
    String name = "_ДемоЗаказПокупателя";
    Path source = Path.of(edt ? "fixtures/ssl31-edt/ssl31/src/Documents/" + name + "/" + name + ".mdo"
      : "fixtures/ssl31/src/cf/Documents/" + name + ".xml");
    Path file = Files.copy(source, temp.resolve(source.getFileName()));
    String section = "ПартнерыИКонтактныеЛица";
    var gson = new com.google.gson.Gson();
    var cli = new CommandLine(new DesignerXmlCli());
    Path params = temp.resolve("params.json");
    for (boolean flag : new boolean[] {true, false}) {
      var patch = Map.of("fields", Map.of(), "synonyms", List.of(), "children", List.of(
        Map.of("kind", "attributes", "name", "Комментарий", "fields", Map.of("multiLine", flag)),
        Map.of("kind", "attributes", "name", "Комментарий", "tabularSection", section,
          "fields", Map.of("multiLine", !flag))));
      Files.writeString(params, gson.toJson(Map.of("op", "cf-md-object-patch", "objectXml", file.toString(),
        "schemaVersion", "V2_20", "payloadJson", gson.toJson(patch))));
      assertThat(cli.execute("apply-mutation", "--params", params.toString())).isZero();
      var dto = edt ? EdtObjectProperties.readDto(file, EdtModel.bundled())
        : MdObjectPropertiesEdit.readDto(file, SchemaVersion.V2_20);
      assertThat(dto.attributes).filteredOn(item -> "Комментарий".equals(item.name))
        .extracting(item -> item.multiLine).containsExactly(flag);
      var table = dto.tabularSections.stream().filter(item -> section.equals(item.name)).findFirst().orElseThrow();
      assertThat(table.multiLine).isNull();
      assertThat(table.attributes).filteredOn(item -> "Комментарий".equals(item.name))
        .extracting(item -> item.multiLine).containsExactly(!flag);
    }
  }

  private static Path copyTypeLinkSource(boolean edt, Path temp) throws IOException {
    String name = "НаборыГруппДоступа";
    Path source = Path.of(edt ? "fixtures/ssl31-edt/ssl31/src/Catalogs/" + name + "/" + name + ".mdo"
      : "fixtures/ssl31/src/cf/Catalogs/" + name + ".xml");
    return Files.copy(source, temp.resolve(source.getFileName()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void invalidTypeLinkItemPreventsReadingAndWritingWithoutChangingTheFile(boolean edt, @TempDir Path temp) throws Exception {
    Path file = copyTypeLinkSource(edt, temp);
    String attribute = "Пользователь";
    var before = ChildChoiceProperties.read(file, "attributes", attribute, null);
    var link = new ChildChoiceProperties.TypeLink(before.typeLink().dataPath(), 1);
    var next = new ChildChoiceProperties.Data(before.generation(), before.parameters(), before.links(), false,
      before.fillValue(), before.fillFromData(), link, before.paths());
    ChildChoiceProperties.write(file, "attributes", attribute, null, next);
    String saved = Files.readString(file);
    String tag = edt ? "linkItem" : "xr:LinkItem";
    String marker = ">" + link.item() + "</" + tag + ">";
    assertThat(saved).containsOnlyOnce(marker);
    Files.writeString(file, saved.replace(marker, "> 1.0 </" + tag + ">"));
    assertThat(ChildChoiceProperties.read(file, "attributes", attribute, null).typeLink()).isEqualTo(link);
    for (String invalid : List.of("abc", "2147483648", "1.5", "-1")) {
      String damaged = saved.replace(marker, ">" + invalid + "</" + tag + ">");
      Files.writeString(file, damaged);
      assertThatThrownBy(() -> ChildChoiceProperties.read(file, "attributes", attribute, null))
        .isInstanceOf(IOException.class).hasMessageContaining("номер элемента связи по типу");
      assertThatThrownBy(() -> ChildChoiceProperties.write(file, "attributes", attribute, null, next))
        .isInstanceOf(IOException.class).hasMessageContaining("номер элемента связи по типу");
      assertThat(Files.readString(file)).isEqualTo(damaged);
    }
  }

  @Test
  void typeLinkCanBeClearedAndRestoredInBothFormats(@TempDir Path temp) throws Exception {
    for (boolean edt : new boolean[] {false, true}) {
      Path file = copyTypeLinkSource(edt, temp);
      var initial = ChildChoiceProperties.read(file, "attributes", "Пользователь", null);
      assertThat(initial.paths()).contains(initial.typeLink().dataPath());
      for (var link : List.of(new ChildChoiceProperties.TypeLink("", 0), initial.typeLink())) {
        var before = ChildChoiceProperties.read(file, "attributes", "Пользователь", null);
        var next = new ChildChoiceProperties.Data(before.generation(), before.parameters(), before.links(), false,
          before.fillValue(), before.fillFromData(), link, before.paths());
        ChildChoiceProperties.write(file, "attributes", "Пользователь", null, next);
        var after = ChildChoiceProperties.read(file, "attributes", "Пользователь", null);
        assertThat(after.typeLink()).isEqualTo(link);
        assertThat(after.links()).isEqualTo(initial.links());
        assertThatThrownBy(() -> ChildChoiceProperties.write(file, "attributes", "Пользователь", null, next))
          .isInstanceOf(IllegalArgumentException.class);
      }
    }
  }

  @Test
  void childChoiceAndFillingWriteInOneBatchWithOtherChildProperties() throws Exception {
    for (boolean edt : new boolean[] {false, true}) {
      String name = "Встреча";
      Path source = Path.of(edt ? "fixtures/ssl31-edt/ssl31/src/Documents/" + name + "/" + name + ".mdo"
        : "fixtures/ssl31/src/cf/Documents/" + name + ".xml");
      Path file = Files.copy(source, Files.createTempDirectory("child-filling-").resolve(source.getFileName()));
      var initial = ChildChoiceProperties.read(file, "attributes", "Автор", null);
      assertThat(initial.fillValue().kind()).isEqualTo("reference");
      assertThat(initial.fillFromData()).isFalse();
      var reference = new ChildChoiceProperties.Value("reference", "Catalog.Пользователи.EmptyRef", List.of());
      var flag = new ChildChoiceProperties.Value("boolean", "false", List.of());
      var array = new ChildChoiceProperties.Value("array", "", List.of(reference, flag));
      var parameters = new ArrayList<>(initial.parameters());
      parameters.add(new ChildChoiceProperties.Parameter(-1, "Отбор.Пользователи", array));
      var links = List.of(new ChildChoiceProperties.Link("Отбор.Автор", "Document.Встреча.Attribute.Автор", "DontChange"));
      var cleared = new ChildChoiceProperties.Value("undefined", "", List.of());
      var next = new ChildChoiceProperties.Data(initial.generation(), parameters, links, false, cleared, true, initial.typeLink(), initial.paths());
      String before = Files.readString(file);
      var scalar = Map.of("fields", Map.of(), "synonyms", List.of(), "children", List.of(
        Map.of("kind", "attributes", "name", "Автор", "fields", Map.of("comment", "Новый комментарий")),
        Map.of("kind", "attributes", "name", "Контакт", "tabularSection", "Участники",
          "fields", Map.of("comment", "Контакт участника"))));
      var gson = new com.google.gson.Gson();
      var batch = Map.of("op", "batch", "operations", List.of(
        Map.of("op", "cf-md-child-choice-set", "objectXml", file.toString(), "schemaVersion", "V2_20",
          "kind", "attributes", "name", "Автор", "payloadJson", gson.toJson(next)),
        Map.of("op", "cf-md-object-patch", "objectXml", file.toString(), "schemaVersion", "V2_20",
          "payloadJson", gson.toJson(scalar))));
      var cli = new CommandLine(new DesignerXmlCli());
      assertThat(cli.execute("apply-mutation", "--params", writeParams(gson.toJson(batch)).toString())).isZero();
      var written = ChildChoiceProperties.read(file, "attributes", "Автор", null);
      assertThat(written.parameters()).last().extracting(ChildChoiceProperties.Parameter::value).isEqualTo(array);
      assertThat(written.links()).isEqualTo(links);
      assertThat(written.fillValue()).isEqualTo(cleared);
      assertThat(written.fillFromData()).isTrue();
      assertThat(Files.readString(file)).contains("Новый комментарий", "Контакт участника", edt ? "    <name>Важность</name>"
        : "\t\t\t\t\t<Name>Важность</Name>");
      assertThat(Files.readString(file).lines().count() - before.lines().count()).isLessThan(40);
    }
  }

  @Test
  void addAttribute_viaParamsFile_keepsCyrillicName() throws Exception {
    Path objectXml = copyToTemp(sampleDocumentXml());
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-attribute-add\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"name\":" + json(CYRILLIC_NAME) + ","
        + "\"schemaVersion\":\"V2_20\""
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    assertThat(Files.readString(objectXml, StandardCharsets.UTF_8)).contains(CYRILLIC_NAME);
  }

  @Test
  void objectSet_viaParamsFile_updatesCatalogScalarsGranularly() throws Exception {
    // Паттерн панели свойств: прочитать полный DTO, изменить поля, записать целиком.
    Path objectXml = copyToTemp(sampleCatalogXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    String newSynonym = "Демо: Банковские счета (изменено)";
    dto.synonym = newSynonym;
    dto.catalog.choiceMode = "QUICK_CHOICE";
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains(newSynonym);
    assertThat(after).contains("<ChoiceMode>QuickChoice</ChoiceMode>");
    // Гранулярность: незатронутые узлы не переписаны, владельцы сохранены.
    assertThat(after).contains("Catalog._ДемоОрганизации");
    assertThat(countLines(after)).isEqualTo(countLines(before));
  }

  @Test
  void objectSet_ownerAndInputByStringLists_writeGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleCatalogXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    dto.catalog.owners = java.util.List.of("Catalog._ДемоОрганизации");
    dto.catalog.inputByString = java.util.List.of("Catalog._ДемоБанковскиеСчета.StandardAttribute.Code");
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).doesNotContain("Catalog._ДемоКонтрагенты</xr:Item>");
    assertThat(after).contains("<xr:Field>Catalog._ДемоБанковскиеСчета.StandardAttribute.Code</xr:Field>");
    // Гранулярность: из списков ушло по одной строке, остальной файл не переформатирован.
    assertThat(countLines(before) - countLines(after)).isEqualTo(2);
  }

  @Test
  void objectSet_scalarOnlyPayload_keepsAttributesAndOwners() throws Exception {
    // Частичный payload без списков: реквизиты и владельцы не должны потеряться.
    Path objectXml = copyToTemp(sampleCatalogXml());
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(
          "{"
            + "\"kind\":\"catalog\","
            + "\"internalName\":\"_ДемоБанковскиеСчета\","
            + "\"synonym\":\"Демо: Банковские счета (частично)\""
            + "}")
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("Демо: Банковские счета (частично)");
    assertThat(after).contains("БИКБанка");
    assertThat(after).contains("Catalog._ДемоОрганизации");
  }

  private static long countLines(String text) {
    return text.lines().count();
  }

  @Test
  void objectSet_blobPrefixesFromAnotherJvm_staysGranular() throws Exception {
    // JAXB между запусками JVM назначает ns-префиксы в блобах по-разному: это не изменение данных.
    Path objectXml = copyToTemp(sampleCatalogXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    dto.synonym = "Демо: Банковские счета (префиксы)";
    dto.catalog.standardAttributesXml = dto.catalog.standardAttributesXml
      .replace("ns9:", "nsTMP:").replace("xmlns:ns9=", "xmlns:nsTMP=");
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("Демо: Банковские счета (префиксы)");
    assertThat(countLines(after)).isEqualTo(countLines(before));
  }

  @Test
  void attributeReorder_swapsBlocksGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleCatalogXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-attribute-reorder\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json("[\"БИКБанка\",\"Валюта\"]")
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(countLines(after)).isEqualTo(countLines(before));
    assertThat(after.indexOf("<Name>БИКБанка</Name>")).isLessThan(after.indexOf("<Name>Валюта</Name>"));
  }

  @Test
  void objectSet_clearDefaultForm_writesEmptyElement() throws Exception {
    Path objectXml = copyToTemp(sampleCatalogXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    dto.catalog.defaultObjectForm = "";
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("<DefaultObjectForm/>");
    assertThat(after).doesNotContain("<DefaultObjectForm>Catalog.");
    assertThat(countLines(after)).isEqualTo(countLines(before));
  }

  @Test
  void tabularSectionAdd_writesInternalInfoAndRenameUpdatesIt() throws Exception {
    Path objectXml = copyToTemp(sampleCatalogXml());
    Path addParams = writeParams(
      "{"
        + "\"op\":\"cf-md-tabular-section-add\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"name\":\"НоваяТЧ\","
        + "\"schemaVersion\":\"V2_20\""
        + "}");
    assertThat(new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", addParams.toString())).isZero();
    String afterAdd = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(afterAdd).contains("name=\"CatalogTabularSection._ДемоБанковскиеСчета.НоваяТЧ\" category=\"TabularSection\"");
    assertThat(afterAdd).contains("name=\"CatalogTabularSectionRow._ДемоБанковскиеСчета.НоваяТЧ\" category=\"TabularSectionRow\"");

    Path renameParams = writeParams(
      "{"
        + "\"op\":\"cf-md-tabular-section-rename\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"oldName\":\"НоваяТЧ\","
        + "\"newName\":\"Переименованная\","
        + "\"schemaVersion\":\"V2_20\""
        + "}");
    assertThat(new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", renameParams.toString())).isZero();
    String afterRename = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(afterRename).contains("name=\"CatalogTabularSection._ДемоБанковскиеСчета.Переименованная\"");
    assertThat(afterRename).doesNotContain(".НоваяТЧ\"");
    assertThat(afterRename).doesNotContain("<Name>НоваяТЧ</Name>");
  }

  @Test
  void objectSet_documentScalarsAndRegisterRecords_writeGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleDocumentXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(dto.document).as("документ должен читаться гранулярно").isNotNull();
    dto.synonym = "Демо: Заказ покупателя 222";
    dto.document.numberLength = "15";
    dto.document.posting = "DENY";
    dto.document.registerRecords = new java.util.ArrayList<>(dto.document.registerRecords);
    if (!dto.document.registerRecords.isEmpty()) {
      dto.document.registerRecords.remove(dto.document.registerRecords.size() - 1);
    }
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("Демо: Заказ покупателя 222");
    assertThat(after).contains("<NumberLength>15</NumberLength>");
    assertThat(after).contains("<Posting>Deny</Posting>");
    // Гранулярность: файл не переформатирован (могла уйти строка из RegisterRecords).
    assertThat(countLines(before) - countLines(after)).isBetween(0L, 1L);
  }

  @Test
  void objectSet_enumScalars_writeGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleEnumXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(dto.enumeration).as("перечисление должно читаться гранулярно").isNotNull();
    dto.synonym = "Демо: Статусы заказов 222";
    dto.enumeration.quickChoice = !dto.enumeration.quickChoice;
    dto.enumeration.choiceMode = "QUICK_CHOICE";
    dto.enumeration.explanation = "Пояснение из теста";
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("Демо: Статусы заказов 222");
    assertThat(after).contains("<ChoiceMode>QuickChoice</ChoiceMode>");
    assertThat(after).contains("Пояснение из теста");
    // Гранулярность: пустое пояснение раскрылось в локализованную строку, остальное не переформатировано.
    assertThat(countLines(after) - countLines(before)).isBetween(0L, 6L);
  }

  @Test
  void objectSet_constantScalars_writeGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleConstantXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(dto.constant).as("константа должна читаться гранулярно").isNotNull();
    dto.constant.passwordMode = !dto.constant.passwordMode;
    dto.constant.fillChecking = "SHOW_ERROR";
    dto.constant.toolTip = "Подсказка из теста";
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("<FillChecking>ShowError</FillChecking>");
    assertThat(after).contains("Подсказка из теста");
    // Тип значения не трогали — остаётся как был.
    assertThat(after).contains("<Type>");
    // Гранулярность: пустая подсказка раскрылась в локализованную строку, остальное не переформатировано.
    assertThat(countLines(after) - countLines(before)).isBetween(0L, 6L);
  }

  @Test
  void objectSet_constantType_writesTypeWithQualifiersGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleConstantXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(dto.constant.type).as("тип значения должен читаться").isNotNull();
    assertThat(dto.constant.type.types).containsExactly("xs:boolean");

    // Булево -> строка длиной 25, как это делает конфигуратор.
    dto.constant.type.types = new java.util.ArrayList<>(java.util.List.of("xs:string"));
    io.github.yellowhammer.designerxml.cf.MdTypeDescriptionDto.MdStringQualifiersDto q =
      new io.github.yellowhammer.designerxml.cf.MdTypeDescriptionDto.MdStringQualifiersDto();
    q.length = "25";
    q.allowedLength = "VARIABLE";
    dto.constant.type.stringQualifiers = q;
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    // Префикс объявлен в корне файла, на элементе его быть не должно: конфигуратор пишет так же
    assertThat(after).contains("<v8:Type>xs:string</v8:Type>");
    assertThat(after).doesNotContain("<v8:Type xmlns:xs=");
    assertThat(after).contains("<v8:Length>25</v8:Length>");
    assertThat(after).contains("<v8:AllowedLength>Variable</v8:AllowedLength>");
    assertThat(after).doesNotContain("xs:boolean");
    // Гранулярность: тип раскрылся в квалификаторы, остальное не переформатировано.
    assertThat(countLines(after) - countLines(before)).isBetween(0L, 5L);
    // Тип читается обратно.
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto reread =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(reread.constant.type.types).containsExactly("xs:string");
    assertThat(reread.constant.type.stringQualifiers.length).isEqualTo("25");
    assertThat(reread.constant.type.stringQualifiers.allowedLength).isEqualTo("VARIABLE");
  }

  @Test
  void objectSet_commonModuleFlags_writeGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleCommonModuleXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(dto.commonModule).as("общий модуль должен читаться гранулярно").isNotNull();
    dto.commonModule.serverCall = !dto.commonModule.serverCall;
    dto.commonModule.privileged = !dto.commonModule.privileged;
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("<Privileged>" + dto.commonModule.privileged + "</Privileged>");
    assertThat(after).contains("<ServerCall>" + dto.commonModule.serverCall + "</ServerCall>");
    assertThat(countLines(after)).isEqualTo(countLines(before));
  }

  @Test
  void objectSet_informationRegisterScalars_writeGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleInformationRegisterXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(dto.kind).isEqualTo("informationRegister");
    assertThat(dto.register).as("регистр сведений должен читаться гранулярно").isNotNull();
    assertThat(dto.register.writeMode).isEqualTo("INDEPENDENT");
    dto.synonym = "Демо: Графики работы 222";
    dto.register.informationRegisterPeriodicity = "DAY";
    dto.register.editType = "BOTH_WAYS";
    dto.register.enableTotalsSliceLast = !dto.register.enableTotalsSliceLast;
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("Демо: Графики работы 222");
    assertThat(after).contains("<InformationRegisterPeriodicity>Day</InformationRegisterPeriodicity>");
    assertThat(after).contains("<EditType>BothWays</EditType>");
    assertThat(countLines(after)).isEqualTo(countLines(before));
  }

  @Test
  void objectSet_accumulationRegisterScalars_writeGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleAccumulationRegisterXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(dto.kind).isEqualTo("accumulationRegister");
    assertThat(dto.register).as("регистр накопления должен читаться гранулярно").isNotNull();
    assertThat(dto.register.registerType).isIn("BALANCE", "TURNOVERS");
    // Поля регистра сведений у регистра накопления пусты: у вида объекта их просто нет.
    assertThat(dto.register.informationRegisterPeriodicity).isNull();
    dto.register.enableTotalsSplitting = !dto.register.enableTotalsSplitting;
    dto.register.explanation = "Пояснение из теста";
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("<EnableTotalsSplitting>" + dto.register.enableTotalsSplitting
      + "</EnableTotalsSplitting>");
    assertThat(after).contains("Пояснение из теста");
    // Гранулярность: пустое пояснение раскрылось в локализованную строку.
    assertThat(countLines(after) - countLines(before)).isBetween(0L, 6L);
  }

  @Test
  void commonAttributeUsesChoiceEditorWithGeneration() throws Exception {
    String name = "КомментарийЯзык1";
    for (Path source : List.of(Path.of("fixtures/ssl31/src/cf/CommonAttributes/КомментарийЯзык1.xml"),
        Path.of("fixtures/ssl31-edt/ssl31/src/CommonAttributes/КомментарийЯзык1/КомментарийЯзык1.mdo"))) {
      Path copy = copyToTemp(source);
      var before = ChildChoiceProperties.read(copy, "commonAttribute", name, null);
      assertThat(before.fillValue().kind()).isEqualTo("string");
      assertThat(before.fillValue().text()).isEmpty();
      var value = new ChildChoiceProperties.Value("string", "Значение & проверка", List.of());
      var next = new ChildChoiceProperties.Data(before.generation(), before.parameters(), before.links(), false, value, true, before.typeLink(), before.paths());
      ChildChoiceProperties.write(copy, "commonAttribute", name, null, next);
      var after = ChildChoiceProperties.read(copy, "commonAttribute", name, null);
      assertThat(after.fillFromData()).isTrue();
      assertThat(after.fillValue()).isEqualTo(value);
      assertThatThrownBy(() ->
        ChildChoiceProperties.write(copy, "commonAttribute", name, null, next)).isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  void reorderAccountingFlagsPreservesBothGroups() throws Exception {
    for (Path source : java.util.List.of(
        Path.of("fixtures/ssl31/src/cf/ChartsOfAccounts/_ДемоОсновной.xml"),
        Path.of("fixtures/ssl31-edt/ssl31/src/ChartsOfAccounts/_ДемоОсновной/_ДемоОсновной.mdo"))) {
      Path copy = copyToTemp(source);
      String before = Files.readString(copy);
      for (String op : java.util.List.of("cf-md-accounting-flag-reorder", "cf-md-ext-dimension-accounting-flag-reorder")) {
        String tail = op.contains("ext-dimension") ? ",\"Суммовой\"" : "";
        String reverse = "\"payloadJson\":" + json("[\"Количественный\",\"Валютный\"" + tail + "]");
        String restore = "\"payloadJson\":" + json("[\"Валютный\",\"Количественный\"" + tail + "]");
        run(op, copy, reverse);
        assertThat(Files.readString(copy)).isNotEqualTo(before);
        run(op, copy, restore);
        assertThat(Files.readString(copy)).isEqualTo(before);
      }
    }
  }

  @Test
  void registerChildren_addRenameAndReorderDimensions() throws Exception {
    Path objectXml = copyToTemp(sampleInformationRegisterXml());
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto before =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(before.dimensions).as("измерения должны читаться").isNotEmpty();
    assertThat(before.resources).as("ресурсы должны читаться").isNotEmpty();
    String firstDimension = before.dimensions.get(0).name;

    run("cf-md-dimension-add", objectXml, "\"name\":\"НовоеИзмерение\"");
    run("cf-md-resource-add", objectXml, "\"name\":\"НовыйРесурс\"");
    run("cf-md-dimension-rename", objectXml, "\"oldName\":\"НовоеИзмерение\",\"newName\":\"Склад\"");
    run("cf-md-dimension-reorder", objectXml,
      "\"payloadJson\":" + json("[\"Склад\",\"" + firstDimension + "\"]"));

    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto after =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(after.dimensions.stream().map(d -> d.name))
      .as("порядок измерений задан списком")
      .startsWith("Склад", firstDimension);
    assertThat(after.resources.stream().map(r -> r.name)).contains("НовыйРесурс");

    run("cf-md-dimension-delete", objectXml, "\"name\":\"Склад\"");
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto afterDelete =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    assertThat(afterDelete.dimensions.stream().map(d -> d.name)).doesNotContain("Склад");
  }

  @Test
  void objectSet_registerDimensionSynonym_writesGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleInformationRegisterXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    dto.dimensions.get(0).synonym = "Дата графика";
    dto.resources.get(0).synonym = "Значение графика";
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("Дата графика").contains("Значение графика");
    assertThat(countLines(after)).isEqualTo(countLines(before));
  }

  /** Запускает apply-mutation с полями операции; objectXml и schemaVersion добавляются сами. */
  private static void run(String op, Path objectXml, String fieldsJson) throws Exception {
    Path params = writeParams(
      "{"
        + "\"op\":" + json(op) + ","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + fieldsJson
        + "}");
    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());
    assertThat(exit).as("операция %s", op).isZero();
  }

  /**
   * Новый реквизит, измерение и ресурс получают тот же тип, что подставляет платформа, когда в XML
   * {@code Type} нет: строка длины 10 с переменной длиной ({@code ibcmd config import} такой объект
   * принимает, а выгружает уже с {@code String(10, Variable)}). Схема здесь ничего не требует —
   * {@code Type} у этих свойств в XSD необязателен, как и у платформы.
   */
  @Test
  void addedChildren_haveDefaultType() throws Exception {
    Path register = copyToTemp(sampleInformationRegisterXml());
    run("cf-md-dimension-add", register, "\"name\":\"Склад\"");
    run("cf-md-resource-add", register, "\"name\":\"Количество\"");
    run("cf-md-attribute-add", register, "\"name\":\"Примечание\"");
    String registerXml = Files.readString(register, StandardCharsets.UTF_8);
    for (String childName : java.util.List.of("Склад", "Количество", "Примечание")) {
      assertThat(typeBlockAfterName(registerXml, childName))
        .as("тип у %s", childName)
        .contains("xs:string")
        .contains("<v8:Length>10</v8:Length>")
        .contains("<v8:AllowedLength>Variable</v8:AllowedLength>");
    }

    Path catalog = copyToTemp(sampleCatalogXml());
    run("cf-md-attribute-add", catalog, "\"name\":\"НовыйРеквизит\"");
    assertThat(typeBlockAfterName(Files.readString(catalog, StandardCharsets.UTF_8), "НовыйРеквизит"))
      .contains("xs:string");

    Path enumXml = copyToTemp(sampleEnumXml());
    run("cf-md-enum-value-add", enumXml, "\"name\":\"НовоеЗначение\"");
    assertThat(typeBlockAfterName(Files.readString(enumXml, StandardCharsets.UTF_8), "НовоеЗначение"))
      .as("у значения перечисления типа нет")
      .doesNotContain("<Type>");
  }

  /** Кусок XML после элемента Name с заданным значением: там платформа и держит тип. */
  private static String typeBlockAfterName(String xml, String name) {
    int at = xml.indexOf("<Name>" + name + "</Name>");
    assertThat(at).as("объект %s должен быть в XML", name).isGreaterThan(0);
    return xml.substring(at, Math.min(xml.length(), at + 400));
  }

  @Test
  void objectSet_attributeType_writesGranularly() throws Exception {
    Path objectXml = copyToTemp(sampleCatalogXml());
    String before = Files.readString(objectXml, StandardCharsets.UTF_8);
    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto dto =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    io.github.yellowhammer.designerxml.cf.MdNamedPropertyDto attribute = dto.attributes.stream()
      .filter(a -> a.type != null && a.type.types.contains("xs:string"))
      .findFirst()
      .orElseThrow(() -> new AssertionError("нужен строковый реквизит"));
    assertThat(attribute.type.stringQualifiers).as("квалификаторы строки читаются").isNotNull();

    attribute.type.stringQualifiers.length = "77";
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-set\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\","
        + "\"payloadJson\":" + json(new com.google.gson.Gson().toJson(dto))
        + "}");

    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());

    assertThat(exit).isZero();
    String after = Files.readString(objectXml, StandardCharsets.UTF_8);
    assertThat(after).contains("<v8:Length>77</v8:Length>");
    assertThat(countLines(after)).isEqualTo(countLines(before));

    io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto reread =
      io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit.readDto(
        objectXml, io.github.yellowhammer.designerxml.SchemaVersion.V2_20);
    io.github.yellowhammer.designerxml.cf.MdNamedPropertyDto rereadAttribute = reread.attributes.stream()
      .filter(a -> a.name.equals(attribute.name))
      .findFirst()
      .orElseThrow();
    assertThat(rereadAttribute.type.stringQualifiers.length).isEqualTo("77");
  }

  @Test
  void unknownOp_returnsError() throws Exception {
    Path params = writeParams("{\"op\":\"no-such-op\"}");
    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());
    assertThat(exit).isEqualTo(2);
  }

  @Test
  void missingRequiredField_returnsError() throws Exception {
    Path params = writeParams("{\"op\":\"cf-md-attribute-add\",\"schemaVersion\":\"V2_20\"}");
    int exit = new CommandLine(new DesignerXmlCli()).execute("apply-mutation", "--params", params.toString());
    assertThat(exit).isEqualTo(2);
  }

  @Test
  void readStructure_viaParamsFile_keepsCyrillicPathAndName() throws Exception {
    // Путь к объекту содержит кириллицу (имя файла) — проверяем чтение через UTF-8 JSON, не argv.
    Path objectXml = sampleDocumentXml();
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-structure-get\","
        + "\"objectXml\":" + json(objectXml.toString()) + ","
        + "\"schemaVersion\":\"V2_20\""
        + "}");

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    PrintStream prev = System.out;
    int exit;
    try {
      System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
      exit = new CommandLine(new DesignerXmlCli()).execute("read-json", "--params", params.toString());
    } finally {
      System.setOut(prev);
    }

    assertThat(exit).isZero();
    assertThat(out.toString(StandardCharsets.UTF_8)).contains("\"document\"");
  }

  @Test
  void unsupportedFormatVersion_reportsSupportedRange() throws Exception {
    // Старые выгрузки (2.4 и подобные) читать нечем: пользователю нужен внятный ответ, а не имя константы.
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-get\","
        + "\"objectXml\":" + json(sampleCatalogXml().toString()) + ","
        + "\"schemaVersion\":\"V2_4\""
        + "}");

    ByteArrayOutputStream err = new ByteArrayOutputStream();
    PrintStream prev = System.err;
    int exit;
    try {
      System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
      exit = new CommandLine(new DesignerXmlCli()).execute("read-json", "--params", params.toString());
    } finally {
      System.setErr(prev);
    }

    assertThat(exit).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("формат выгрузки 2.4 не поддержан", "2.10-2.22");
  }

  @Test
  void formatNumberInsteadOfName_namesExpectedForm() throws Exception {
    // Формат 2.20 поддержан: отказ должен назвать нужную форму, а не «не поддержан»
    Path params = writeParams(
      "{"
        + "\"op\":\"cf-md-object-get\","
        + "\"objectXml\":" + json(sampleCatalogXml().toString()) + ","
        + "\"schemaVersion\":\"2.20\""
        + "}");

    ByteArrayOutputStream err = new ByteArrayOutputStream();
    PrintStream prev = System.err;
    int exit;
    try {
      System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
      exit = new CommandLine(new DesignerXmlCli()).execute("read-json", "--params", params.toString());
    } finally {
      System.setErr(prev);
    }

    assertThat(exit).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8))
      .contains("schemaVersion задаётся именем формата V2_20, а не номером «2.20»")
      .doesNotContain("не поддержан");
  }

  @Test
  void readFormatVersions_listsEveryFormatWithItsPlatform() throws Exception {
    Path params = writeParams("{\"op\":\"cf-format-versions\"}");

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    PrintStream prev = System.out;
    int exit;
    try {
      System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
      exit = new CommandLine(new DesignerXmlCli()).execute("read-json", "--params", params.toString());
    } finally {
      System.setOut(prev);
    }

    assertThat(exit).isZero();
    StringBuilder expected = new StringBuilder("[");
    for (SchemaVersion version : SchemaVersion.values()) {
      if (expected.length() > 1) {
        expected.append(',');
      }
      expected.append("{\"version\":\"").append(version.metadataObjectVersionAttribute())
        .append("\",\"platform\":\"").append(version.platformLine()).append("\"}");
    }
    assertThat(out.toString(StandardCharsets.UTF_8).trim()).isEqualTo(expected.append(']').toString());
  }

  @Test
  void readTree_missingSources_reportsShortTextWithoutPaths() throws Exception {
    Path project = Files.createTempDirectory("read-tree-");
    Path params = writeParams(
      "{\"op\":\"project-metadata-tree\",\"projectRoot\":" + json(project.toString()) + "}");

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    PrintStream prev = System.out;
    int exit;
    try {
      System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
      exit = new CommandLine(new DesignerXmlCli()).execute("read-json", "--params", params.toString());
    } finally {
      System.setOut(prev);
    }

    assertThat(exit).isZero();
    assertThat(out.toString(StandardCharsets.UTF_8)).contains("\"sources\":[]");
  }

  private static String json(String raw) {
    return "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  private static Path writeParams(String content) throws IOException {
    Path dir = Files.createTempDirectory("apply-mutation-");
    Path file = dir.resolve("params.json");
    Files.writeString(file, content, StandardCharsets.UTF_8);
    return file;
  }

  private static Path copyToTemp(Path source) throws IOException {
    Path dir = Files.createTempDirectory("apply-mutation-obj-");
    Path target = dir.resolve(source.getFileName().toString());
    Files.copy(source, target);
    return target;
  }

  private static Path sampleDocumentXml() {
    String fixturesRoot = System.getProperty("fixtures.ssl31.root");
    return Path.of(fixturesRoot)
      .resolve("src")
      .resolve("cf")
      .resolve("Documents")
      .resolve("_ДемоЗаказПокупателя.xml");
  }

  private static Path sampleEnumXml() {
    return cfDir().resolve("Enums").resolve("_ДемоСтатусыЗаказовПокупателей.xml");
  }

  private static Path sampleConstantXml() {
    return cfDir().resolve("Constants").resolve("_ДемоИспользоватьНесколькоОрганизаций.xml");
  }

  private static Path sampleCommonModuleXml() {
    return cfDir().resolve("CommonModules").resolve("_ДемоЗаметки.xml");
  }

  private static Path sampleInformationRegisterXml() {
    return cfDir().resolve("InformationRegisters").resolve("_ДемоГрафикиРаботы.xml");
  }

  private static Path sampleAccumulationRegisterXml() {
    return cfDir().resolve("AccumulationRegisters").resolve("_ДемоОборотыПоСчетамНаОплату.xml");
  }

  private static Path cfDir() {
    return Path.of(System.getProperty("fixtures.ssl31.root")).resolve("src").resolve("cf");
  }

  private static Path sampleCatalogXml() {
    String fixturesRoot = System.getProperty("fixtures.ssl31.root");
    return Path.of(fixturesRoot)
      .resolve("src")
      .resolve("cf")
      .resolve("Catalogs")
      .resolve("_ДемоБанковскиеСчета.xml");
  }
}
