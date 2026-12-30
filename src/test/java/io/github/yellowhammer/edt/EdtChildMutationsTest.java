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
package io.github.yellowhammer.edt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.cf.GoldenScaffold;
import io.github.yellowhammer.designerxml.cf.MdNamedPropertyDto;
import io.github.yellowhammer.designerxml.cf.MdObjectAddType;
import io.github.yellowhammer.designerxml.cf.MdObjectChildMutations;
import io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto;

/** Правка состава объекта 1С:EDT. */
class EdtChildMutationsTest {

  private static EdtModel model;
  private static Path source;

  @TempDir
  Path workDir;

  @BeforeAll
  static void locate() throws Exception {
    model = EdtModel.bundled();
    source = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src");
    assertThat(source).exists();
  }

  private Path copyOf(String objectPath) throws IOException {
    Path original = source.resolve(objectPath);
    Path copy = workDir.resolve(original.getFileName());
    Files.copy(original, copy);
    return copy;
  }

  private static List<String> names(List<MdNamedPropertyDto> nodes) {
    return nodes.stream().map(node -> node.name).toList();
  }

  private List<String> attributesOf(Path file) throws IOException {
    return names(EdtObjectProperties.readDto(file, model).attributes);
  }

  @Test
  void добавляетРеквизит() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");

    EdtChildMutations.add(file, model, "attributes", "НовыйРеквизит");

    MdObjectPropertiesDto dto = EdtObjectProperties.readDto(file, model);
    assertThat(names(dto.attributes)).endsWith("НовыйРеквизит");
    MdNamedPropertyDto added = dto.attributes.get(dto.attributes.size() - 1);
    assertThat(added.synonym).isEqualTo("НовыйРеквизит");
    assertThat(added.type.types).containsExactly("xs:string");
    assertThat(added.type.stringQualifiers.length).isEqualTo("10");
    // Идентификатор узла платформа требует у каждого
    assertThat(Files.readString(file, StandardCharsets.UTF_8))
        .containsPattern("<attributes uuid=\"[0-9a-f-]{36}\">\\s+<name>НовыйРеквизит</name>");
  }

  @Test
  void добавленныйРеквизитВстаётПослеПрежних() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");
    String before = Files.readString(file, StandardCharsets.UTF_8);

    EdtChildMutations.add(file, model, "attributes", "НовыйРеквизит");

    String after = Files.readString(file, StandardCharsets.UTF_8);
    // Реквизиты идут до табличных частей, как и в схеме
    assertThat(after.indexOf("НовыйРеквизит")).isLessThan(after.indexOf("<tabularSections"));
    assertThat(after.indexOf("НовыйРеквизит")).isGreaterThan(after.lastIndexOf("<attributes uuid",
        after.indexOf("<tabularSections")) - 1);
    assertThat(before.lines().count()).isLessThan(after.lines().count());
  }

  @Test
  void переименовываетРеквизит() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");

    EdtChildMutations.rename(file, null, null, "attributes", "Наценка", "НаценкаПоУмолчанию");

    assertThat(attributesOf(file)).contains("НаценкаПоУмолчанию").doesNotContain("Наценка");
  }

  @Test
  void удаляетРеквизитЦеликом() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");
    String before = Files.readString(file, StandardCharsets.UTF_8);

    EdtChildMutations.delete(file, null, null, "attributes", "Наценка");

    String after = Files.readString(file, StandardCharsets.UTF_8);
    assertThat(attributesOf(file)).doesNotContain("Наценка");
    assertThat(after).doesNotContain("Наценка");
    assertThat(after.lines().count()).isLessThan(before.lines().count());
    // Соседние узлы на месте
    assertThat(attributesOf(file)).contains("ЗагружаетсяИзИнтернета", "НаименованиеПолное");
  }

  @Test
  void копируетРеквизитСоСвоимИдентификатором() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");

    EdtChildMutations.duplicate(file, null, null, "attributes", "Наценка", "НаценкаКопия");

    MdObjectPropertiesDto dto = EdtObjectProperties.readDto(file, model);
    assertThat(names(dto.attributes)).contains("Наценка", "НаценкаКопия");

    EdtObjectReader.EdtNode node = EdtObjectReader.read(file);
    List<String> uuids = node.list("attributes").stream().map(EdtObjectReader.EdtNode::uuid).toList();
    assertThat(uuids).doesNotHaveDuplicates();

    MdNamedPropertyDto copy = dto.attributes.stream()
        .filter(attribute -> attribute.name.equals("НаценкаКопия"))
        .findFirst()
        .orElseThrow();
    MdNamedPropertyDto origin = dto.attributes.stream()
        .filter(attribute -> attribute.name.equals("Наценка"))
        .findFirst()
        .orElseThrow();
    assertThat(copy.type.types).isEqualTo(origin.type.types);
  }

  @Test
  void копияТабличнойЧастиНеПовторяетИдентификаторовИсточника() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");
    String section = EdtObjectProperties.readDto(file, model).tabularSections.get(0).name;

    EdtChildMutations.duplicate(file, null, null, "tabularSections", section, section + "Копия");

    // Порождаемые типы и вложенные реквизиты копии тоже свои: одинаковый TypeId у двух
    // табличных частей платформа считает одним типом
    List<String> identifiers = new java.util.ArrayList<>();
    java.util.regex.Matcher matcher = java.util.regex.Pattern
        .compile("\\b(?:uuid|typeId|valueTypeId)=\"([0-9a-f-]{36})\"")
        .matcher(Files.readString(file, StandardCharsets.UTF_8));
    while (matcher.find()) {
      identifiers.add(matcher.group(1));
    }
    assertThat(identifiers).doesNotHaveDuplicates();
    MdNamedPropertyDto copy = EdtObjectProperties.readDto(file, model).tabularSections.stream()
        .filter(node -> node.name.equals(section + "Копия")).findFirst().orElseThrow();
    assertThat(names(copy.attributes))
        .isEqualTo(names(EdtObjectProperties.readDto(file, model).tabularSections.get(0).attributes))
        .isNotEmpty();
  }

  @Test
  void переставляетРеквизиты() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");
    List<String> before = attributesOf(file);
    List<String> order = new java.util.ArrayList<>(before);
    java.util.Collections.reverse(order);

    EdtChildMutations.reorder(file, null, null, "attributes", order);

    assertThat(attributesOf(file)).isEqualTo(order);
    assertThat(Files.readString(file, StandardCharsets.UTF_8).lines().count())
        .isEqualTo(source.resolve("Catalogs/Валюты/Валюты.mdo").toFile().length() > 0
            ? Files.readString(source.resolve("Catalogs/Валюты/Валюты.mdo"), StandardCharsets.UTF_8).lines().count()
            : 0);
  }

  @Test
  void правитРеквизитыТабличнойЧасти() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");

    EdtChildMutations.addNested(file, model, "tabularSections", "Представления", "attributes", "Примечание");

    MdObjectPropertiesDto dto = EdtObjectProperties.readDto(file, model);
    MdNamedPropertyDto section = dto.tabularSections.get(0);
    assertThat(names(section.attributes)).endsWith("Примечание");
    // Реквизит объекта от реквизита табличной части не пострадал
    assertThat(names(dto.attributes)).doesNotContain("Примечание");

    EdtChildMutations.rename(file, "tabularSections", "Представления", "attributes", "Примечание", "Пояснение");
    assertThat(names(EdtObjectProperties.readDto(file, model).tabularSections.get(0).attributes))
        .contains("Пояснение").doesNotContain("Примечание");

    EdtChildMutations.delete(file, "tabularSections", "Представления", "attributes", "Пояснение");
    assertThat(names(EdtObjectProperties.readDto(file, model).tabularSections.get(0).attributes))
        .doesNotContain("Пояснение");
  }

  @Test
  void добавляетТабличнуюЧасть() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");

    EdtChildMutations.add(file, model, "tabularSections", "Курсы");

    MdObjectPropertiesDto dto = EdtObjectProperties.readDto(file, model);
    assertThat(names(dto.tabularSections)).containsExactly("Представления", "Курсы");
  }

  @Test
  void уНовойТабличнойЧастиЕстьСвоиТипы() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");

    EdtChildMutations.add(file, model, "tabularSections", "Курсы");

    // Без своих типов 1С:EDT выдаёт им новые идентификаторы при каждой выгрузке
    String after = Files.readString(file, StandardCharsets.UTF_8);
    int section = after.lastIndexOf("<tabularSections uuid");
    String node = after.substring(section);
    assertThat(node).contains("<producedTypes>", "<objectType typeId=", "<rowType typeId=");
    assertThat(node.split("valueTypeId=", -1)).hasSize(3);

    // У реквизита своих типов не бывает, и схема об этом знает
    EdtChildMutations.add(file, model, "attributes", "НовыйРеквизит");
    String withAttribute = Files.readString(file, StandardCharsets.UTF_8);
    int attribute = withAttribute.lastIndexOf("<attributes uuid");
    assertThat(withAttribute.substring(attribute, withAttribute.indexOf("</attributes>", attribute)))
        .doesNotContain("producedTypes");
  }

  @Test
  void добавляетЗначениеПеречисления() throws Exception {
    Path file = copyOf("Enums/_ДемоПолФизическогоЛица/_ДемоПолФизическогоЛица.mdo");

    EdtChildMutations.add(file, model, "enumValues", "НеУказан");

    assertThat(names(EdtObjectProperties.readDto(file, model).enumValues))
        .containsExactly("Мужской", "Женский", "НеУказан");
  }

  @Test
  void добавляетИзмерениеРегистра() throws Exception {
    Path file = copyOf("InformationRegisters/_ДемоГрафикиРаботы/_ДемоГрафикиРаботы.mdo");

    EdtChildMutations.add(file, model, "dimensions", "Организация");

    assertThat(names(EdtObjectProperties.readDto(file, model).dimensions))
        .containsExactly("Дата", "Организация");
  }

  private Path newCatalog() throws Exception {
    var kind = MdObjectAddType.CATALOG;
    Path configuration = EdtConfigurationScaffold.create(workDir.resolve("edt"), null,
        kind.namePrefix(), null, null, null, SchemaVersion.V2_20, model);
    String name = EdtObjectScaffold.addWithNextAvailableName(configuration, model, kind);
    return EdtLayout.objectMdo(configuration.getParent().getParent(), kind.configurationXmlTag(), name).orElseThrow();
  }

  @Test
  void добавлениеИУдалениеРеквизитаНеОставляютОбъявленийИПустыхСвойств() throws Exception {
    Path file = newCatalog();
    String name = EdtObjectReader.read(file).name();
    byte[] before = Files.readAllBytes(file);
    EdtChildMutations.add(file, model, "attributes", name);
    byte[] one = Files.readAllBytes(file);
    EdtChildMutations.add(file, model, "attributes", name + "2");
    EdtChildMutations.delete(file, null, null, "attributes", name + "2");
    assertThat(Files.readAllBytes(file)).isEqualTo(one);
    EdtChildMutations.delete(file, null, null, "attributes", name);
    assertThat(Files.readAllBytes(file)).isEqualTo(before);

    var dto = EdtObjectProperties.readDto(file, model);
    dto.comment = name;
    EdtObjectWriter.writeDto(file, dto, model);
    dto = EdtObjectProperties.readDto(file, model);
    assertThat(dto.comment).isEqualTo(name);
    dto.comment = "";
    EdtObjectWriter.writeDto(file, dto, model);
    assertThat(Files.readAllBytes(file)).isEqualTo(before);
  }

  @Test
  void конфликтИмениИПовторВПорядкеНеМеняютФайл() throws Exception {
    Path file = newCatalog();
    String name = EdtObjectReader.read(file).name();
    EdtChildMutations.add(file, model, "attributes", name);
    EdtChildMutations.add(file, model, "attributes", name + "2");
    byte[] before = Files.readAllBytes(file);
    String upper = name.toUpperCase(java.util.Locale.ROOT);
    assertThatThrownBy(() -> EdtChildMutations.add(file, model, "tabularSections", upper))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> EdtChildMutations.duplicate(file, null, null, "attributes", name, upper))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> EdtChildMutations.rename(file, null, null, "attributes", name + "2", upper))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> EdtChildMutations.reorder(file, null, null, "attributes", List.of(name, name, name + "2")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readAllBytes(file)).isEqualTo(before);
    EdtChildMutations.rename(file, null, null, "attributes", name, upper);
    assertThat(attributesOf(file)).containsExactly(upper, name + "2");
  }

  @Test
  void записьСвойствНеИгнорируетПодменуРеквизитаТабличнойЧасти() throws Exception {
    Path file = newCatalog();
    String name = EdtObjectReader.read(file).name();
    EdtChildMutations.add(file, model, "tabularSections", name);
    EdtChildMutations.addNested(file, model, "tabularSections", name, "attributes", name);
    var dto = EdtObjectProperties.readDto(file, model);
    dto.tabularSections.getFirst().attributes.getFirst().name += "2";
    dto.comment = name;
    byte[] before = Files.readAllBytes(file);
    assertThatThrownBy(() -> EdtObjectWriter.writeDto(file, dto, model))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readAllBytes(file)).isEqualTo(before);
  }

  @Test
  void повторноеИмяОтклоняется() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");
    byte[] before = Files.readAllBytes(file);

    assertThatThrownBy(() -> EdtChildMutations.add(file, model, "attributes", "Наценка"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Наценка");
    assertThat(Files.readAllBytes(file)).isEqualTo(before);
  }

  @Test
  void неизвестныйУзелОтклоняется() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");
    byte[] before = Files.readAllBytes(file);

    assertThatThrownBy(() -> EdtChildMutations.rename(file, null, null, "attributes", "Нет", "Другое"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Files.readAllBytes(file)).isEqualTo(before);
  }

  @Test
  void файлСLfОстаётсяСLf() throws Exception {
    Path file = copyOf("Catalogs/Валюты/Валюты.mdo");
    Files.writeString(file, Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n"),
        StandardCharsets.UTF_8);

    EdtChildMutations.add(file, model, "attributes", "НовыйРеквизит");

    assertThat(Files.readString(file, StandardCharsets.UTF_8)).doesNotContain("\r");
    assertThat(attributesOf(file)).endsWith("НовыйРеквизит");
  }

  /**
   * Свойства новой табличной части - те, что знает формат платформы проекта:
   * длины номера строки нет в форматах до 2.20, и 1С:EDT при импорте их
   * выгрузки её не пишет. Узел проекта совпадает в этом с узлом выгрузки
   * конфигуратора того же формата.
   */
  @ParameterizedTest
  @EnumSource(value = SchemaVersion.class, names = "V2_22", mode = EnumSource.Mode.EXCLUDE)
  void табличнаяЧастьПоФорматуПлатформыПроекта(SchemaVersion version) throws Exception {
    Path configuration = EdtConfigurationScaffold.create(
        workDir.resolve("Проект"), null, "Основа", null, null, null, version, model);
    EdtObjectScaffold.add(configuration, model, MdObjectAddType.CATALOG, "Товары");
    Path catalog = configuration.getParent().getParent().resolve("Catalogs/Товары/Товары.mdo");
    EdtChildMutations.add(catalog, model, "tabularSections", "Состав");

    Path dump = workDir.resolve("Товары.xml");
    Files.writeString(dump, GoldenScaffold.generateObject(MdObjectAddType.CATALOG, "Товары", version),
        StandardCharsets.UTF_8);
    MdObjectChildMutations.addTabularSection(dump, version, "Состав");

    assertThat(Files.readString(catalog, StandardCharsets.UTF_8).contains("<lineNumberLength>"))
        .as(version.name())
        .isEqualTo(Files.readString(dump, StandardCharsets.UTF_8).contains("<LineNumberLength>"));
    assertThat(EdtObjectProperties.readDto(catalog, model).tabularSections)
        .extracting(node -> node.name).containsExactly("Состав");
  }
}
