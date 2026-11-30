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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PredefinedDataTest {

  private static final String FOLDER = "fd88da79-2e22-4f4b-9d65-bad429bbe78a";
  private static final String ITEM = "5f185bc0-9f00-4530-8d1f-1e83567fecdb";
  private static final SchemaVersion VERSION = SchemaVersion.V2_20;
  private static final Path DESIGNER_CATALOG =
    Path.of("fixtures/ssl31/src/cf/Catalogs/ВидыКонтактнойИнформации.xml");
  private static final Path EDT_CHART =
    Path.of("fixtures/ssl31-edt/ssl31/src/ChartsOfAccounts/_ДемоОсновной/_ДемоОсновной.mdo");

  @TempDir Path temp;

  @Test
  void createsMovesAndDeletesDesignerItems() throws IOException {
    Path object = copy(DESIGNER_CATALOG);
    Path data = object.resolveSibling("ВидыКонтактнойИнформации").resolve("Ext").resolve("Predefined.xml");
    var folder = new PredefinedData.Item(FOLDER, "", "Группа", "", "Группа", true);
    var item = new PredefinedData.Item(ITEM, FOLDER, "Строка", "0001", "А & <Б> 😀", false);

    save(object, List.of(folder, item));
    var initial = PredefinedData.read(object);
    assertEquals(List.of(folder, item), initial.items());
    String original = Files.readString(data);
    assertTrue(original.startsWith("\uFEFF<?xml"));
    assertTrue(original.contains("\r\n"));
    save(object, List.of(folder, item));
    assertEquals(original, Files.readString(data));

    var moved = new PredefinedData.Item(ITEM, "", "Строка", "0001", "А & <Б> 😀", false);
    save(object, List.of(folder, moved));
    assertEquals(List.of(folder, moved), PredefinedData.read(object).items());
    assertFalse(Files.readString(data).contains("<ChildItems>"));
    assertThrows(IllegalArgumentException.class,
      () -> PredefinedData.write(object, VERSION, new PredefinedData.Change(initial.generation(), initial.items())));

    save(object, List.of());
    assertFalse(Files.exists(data));
    assertTrue(PredefinedData.read(object).items().isEmpty());
  }

  @Test
  void edtKeepsAccountDetailsAndObjectProperties() throws IOException {
    Path object = copy(EDT_CHART);
    String source = Files.readString(object);
    var original = PredefinedData.read(object).items();
    var account = original.stream().filter(row -> row.name().equals("НДСПоПриобретеннымМПЗ")).findFirst().orElseThrow();
    assertFalse(account.parentId().isEmpty());
    var edited = new PredefinedData.Item(account.id(), account.parentId(), account.name(), account.code(),
      "НДС по МПЗ", account.folder(), account.account(), null);
    List<PredefinedData.Item> items = original.stream().map(row -> row == account ? edited : row).toList();
    save(object, items);
    assertEquals(items, PredefinedData.read(object).items());
    assertEquals(source.replace("<description>" + account.description() + "</description>",
      "<description>НДС по МПЗ</description>"), Files.readString(object));

    var moved = new PredefinedData.Item(account.id(), "", edited.name(), edited.code(), edited.description(), edited.folder(),
      edited.account(), null);
    save(object, items.stream().map(row -> row == edited ? moved : row).toList());
    assertTrue(PredefinedData.read(object).items().contains(moved));
    var node = XmlTextRegions.parse(Files.readString(object)).child("predefined").children("items").stream()
      .filter(item -> account.id().equals(item.id)).findFirst().orElseThrow();
    assertEquals("19.03", node.value("order"));
    assertEquals("ChartOfCharacteristicTypes._ДемоВидыСубконто.Контрагенты",
      node.child("extDimensionTypes").value("characteristicType"));

    save(object, List.of());
    assertFalse(Files.readString(object).contains("<predefined>"));
    var fresh = new PredefinedData.Item(moved.id(), "", moved.name(), moved.code(), moved.description(), moved.folder());
    save(object, List.of(fresh));
    assertEquals(moved.id(), PredefinedData.read(object).items().getFirst().id());
  }

  @Test
  void rejectsDuplicateNamesAndCyclesBeforeWriting() throws IOException {
    Path object = copy(DESIGNER_CATALOG);
    var folder = new PredefinedData.Item(FOLDER, "", "Группа", "", "", true);
    var duplicate = new PredefinedData.Item(ITEM, "", "группа", "", "", true);
    assertThrows(IllegalArgumentException.class, () -> save(object, List.of(folder, duplicate)));
    var parent = new PredefinedData.Item(FOLDER, ITEM, "Группа", "", "", true);
    var child = new PredefinedData.Item(ITEM, FOLDER, "Подгруппа", "", "", true);
    assertThrows(IllegalArgumentException.class, () -> save(object, List.of(parent, child)));
    assertTrue(PredefinedData.read(object).items().isEmpty());
  }

  private void save(Path object, List<PredefinedData.Item> items) throws IOException {
    PredefinedData.write(object, VERSION, new PredefinedData.Change(PredefinedData.read(object).generation(), items));
  }

  private Path copy(Path fixture) throws IOException {
    return Files.copy(fixture, temp.resolve(fixture.getFileName()));
  }
}
