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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObjectConfigurationPropertiesTest {

  private static final SchemaVersion VERSION = SchemaVersion.V2_20;
  private static final Path DESIGNER = Path.of("fixtures/ssl31/src/cf");
  private static final Path EDT = Path.of("fixtures/ssl31-edt/ssl31/src");

  @TempDir Path temp;

  @Test
  void параметрВыбораПоказываетСодержимоеФиксированногоМассива() throws Exception {
    var dto = MdObjectPropertiesEdit.readDto(DESIGNER.resolve("Catalogs/НаборыГруппДоступа.xml"), VERSION);
    var values = dto.attributes.stream().filter(attribute -> attribute.choiceParameters != null)
      .flatMap(attribute -> attribute.choiceParameters.stream()).map(parameter -> parameter.valueText).toList();
    assertTrue(values.contains("Catalog.ГруппыПользователей.EmptyRef, Catalog.ГруппыВнешнихПользователей.EmptyRef"));
  }

  @Test
  void additionalIndexesRespectFormatAndPreserveFieldOrder() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      boolean edt = fixture.equals(EDT);
      Path object = catalog(fixture, "СтраныМира");
      SchemaVersion version = edt ? null : VERSION;
      var before = AdditionalIndexes.read(object, version);
      var first = new AdditionalIndexes.Index("a062bbbd-29ad-45bf-82e9-353bdf951f38", "ПоКоду",
        "Catalog.СтраныМира", List.of("Code", "Ref"), List.of("Description"));
      AdditionalIndexes.write(object, version, new AdditionalIndexes.Data(before.generation(), List.of(first)));
      var saved = AdditionalIndexes.read(object, version);
      assertEquals(List.of(first), saved.indexes());
      assertThrows(IllegalArgumentException.class, () -> AdditionalIndexes.write(object, version, before));
      var reordered = new AdditionalIndexes.Index(first.id(), first.name(), first.table(),
        List.of("Ref", "Code"), List.of());
      AdditionalIndexes.write(object, version, new AdditionalIndexes.Data(saved.generation(), List.of(reordered)));
      assertEquals(List.of(reordered), AdditionalIndexes.read(object, version).indexes());
      if (!edt) {
        assertThrows(IllegalArgumentException.class, () -> AdditionalIndexes.read(object, SchemaVersion.V2_18));
      }
    }
  }

  @Test
  void characteristicsKeepUneditedFilterAndUseActualSources() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      Path object = catalog(fixture, "Пользователи");
      var before = ObjectCharacteristics.read(object);
      var rows = new ArrayList<>(before.rows());
      var old = rows.getFirst();
      SchemaVersion version = fixture.equals(EDT) ? null : VERSION;
      var editor = ObjectCharacteristics.readForEditor(object, version);
      assertEquals(before.rows(), editor.rows());
      assertEquals("Справочник_Пользователи", editor.details().getFirst().filterValue());
      assertTrue(editor.details().getFirst().filterField().endsWith(".ИмяПредопределенногоНабора"));
      rows.set(0, new ObjectCharacteristics.Setting(0, old.types(), "", old.values(), old.object(), old.type(), old.value()));
      ObjectCharacteristics.write(object, new ObjectCharacteristics.Data(before.generation(), rows));
      var after = ObjectCharacteristics.readForEditor(object, version);
      assertEquals(rows, after.rows());
      assertEquals(editor.details(), after.details());
      assertTrue(Files.readString(object).contains("Справочник_Пользователи"));
      assertThrows(IllegalArgumentException.class, () -> ObjectCharacteristics.write(object, before));
    }
  }

  @Test
  void characteristicTabularSectionIncludesOwnerReference() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      Path object = fixture.resolve(fixture.equals(EDT)
        ? "Catalogs/СтраныМира/СтраныМира.mdo" : "Catalogs/СтраныМира.xml");
      SchemaVersion version = fixture.equals(EDT) ? null : VERSION;
      var editor = ObjectCharacteristics.readForEditor(object, version);
      var reference = editor.rows().getFirst().object();
      assertTrue(reference.endsWith(".StandardAttribute.Ref"));
      assertEquals("Ссылка", editor.fieldLabels().get(reference));
    }
  }

  @Test
  void predefinedCalculationRenameKeepsLocalReferences() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      boolean edt = fixture.equals(EDT);
      String name = "_ДемоОсновныеНачисления";
      String directory = "ChartsOfCalculationTypes/";
      Path object = copy(fixture, edt ? directory + name + "/" + name + ".mdo" : directory + name + ".xml");
      Path data = edt ? object : copy(fixture, directory + name + "/Ext/Predefined.xml");
      var before = PredefinedData.read(object);
      var referenced = before.items().stream().filter(row -> "ОплатаКомандировки".equals(row.name()))
        .findFirst().orElseThrow();
      var rows = before.items().stream().map(row -> row == referenced
        ? new PredefinedData.Item(row.id(), row.parentId(), "Командировка", row.code(), row.description(), row.folder())
        : row).toList();
      PredefinedData.write(object, edt ? null : VERSION, new PredefinedData.Change(before.generation(), rows));
      assertTrue(Files.readString(data).contains("ChartOfCalculationTypes." + name + ".Командировка"));
      var generation = PredefinedData.read(object).generation();
      assertThrows(IllegalArgumentException.class, () -> PredefinedData.write(object, edt ? null : VERSION,
        new PredefinedData.Change(generation, rows.stream().filter(row -> !row.id().equals(referenced.id())).toList())));
    }
  }

  @Test
  void predefinedAccountsEditScalarsFlagsAndSubconto() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      boolean edt = fixture.equals(EDT);
      copy(fixture, edt ? "Configuration/Configuration.mdo" : "Configuration.xml");
      String name = "_ДемоОсновной";
      String dir = "ChartsOfAccounts/" + name;
      Path file = copy(fixture, edt ? dir + "/" + name + ".mdo" : dir + ".xml");
      Path data = edt ? file : copy(fixture, dir + "/Ext/Predefined.xml");
      String plan = "_ДемоВидыСубконто";
      String planDir = "ChartsOfCharacteristicTypes/" + plan;
      copy(fixture, edt ? planDir + "/" + plan + ".mdo" : planDir + ".xml");
      if (!edt) {
        copy(fixture, planDir + "/Ext/Predefined.xml");
      }

      var before = PredefinedData.read(file);
      var settings = before.options();
      assertEquals(3, settings.maxSubconto());
      assertEquals(2, settings.accountFlags().size());
      assertEquals(3, settings.subcontoFlags().size());
      assertFalse(settings.subcontoTypes().isEmpty());
      var item = before.items().stream().filter(row -> row.name().equals("НДСПоПриобретеннымЦенностям"))
        .findFirst().orElseThrow();
      var dimension = new PredefinedData.Subconto(settings.subcontoTypes().getFirst(), true,
        List.of(settings.subcontoFlags().getFirst()));
      var account = new PredefinedData.Account("Passive", true, "19а", List.of(settings.accountFlags().getFirst()),
        List.of(dimension));
      var changed = new PredefinedData.Item(item.id(), item.parentId(), item.name(), item.code(),
        item.description(), item.folder(), account, null);
      var rows = before.items().stream().map(row -> row == item ? changed : row).toList();
      PredefinedData.write(file, edt ? null : VERSION, new PredefinedData.Change(before.generation(), rows));
      var after = PredefinedData.read(file);
      assertEquals(rows, after.items());
      String xml = Files.readString(data);
      assertTrue(xml.indexOf("19а") < xml.indexOf(edt ? "<childItems" : "<ChildItems>"));
      PredefinedData.write(file, edt ? null : VERSION, new PredefinedData.Change(after.generation(), before.items()));
      assertEquals(before.items(), PredefinedData.read(file).items());
    }
  }

  @Test
  void predefinedCalculationLinksCanBeEditedByStableId() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      boolean edt = fixture.equals(EDT);
      String name = "_ДемоОсновныеНачисления";
      String dir = "ChartsOfCalculationTypes/" + name;
      Path file = copy(fixture, edt ? dir + "/" + name + ".mdo" : dir + ".xml");
      Path data = edt ? file : copy(fixture, dir + "/Ext/Predefined.xml");
      var before = PredefinedData.read(file);
      var item = before.items().getFirst();
      var related = before.items().get(1);
      String ref = "id:" + related.id();
      var edited = new PredefinedData.Item(item.id(), item.parentId(), item.name(), item.code(), item.description(),
        item.folder(), null, new PredefinedData.Calculation(false, List.of(), List.of(ref), List.of(ref)));
      var renamed = new PredefinedData.Item(related.id(), related.parentId(), "Командировка", related.code(),
        related.description(), related.folder(), null, related.calculation());
      PredefinedData.write(file, edt ? null : VERSION,
        new PredefinedData.Change(before.generation(), List.of(edited, renamed)));

      String full = "ChartOfCalculationTypes." + name + ".Командировка";
      var after = PredefinedData.read(file);
      assertEquals(new PredefinedData.Calculation(false, List.of(), List.of(full), List.of(full)),
        after.items().getFirst().calculation());
      String saved = Files.readString(data);
      assertThrows(IllegalArgumentException.class, () -> PredefinedData.write(file, edt ? null : VERSION,
        new PredefinedData.Change(after.generation(), List.of(after.items().getFirst()))));
      assertEquals(saved, Files.readString(data));
    }
  }

  @Test
  void standardAttributeEditsAffectOnlyApplicableRow() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      Path object = catalog(fixture, "СтраныМира");
      SchemaVersion version = fixture.equals(EDT) ? null : VERSION;
      var model = StandardAttributeProperties.read(object, version);
      assertFalse(model.attributes().stream().anyMatch(row -> List.of("Parent", "Owner").contains(row.name())));
      var stored = model.attributes().stream().filter(row -> "Code".equals(row.name())).findFirst().orElseThrow();
      var old = stored.properties();
      var edited = new StandardAttributeProperties.Properties(old.synonym(), old.comment(), "Подсказка & код",
        old.fillChecking(), "Use", old.choiceForm(), List.of(new StandardAttributeProperties.Link("Отбор.Код",
        "Catalog.СтраныМира.StandardAttribute.Code", "Clear")));
      StandardAttributeProperties.write(object, version,
        new StandardAttributeProperties.Change(model.generation(), Map.of("Code", edited)));
      var fresh = StandardAttributeProperties.read(object, version);
      assertEquals(edited, fresh.attributes().stream().filter(row -> "Code".equals(row.name()))
        .findFirst().orElseThrow().properties());
      assertEquals(model.attributes().stream().filter(row -> !"Code".equals(row.name())).toList(),
        fresh.attributes().stream().filter(row -> !"Code".equals(row.name())).toList());
    }
  }

  @Test
  void commonAttributeUseKeepsConditionalSeparation() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      boolean edt = fixture.equals(EDT);
      Path object = catalog(fixture, "СтраныМира");
      String name = "ОтредактированныеПредопределенныеРеквизиты";
      copy(fixture, edt ? "CommonAttributes/" + name + "/" + name + ".mdo"
        : "CommonAttributes/" + name + ".xml");
      SchemaVersion version = edt ? null : VERSION;
      String tag = "commonAttributes";
      var model = ObjectComposition.read(object, version, tag);
      var original = model.rows().stream().filter(row -> name.equals(row.name())).findFirst().orElseThrow();
      String mode = "USE".equals(original.mode()) ? "DONT_USE" : "USE";
      ObjectComposition.apply(object, version, tag, List.of(new ObjectComposition.Edit(name, model.object(), mode)));
      var edited = ObjectComposition.read(object, version, tag).rows().getFirst();
      assertEquals(mode, edited.mode());
      assertEquals(original.conditionalSeparation(), edited.conditionalSeparation());
    }
  }

  @Test
  void составДокументаИРегистраторыМеняютСвязьУВладельца() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      boolean edt = fixture.equals(EDT);
      copy(fixture, edt ? "Configuration/Configuration.mdo" : "Configuration.xml");
      Path document = descriptor(fixture, "Documents", "_ДемоРеализацияТоваров");
      descriptor(fixture, "DocumentJournals", "_ДемоЖурналВсехДокументов");
      descriptor(fixture, "Sequences", "_ДемоДвижениеТоваров");
      descriptor(fixture, "Documents", "Анкета");
      Path register = descriptor(fixture, "InformationRegisters", "ОтветыНаВопросыАнкет");
      Path independent = descriptor(fixture, "InformationRegisters", "_ДемоЗаведующиеМестамиХранения");
      SchemaVersion version = edt ? null : VERSION;
      assertThrows(IllegalArgumentException.class, () -> ObjectComposition.read(independent, version, "recorders"));
      for (String section : List.of("documentJournals", "recorders")) {
        Path target = section.equals("recorders") ? register : document;
        var before = ObjectComposition.read(target, version, section);
        var selected = before.rows().stream().filter(row -> row.refs().contains(before.object())).findFirst().orElseThrow();
        for (boolean flag : List.of(false, true)) {
          var edit = new ObjectComposition.Edit(selected.name(), before.object(), Boolean.toString(flag));
          ObjectComposition.apply(target, version, section, List.of(edit));
          var actual = ObjectComposition.read(target, version, section).rows().stream()
            .filter(row -> row.name().equals(selected.name())).findFirst().orElseThrow();
          assertEquals(flag, actual.refs().contains(before.object()), section);
        }
      }
    }
  }

  @Test
  void исключениеДокументаПроверяетВсеГрафыИИзмеренияДоЗаписи() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      boolean edt = fixture.equals(EDT);
      SchemaVersion version = edt ? null : VERSION;
      copy(fixture, edt ? "Configuration/Configuration.mdo" : "Configuration.xml");
      Path journal = descriptor(fixture, "DocumentJournals", "_ДемоСкладскиеДокументы");
      Path all = descriptor(fixture, "DocumentJournals", "_ДемоЖурналВсехДокументов");
      Path sequence = descriptor(fixture, "Sequences", "_ДемоДвижениеТоваров");
      for (String section : List.of("documentJournals", "sequences")) {
        boolean journals = section.equals("documentJournals");
        Path owner = journals ? journal : sequence;
        Path doc = descriptor(fixture, "Documents", journals ? "_ДемоСписаниеТоваров" : "_ДемоРеализацияТоваров");
        var before = ObjectComposition.read(doc, version, section);
        var edits = before.rows().stream().filter(row -> row.refs().contains(before.object()))
          .map(row -> new ObjectComposition.Edit(row.name(), before.object(), "false")).toList();
        assertEquals(journals ? 2 : 1, edits.size());
        String original = Files.readString(owner);
        String other = Files.readString(all);
        var error = assertThrows(IllegalArgumentException.class, () -> ObjectComposition.apply(doc, version, section, edits));
        assertTrue(error.getMessage().contains(journals ? "Организация" : "Номенклатура"), error::getMessage);
        assertEquals(original, Files.readString(owner));
        assertEquals(other, Files.readString(all));
        assertEquals(before, ObjectComposition.read(doc, version, section));
        var model = io.github.yellowhammer.edt.EdtModel.bundled();
        var dto = edt ? io.github.yellowhammer.edt.EdtObjectProperties.readDto(owner, model)
          : MdObjectPropertiesEdit.readDto(owner, version);
        assertTrue((journals ? dto.documentJournal.registeredDocuments : dto.documents).remove(before.object()));
        assertThrows(IllegalArgumentException.class, () -> {
          if (edt) {
            io.github.yellowhammer.edt.EdtObjectWriter.writeDto(owner, dto, model);
          } else {
            MdObjectPropertiesEdit.writeDto(owner, version, dto);
          }
        });
        assertEquals(original, Files.readString(owner));
      }
    }
  }

  @Test
  void изменениеТипаИзмеренияПоследовательностиСохраняетСвязи() throws Exception {
    Path sequence = descriptor(DESIGNER, "Sequences", "_ДемоДвижениеТоваров");
    var dto = MdObjectPropertiesEdit.readDto(sequence, VERSION);
    assertEquals(List.of("Номенклатура", "МестоХранения"), dto.dimensions.stream().map(row -> row.name).toList());
    var types = dto.dimensions.getFirst().type.types;
    assertEquals(List.of("cfg:CatalogRef._ДемоНоменклатура"), types);
    types.add("xs:boolean");
    MdObjectPropertiesEdit.writeDto(sequence, VERSION, dto, Map.of());
    var updated = MdObjectPropertiesEdit.readDto(sequence, VERSION);
    assertEquals(types, updated.dimensions.getFirst().type.types);
    assertEquals(dto.documents, updated.documents);
    assertEquals(dto.registerRecords, updated.registerRecords);
    String xml = Files.readString(sequence);
    assertTrue(xml.contains("Document._ДемоРеализацияТоваров.TabularSection.Товары.Attribute.Номенклатура"));
    assertTrue(xml.contains("AccumulationRegister._ДемоОстаткиТоваровВМестахХранения.Dimension.Номенклатура"));
  }

  @Test
  void изменениеОпределяемогоТипаВОбоихФорматах() throws Exception {
    String name = null;
    try (var files = Files.list(DESIGNER.resolve("DefinedTypes"))) {
      for (Path path : files.filter(file -> file.toString().endsWith(".xml")).sorted().toList()) {
        String candidate = path.getFileName().toString().replaceFirst("\\.xml$", "");
        var type = MdObjectPropertiesEdit.readDto(path, VERSION).valueType;
        if (type.types.size() > 1 && !type.types.contains("xs:boolean")
          && Files.isRegularFile(EDT.resolve("DefinedTypes").resolve(candidate).resolve(candidate + ".mdo"))) {
          name = candidate;
          break;
        }
      }
    }
    assertTrue(name != null, "Нужен составной определяемый тип в обоих форматах");
    for (Path fixture : List.of(DESIGNER, EDT)) {
      boolean edt = fixture.equals(EDT);
      Path file = descriptor(fixture, "DefinedTypes", name);
      var model = io.github.yellowhammer.edt.EdtModel.bundled();
      var dto = edt ? io.github.yellowhammer.edt.EdtObjectProperties.readDto(file, model)
        : MdObjectPropertiesEdit.readDto(file, VERSION);
      assertFalse(dto.valueType.types.contains("xs:boolean"));
      dto.valueType.types.add("xs:boolean");
      if (edt) {
        io.github.yellowhammer.edt.EdtObjectWriter.writeDto(file, dto, model);
      } else {
        MdObjectPropertiesEdit.writeDto(file, VERSION, dto, Map.of());
      }
      var updated = edt ? io.github.yellowhammer.edt.EdtObjectProperties.readDto(file, model)
        : MdObjectPropertiesEdit.readDto(file, VERSION);
      assertEquals(dto.valueType.types, updated.valueType.types);
      assertEquals(dto.valueType.typeSets, updated.valueType.typeSets);
      assertEquals(dto.synonym, updated.synonym);
    }
  }

  @Test
  void типКритерияИПоляТабличнойЧасти() throws Exception {
    for (Path fixture : List.of(DESIGNER, EDT)) {
      boolean edt = fixture.equals(EDT);
      copy(fixture, edt ? "Configuration/Configuration.mdo" : "Configuration.xml");
      Path criterion = descriptor(fixture, "FilterCriteria", "СвязанныеДокументы");
      descriptor(fixture, "Documents", "_ДемоЗаказПокупателя");
      var model = io.github.yellowhammer.edt.EdtModel.bundled();
      var dto = edt ? io.github.yellowhammer.edt.EdtObjectProperties.readDto(criterion, model)
        : MdObjectPropertiesEdit.readDto(criterion, VERSION);
      var fields = ObjectComposition.criterionFields(criterion, edt ? null : VERSION);
      String column = dto.contentRefs.stream().filter(ref -> ref.contains(".TabularSection.") && fields.containsKey(ref))
        .findFirst().orElseThrow();
      assertTrue(fields.get(column).stream().anyMatch(dto.valueType.types::contains));
      java.util.Collections.reverse(dto.valueType.types);
      if (edt) {
        io.github.yellowhammer.edt.EdtObjectWriter.writeDto(criterion, dto, model);
      } else {
        MdObjectPropertiesEdit.writeDto(criterion, VERSION, dto, Map.of());
      }
      var updated = edt ? io.github.yellowhammer.edt.EdtObjectProperties.readDto(criterion, model)
        : MdObjectPropertiesEdit.readDto(criterion, VERSION);
      assertEquals(dto.valueType.types, updated.valueType.types);
      assertEquals(dto.contentRefs, updated.contentRefs);
    }
  }

  private Path descriptor(Path fixture, String dir, String name) throws IOException {
    return copy(fixture, dir + "/" + name + (fixture.equals(EDT) ? "/" + name + ".mdo" : ".xml"));
  }

  private Path catalog(Path root, String name) throws IOException {
    boolean edt = root.equals(EDT);
    copy(root, edt ? "Configuration/Configuration.mdo" : "Configuration.xml");
    return copy(root, edt ? "Catalogs/" + name + "/" + name + ".mdo" : "Catalogs/" + name + ".xml");
  }

  private Path copy(Path source, String relative) throws IOException {
    Path target = temp.resolve(source.equals(EDT) ? "edt" : "cf").resolve(relative);
    Files.createDirectories(target.getParent());
    return Files.copy(source.resolve(relative), target);
  }
}
