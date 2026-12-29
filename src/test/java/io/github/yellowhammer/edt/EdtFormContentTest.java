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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.cf.FormContentDto;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyDictionary.FormItemPropertyDto;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyDictionary;
import io.github.yellowhammer.designerxml.cf.FormContentRead;
import io.github.yellowhammer.designerxml.cf.FormFillChecking;
import io.github.yellowhammer.designerxml.cf.FormItemDto;

/**
 * Содержимое управляемой формы в формате EDT.
 *
 * Сверяется с той же формой в выгрузке конфигуратора: разметка у форматов
 * разная, а состав элементов, реквизитов и команд обязан совпасть.
 */
class EdtFormContentTest {

  private static Path edtSource;
  private static Path designerCf;
  private static EdtModel model;
  private static Map<String, List<FormItemPropertyDto>> dictionary;

  @BeforeAll
  static void locate() throws Exception {
    model = EdtModel.bundled();
    dictionary = FormItemPropertyDictionary.forVersion(SchemaVersion.V2_21);
    edtSource = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src");
    designerCf = Path.of(System.getProperty("fixtures.ssl31.root"), "src", "cf");
    assertThat(edtSource).exists();
    assertThat(designerCf).exists();
  }

  @Test
  void commandAvailabilityUsesAbsentEdtFlags() throws Exception {
    var exchange = EdtFormContent.read(edtSource.resolve(
      "ExchangePlans/_ДемоАвтономнаяРабота/Forms/ФормаУзла/Form.form"), model);
    assertThat(exchange.properties.get("Customizable")).isEqualTo("false");
    for (String form : List.of("Tasks/ЗадачаИсполнителя/Forms/ФормаСписка/",
        "Catalogs/_ДемоБанковскиеСчета/Forms/ФормаВыбора/")) {
      var edt = EdtFormContent.read(edtSource.resolve(form + "Form.form"), model);
      assertThat(edt.properties.get("Customizable")).isEqualTo("true");
      Map<String, FormItemDto> items = new java.util.HashMap<>();
      collect(edt.items, items);
      assertThat(items.get("Список").properties.get("ChangeRowSet")).isEqualTo(form.startsWith("Tasks") ? "false" : "true");
    }
  }

  @Test
  void tableCommandsAreIndependentOfRoot() throws Exception {
    String form = "InformationRegisters/ОбработчикиОбновления/Forms/ФормаВыбора/";
    var designer = FormContentRead.read(designerCf.resolve(form + "Ext/Form.xml"), SchemaVersion.V2_20);
    var edt = EdtFormContent.read(edtSource.resolve(form + "Form.form"), model);
    for (var content : List.of(designer, edt)) {
      Map<String, FormItemDto> items = new java.util.HashMap<>();
      collect(content.items, items);
      assertThat(items.get("СписокОбработчиков").excludedCommands)
        .containsExactly("Add", "Change", "Copy", "Delete", "MoveDown", "MoveUp");
      assertThat(content.excludedCommands).doesNotContain("Add", "MoveDown");
    }
  }

  @Test
  void excludedCommandsMatchDesigner() throws Exception {
    for (String form : List.of("Catalogs/_ДемоБанковскиеСчета/Forms/ФормаВыбора/",
        "Reports/АнализОпроса/Forms/ФормаОтчета/", "Tasks/ЗадачаИсполнителя/Forms/ФормаЗадачи/")) {
      var designer = FormContentRead.read(designerCf.resolve(form + "Ext/Form.xml"), SchemaVersion.V2_20);
      var edt = EdtFormContent.read(edtSource.resolve(form + "Form.form"), model);
      assertThat(edt.excludedCommands).as(form).isNotEmpty().containsExactlyElementsOf(designer.excludedCommands);
    }
  }

  @Test
  void commonColumnVisibilityIsIndependentOfVisible() throws Exception {
    String form = "Catalogs/_ДемоМестаХранения/Forms/ФормаСписка/";
    var designer = FormContentRead.read(designerCf.resolve(form + "Ext/Form.xml"), SchemaVersion.V2_20);
    var edt = EdtFormContent.read(edtSource.resolve(form + "Form.form"), model);
    for (FormContentDto content : List.of(designer, edt)) {
      Map<String, FormItemDto> items = new java.util.HashMap<>();
      collect(content.items, items);
      assertThat(items.get("СписокМОЛ").userVisible).isFalse();
      assertThat(items.get("СписокМОЛ").visible).isNotEqualTo(false);
      assertThat(items.get("СписокНаименование").userVisible).isNotEqualTo(false);
    }
  }

  @Test
  void currentRowUrlPermissionMatchesDesignerEvenWhenEdtOmitsTheFlag() throws Exception {
    for (String catalog : List.of("ИнформационныеСсылкиДляФорм", "_ДемоМестаХранения")) {
      String form = "Catalogs/" + catalog + "/Forms/ФормаСписка/";
      var designer = FormContentRead.read(designerCf.resolve(form + "Ext/Form.xml"), SchemaVersion.V2_20);
      var edt = EdtFormContent.read(edtSource.resolve(form + "Form.form"), model);
      Map<String, FormItemDto> expected = new java.util.HashMap<>();
      Map<String, FormItemDto> actual = new java.util.HashMap<>();
      collect(designer.items, expected);
      collect(edt.items, actual);
      String key = "AllowGettingCurrentRowURL";
      assertThat(actual.get("Список").properties).as(catalog)
          .containsEntry(key, expected.get("Список").properties.get(key));
    }
  }

  @Test
  void currenciesElementReadsGroupDirectionAndChoiceCaptions() throws Exception {
    String form = "Catalogs/Валюты/Forms/ФормаЭлемента/";
    FormContentDto edt = EdtFormContent.read(edtSource.resolve(form + "Form.form"), model);
    FormContentDto xml = FormContentRead.read(designerCf.resolve(form + "Ext/Form.xml"), SchemaVersion.V2_21);
    for (FormContentDto content : List.of(edt, xml)) {
      Map<String, FormItemDto> elements = new java.util.HashMap<>();
      collect(content.items, elements);
      assertThat(elements.get("ГруппаСпособУстановкиКурса").group).isEqualTo("Vertical");
      assertThat(elements.get("ГруппаШапка").group).isEqualTo("Vertical");
      FormItemDto formula = elements.get("ФормулаРасчетаКурса");
      assertThat(formula.width).isEqualTo("35");
      assertThat(formula.horizontalStretch).isEqualTo("false");
      assertThat(elements.get("КурсВалютыВводитсяВручную").choicePresentation).isEqualTo("вводится вручную");
      assertThat(elements.get("КурсВалютыЗагружаетсяИзИнтернета").choicePresentation).isEqualTo("загружается из Интернета");
      assertThat(elements.get("КурсВалютыСвязанСКурсомДругойВалюты").choicePresentation).isEqualTo("связан с курсом другой валюты:");
      assertThat(elements.get("КурсВалютыРассчитываетсяПоФормуле").choicePresentation).isEqualTo("рассчитывается по формуле:");
    }
  }

  /** Имена элементов формы вместе с вложенными. */
  private static List<String> names(List<FormItemDto> items) {
    List<String> names = new ArrayList<>();
    for (FormItemDto item : items) {
      names.add(item.name);
      names.addAll(names(item.items));
    }
    return names;
  }

  @Test
  void картинкиКомандДоступныКнопкамВОбоихФорматах() throws Exception {
    var edt = EdtFormContent.read(edtSource.resolve("CommonForms/ФормаОтчета/Form.form"), model);
    var cf = FormContentRead.read(designerCf.resolve("CommonForms/ФормаОтчета/Ext/Form.xml"), SchemaVersion.V2_20);
    for (var content : List.of(cf, edt)) {
      var mail = content.commands.stream().filter(c -> "ОтправитьПоПочте".equals(c.name)).findFirst().orElseThrow();
      assertThat(mail.picture.variant()).isEqualTo("common");
      assertThat(mail.picture.reference()).isEqualTo("ЭлектронноеПисьмо");
      var settings = content.commands.stream().filter(c -> "ВсеНастройки".equals(c.name)).findFirst().orElseThrow();
      assertThat(settings.picture.variant()).isEqualTo("standard");
      assertThat(settings.picture.reference()).isEqualTo("ReportSettings");
    }
  }

  @Test
  void составФормыСовпадаетСВыгрузкойКонфигуратора() throws Exception {
    FormContentDto edt = EdtFormContent.read(edtSource.resolve("Catalogs/Валюты/Forms/ФормаСписка/Form.form"), model);
    FormContentDto designer = FormContentRead.read(
        designerCf.resolve("Catalogs/Валюты/Forms/ФормаСписка/Ext/Form.xml"), SchemaVersion.V2_21);

    assertThat(new TreeSet<>(names(edt.items))).isEqualTo(new TreeSet<>(names(designer.items)));
    assertThat(edt.attributes).extracting(attribute -> attribute.name)
        .isEqualTo(designer.attributes.stream().map(attribute -> attribute.name).toList());
    assertThat(edt.commands).extracting(command -> command.name)
        .isEqualTo(designer.commands.stream().map(command -> command.name).toList());
    assertThat(edt.events).extracting(event -> event.name)
        .containsExactlyInAnyOrderElementsOf(designer.events.stream().map(event -> event.name).toList());
  }

  @Test
  void видыИСвойстваЭлементовКакУКонфигуратора() throws Exception {
    for (String[] form : new String[][] {
        {"Catalogs/Валюты/Forms/ФормаСписка/Form.form", "Catalogs/Валюты/Forms/ФормаСписка/Ext/Form.xml"},
        {"CommonForms/_ДемоМоиНастройки/Form.form", "CommonForms/_ДемоМоиНастройки/Ext/Form.xml"}}) {
      FormContentDto edt = EdtFormContent.read(edtSource.resolve(form[0]), model);
      FormContentDto designer = FormContentRead.read(designerCf.resolve(form[1]), SchemaVersion.V2_21);
      String designerXml = java.nio.file.Files.readString(designerCf.resolve(form[1]));
      Map<String, FormItemDto> written = new java.util.HashMap<>();
      collect(designer.items, written);
      List<FormItemDto> items = new ArrayList<>();
      collect(edt.items, items);

      for (FormItemDto item : items) {
        FormItemDto other = written.get(item.name);
        assertThat(other).as(form[0] + ": " + item.name).isNotNull();
        assertThat(item.type).as(form[0] + ": вид " + item.name).isEqualTo(other.type);
        // Свойства названы как у конфигуратора, а записанные в обеих выгрузках ещё и совпадают
        // значением: незаписанное свойство разбор выгрузки отдаёт умолчанием своего класса
        for (Map.Entry<String, String> property : item.properties.entrySet()) {
          assertThat(FormItemPropertyDictionary.find(dictionary, item.type, property.getKey()))
              .as(item.name + "." + property.getKey()).isPresent();
          String designerValue = other.properties.get(property.getKey());
          if (designerValue != null && writtenInDesigner(designerXml, other, property.getKey())) {
            assertThat(property.getValue()).as(item.name + "." + property.getKey()).isEqualTo(designerValue);
          }
        }
      }
    }
  }

  /** Записано ли свойство в выгрузке у самого элемента, а не подразумевается умолчанием. */
  private static boolean writtenInDesigner(String designerXml, FormItemDto item, String property) {
    int start = designerXml.indexOf("name=\"" + item.name + "\" id=\"" + item.id + "\"");
    if (start < 0) {
      return false;
    }
    int end = designerXml.indexOf("<ChildItems>", start);
    int closing = designerXml.indexOf("</" + item.type + ">", start);
    if (end < 0 || (closing >= 0 && closing < end)) {
      end = closing;
    }
    String block = end < 0 ? designerXml.substring(start) : designerXml.substring(start, end);
    return block.contains("<" + property + ">");
  }

  private static void collect(List<FormItemDto> items, Map<String, FormItemDto> out) {
    for (FormItemDto item : items) {
      out.put(item.name, item);
      collect(item.items, out);
    }
  }

  private static void collect(List<FormItemDto> items, List<FormItemDto> out) {
    for (FormItemDto item : items) {
      out.add(item);
      collect(item.items, out);
    }
  }

  @Test
  void путьКДаннымЭлементаКакУКонфигуратора() throws Exception {
    String form = "Documents/_ДемоПоручениеЭкспедитору/Forms/ФормаДокумента/";
    FormContentDto edt = EdtFormContent.read(edtSource.resolve(form + "Form.form"), model);
    FormContentDto designer = FormContentRead.read(designerCf.resolve(form + "Ext/Form.xml"), SchemaVersion.V2_21);
    Map<String, FormItemDto> written = new java.util.HashMap<>();
    collect(designer.items, written);
    List<FormItemDto> items = new ArrayList<>();
    collect(edt.items, items);

    // Путь к данным у EDT записан сегментами во вложенном узле, а читается строкой, как у конфигуратора
    assertThat(items).filteredOn(item -> item.dataPath != null && !item.dataPath.isEmpty()).hasSizeGreaterThan(5);
    for (FormItemDto item : items) {
      String expected = written.get(item.name).dataPath;
      assertThat(item.dataPath).as(item.name).isEqualTo(expected == null ? "" : expected);
    }
  }

  @Test
  void составФормыКакУКонфигуратора() throws Exception {
    for (String form : List.of("CommonForms/ПраваДоступаУпрощенно/", "Catalogs/Валюты/Forms/ФормаЭлемента/",
        "DataProcessors/ИнформационныйЦентр/Forms/ВзаимодействияПоОбращению/")) {
      FormContentDto edt = EdtFormContent.read(edtSource.resolve(form + "Form.form"), model);
      FormContentDto designer = FormContentRead.read(designerCf.resolve(form + "Ext/Form.xml"), SchemaVersion.V2_21);

      assertThat(composition(edt)).as(form).isEqualTo(composition(designer));
    }
  }

  /** Состав формы строками: реквизиты с колонками и заголовками, команды, параметры, обработчики. */
  private static List<String> composition(FormContentDto content) {
    List<String> out = new ArrayList<>();
    for (var attribute : content.attributes) {
      out.add("реквизит " + attribute.name + " «" + attribute.title + "» " + attribute.type.types);
      for (var column : attribute.columns) {
        out.add("  колонка " + column.name + " «" + column.title + "» " + column.type.types);
      }
    }
    content.commands.forEach(c -> out.add("команда " + c.name + " «" + c.title + "» " + c.action));
    content.parameters.forEach(p -> out.add("параметр " + p.name + " " + p.key + " " + p.type.types));
    // EDT раскладывает обработчики между элементом и описанием его вида: порядок событий не сравнивается
    List<String> events = new ArrayList<>();
    content.events.forEach(e -> events.add("событие формы " + e.name + " " + e.handler + " " + e.callType));
    List<FormItemDto> items = new ArrayList<>();
    collect(content.items, items);
    items.forEach(item -> item.events.forEach(
        e -> events.add("событие " + item.name + " " + e.name + " " + e.handler + " " + e.callType)));
    events.sort(null);
    out.addAll(events);
    return out;
  }

  @Test
  void видЭлементаБерётсяИзРазметки() throws Exception {
    FormContentDto edt = EdtFormContent.read(edtSource.resolve("Catalogs/Валюты/Forms/ФормаСписка/Form.form"), model);

    assertThat(edt.items).extracting(item -> item.type).contains("UsualGroup");
    assertThat(names(edt.items)).contains("Валюты", "ВалютыКонтекстноеМеню");
    // Заголовок и признаки читаются вместе с элементом
    assertThat(edt.items.get(0).title).isNotEmpty();
    assertThat(edt.items.get(0).visible).isTrue();
  }

  @Test
  void реквизитФормыНесётТипИОсновнуюТаблицу() throws Exception {
    FormContentDto edt = EdtFormContent.read(edtSource.resolve("Catalogs/Валюты/Forms/ФормаСписка/Form.form"), model);

    assertThat(edt.attributes).hasSize(1);
    assertThat(edt.attributes.get(0).name).isEqualTo("Список");
    assertThat(edt.attributes.get(0).mainTable).isEqualTo("Catalog.Валюты");
    assertThat(edt.attributes.get(0).main).isTrue();
  }

  @Test
  void проверкаЗаполненияУчитываетОбъектИРеквизитыСамойФормы() throws Exception {
    var form = EdtFormContent.read(edtSource.resolve("Catalogs/Валюты/Forms/ФормаЭлемента/Form.form"), model);
    var paths = FormFillChecking.requiredPaths(form, edtSource.resolve("Configuration/Configuration.mdo"), null);
    assertThat(paths).contains("Объект.Code", "Объект.Description", "Объект.НаименованиеПолное")
        .doesNotContain("Объект.Наценка");
    var common = EdtFormContent.read(edtSource.resolve(
        "CommonForms/ДобавлениеЭлектроннойПодписиИзФайла/Form.form"), model);
    assertThat(FormFillChecking.requiredPaths(common, null, null)).contains("Подписи");
  }

  @Test
  void всеФормыБиблиотекиЧитаютсяЦеликом() throws Exception {
    List<Path> forms;
    try (Stream<Path> files = Files.walk(edtSource)) {
      forms = files.filter(path -> path.getFileName().toString().equals("Form.form")).sorted().toList();
    }
    assertThat(forms).hasSizeGreaterThan(100);

    List<String> broken = new ArrayList<>();
    int items = 0;
    int checked = 0;
    for (Path form : forms) {
      FormContentDto dto = EdtFormContent.read(form, model);
      if (dto.items.isEmpty() && dto.attributes.isEmpty()) {
        broken.add(form.toString());
      }
      items += names(dto.items).size();
      Path xml = designerCf.resolve(edtSource.relativize(form.getParent())).resolve("Ext/Form.xml");
      var designer = FormContentRead.read(xml, SchemaVersion.V2_20);
      var paths = FormFillChecking.requiredPaths(dto, edtSource.resolve("Configuration/Configuration.mdo"), null);
      assertThat(paths).as("проверка заполнения %s", form).containsExactlyInAnyOrderElementsOf(
          FormFillChecking.requiredPaths(designer, designerCf.resolve("Configuration.xml"), SchemaVersion.V2_20));
      if (!paths.isEmpty()) {
        checked++;
      }
    }

    assertThat(broken).as("формы без содержимого").isEmpty();
    assertThat(items).isGreaterThan(1000);
    assertThat(checked).as("формы с проверкой заполнения реквизитов").isPositive();
  }

  @Test
  void формаОбщегоНазначенияЧитаетсяТакЖе() throws Exception {
    Path common = edtSource.resolve("CommonForms/_ДемоМоиНастройки/Form.form");
    if (!Files.isRegularFile(common)) {
      return;
    }

    FormContentDto edt = EdtFormContent.read(common, model);
    FormContentDto designer = FormContentRead.read(
        designerCf.resolve("CommonForms/_ДемоМоиНастройки/Ext/Form.xml"), SchemaVersion.V2_21);

    assertThat(new TreeSet<>(names(edt.items))).isEqualTo(new TreeSet<>(names(designer.items)));
  }
}
