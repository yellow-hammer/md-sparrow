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
import io.github.yellowhammer.edt.EdtChildMutations;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectMutations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetadataReferenceGuardTest {

  private static final SchemaVersion VERSION = SchemaVersion.V2_20;
  private static final Path CF = Ssl31SubmodulePaths.configurationXml().getParent();

  @TempDir
  Path root;

  @Test
  void onlyFourthSubscriptionShortensTheList() throws Exception {
    var subscriptions = new LinkedHashMap<String, Set<Path>>();
    try (var files = Files.newDirectoryStream(CF.resolve("EventSubscriptions"), "*.xml")) {
      for (Path xml : files) {
        var source = XmlGraphReader.parse(xml).getDocumentElement();
        for (var item : XmlGraphReader.descendantsLocal(source, "Type")) {
          MetadataRefParser.normalizeTypeRef(item.getTextContent())
            .filter(key -> key.startsWith("Catalog."))
            .ifPresent(key -> subscriptions.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(xml));
        }
      }
    }
    var entry = subscriptions.entrySet().stream().filter(e -> e.getValue().size() >= 4).findFirst().orElseThrow();
    configuration(false);
    Path catalog = copy(false, "Catalogs", entry.getKey().substring("Catalog.".length()));
    var names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    for (Path xml : entry.getValue().stream().limit(4).toList()) {
      copyFile(xml, CF);
      names.add("EventSubscription." + CfLayout.objectDirectory(xml).getFileName());
      String shown = String.join(", ", names.stream().limit(3).toList());
      String ending = names.size() == 4 ? " и другие." : ".";
      assertThatThrownBy(() -> MetadataReferenceGuard.ensureUnused(catalog, null))
        .isInstanceOf(IllegalArgumentException.class).hasMessageEndingWith(shown + ending);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void invalidAttributeAndTakenNameInAnotherCaseAreRejectedBeforeWriting(boolean edt) throws Exception {
    Path configuration = configuration(edt);
    var names = ConfigurationChildObjectLister.listNames(Ssl31SubmodulePaths.configurationXml(), VERSION, "Catalog");
    String name = names.getFirst();
    String taken = names.stream().filter(n -> !name.equals(n) && !n.equals(n.toUpperCase(java.util.Locale.ROOT)))
      .findFirst().orElseThrow().toUpperCase(java.util.Locale.ROOT);
    Path catalog = copy(edt, "Catalogs", name);
    byte[] before = Files.readAllBytes(catalog);
    byte[] original = Files.readAllBytes(configuration);
    // У занятого имени есть запись в конфигурации, но нет файла. Регистр файловой системы не влияет.
    assertThatThrownBy(() -> {
      if (edt) {
        EdtObjectMutations.duplicate(configuration, catalog, "Catalog", name, taken);
      } else {
        CfMdObjectMutations.duplicate(configuration, catalog, "Catalog", name, taken);
      }
    }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(taken);
    assertThatThrownBy(() -> {
      if (edt) {
        EdtObjectMutations.rename(configuration, catalog, "Catalog", name, taken);
      } else {
        CfMdObjectMutations.rename(configuration, catalog, "Catalog", name, taken);
      }
    }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(taken);
    for (String invalid : java.util.List.of(name + " " + name, "1" + name, name + "." + name, name + "-" + name)) {
      assertThatThrownBy(() -> {
        if (edt) {
          EdtChildMutations.add(catalog, EdtModel.bundled(), "attributes", invalid);
        } else {
          MdObjectChildMutations.addAttribute(catalog, VERSION, invalid);
        }
      }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(invalid);
    }
    assertThat(Files.readAllBytes(configuration)).isEqualTo(original);
    assertThat(Files.readAllBytes(catalog)).isEqualTo(before);
    assertThat(root.resolve("Catalogs").resolve(edt ? taken : taken + ".xml")).doesNotExist();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void criterionProtectsDocumentAndItsAttribute(boolean edt) throws Exception {
    var ref = find("FilterCriteria", "Item", "Document", "Attribute");
    Path configuration = configuration(edt);
    Path document = copy(edt, "Documents", ref.object());
    Path criterion = copy(edt, "FilterCriteria", ref.source());
    byte[] before = Files.readAllBytes(document);
    byte[] original = Files.readAllBytes(configuration);
    byte[] other = Files.readAllBytes(criterion);
    String dependent = "FilterCriterion." + ref.source();
    String next = ref.object() + "2";

    assertThatThrownBy(() -> {
      if (edt) {
        EdtObjectMutations.rename(configuration, document, "Document", ref.object(), next);
      } else {
        CfMdObjectMutations.rename(configuration, document, "Document", ref.object(), next);
      }
    }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(dependent);
    assertThatThrownBy(() -> {
      if (edt) {
        EdtObjectMutations.delete(configuration, document, "Document", ref.object());
      } else {
        CfMdObjectMutations.delete(configuration, document, "Document", ref.object());
      }
    }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(dependent);
    assertThatThrownBy(() -> {
      if (edt) {
        EdtChildMutations.rename(document, null, null, "attributes", ref.child(), ref.child() + "2");
      } else {
        MdObjectChildMutations.renameAttribute(document, VERSION, ref.child(), ref.child() + "2");
      }
    }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(dependent);
    assertThatThrownBy(() -> {
      if (edt) {
        EdtChildMutations.delete(document, null, null, "attributes", ref.child());
      } else {
        MdObjectChildMutations.deleteAttribute(document, VERSION, ref.child());
      }
    }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(dependent);
    assertThat(Files.readAllBytes(configuration)).isEqualTo(original);
    assertThat(Files.readAllBytes(document)).isEqualTo(before);
    assertThat(Files.readAllBytes(criterion)).isEqualTo(other);
    assertThat(root.resolve("Documents").resolve(edt ? next : next + ".xml")).doesNotExist();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void taskProtectsAddressingDimension(boolean edt) throws Exception {
    var ref = find("Tasks", "AddressingDimension", "InformationRegister", "Dimension");
    configuration(edt);
    Path register = copy(edt, "InformationRegisters", ref.object());
    copy(edt, "Tasks", ref.source());
    byte[] original = Files.readAllBytes(register);
    assertThatThrownBy(() -> {
      if (edt) {
        EdtChildMutations.delete(register, null, null, "dimensions", ref.child());
      } else {
        MdObjectChildMutations.deleteDimension(register, VERSION, ref.child());
      }
    }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Task." + ref.source());
    assertThat(Files.readAllBytes(register)).isEqualTo(original);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void recalculationProtectsItsOwnRegisterDimension(boolean edt) throws Exception {
    var ref = find("CalculationRegisters", "RegisterDimension", "CalculationRegister", "Dimension");
    configuration(edt);
    Path register = copy(edt, "CalculationRegisters", ref.object());
    if (!edt) {
      copyFile(ref.file(), CF);
    }
    byte[] original = Files.readAllBytes(register);
    assertThatThrownBy(() -> {
      if (edt) {
        EdtChildMutations.rename(register, null, null, "dimensions", ref.child(), ref.child() + "2");
      } else {
        MdObjectChildMutations.renameDimension(register, VERSION, ref.child(), ref.child() + "2");
      }
    }).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("CalculationRegister." + ref.object());
    assertThat(Files.readAllBytes(register)).isEqualTo(original);
  }

  private record Reference(Path file, String source, String object, String child) {
  }

  private static Reference find(String directory, String local, String type, String kind) throws IOException {
    try (var files = Files.walk(CF.resolve(directory))) {
      for (Path xml : files.filter(p -> p.toString().endsWith(".xml")).toList()) {
        var root = XmlGraphReader.parse(xml).getDocumentElement();
        for (var item : XmlGraphReader.descendantsLocal(root, local)) {
          String[] parts = item.getTextContent().trim().split("\\.");
          if (parts.length == 4 && type.equals(parts[0]) && kind.equals(parts[2])) {
            return new Reference(xml, CfLayout.objectDirectory(xml).getFileName().toString(), parts[1], parts[3]);
          }
        }
      }
    }
    throw new AssertionError(directory);
  }

  private Path configuration(boolean edt) throws IOException {
    Path source = edt ? edtSource() : CF;
    return copyFile(source.resolve(edt ? EdtLayout.CONFIGURATION_MDO : CfLayout.CONFIGURATION_XML), source);
  }

  private static Path edtSource() {
    return Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src");
  }

  private Path copy(boolean edt, String directory, String name) throws IOException {
    Path source = edt ? edtSource() : CF;
    Path file = source.resolve(directory).resolve(edt ? name + "/" + name + ".mdo" : name + ".xml");
    return copyFile(file, source);
  }

  private Path copyFile(Path file, Path source) throws IOException {
    Path target = root.resolve(source.relativize(file));
    Files.createDirectories(target.getParent());
    return Files.copy(file, target);
  }
}
