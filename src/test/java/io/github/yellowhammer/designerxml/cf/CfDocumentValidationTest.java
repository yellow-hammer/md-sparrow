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

import io.github.yellowhammer.designerxml.SamplesSubmodulePaths;
import io.github.yellowhammer.designerxml.SchemaVersion;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class CfDocumentValidationTest {

  private static final Path CHILD_NODES = Path.of("src", "test", "resources", "cf-child-nodes");

  @TempDir
  Path workspace;

  @Test
  void вЖурналеНетДокументаИлиЕгоРеквизита() throws IOException {
    Path cf = SamplesSubmodulePaths.copy(CHILD_NODES, workspace.resolve("cf"));
    Path journal = cf.resolve("DocumentJournals/Журнал1.xml");
    String xml = Files.readString(journal);
    assertThat(CfDumpValidation.validate(cf)).isEmpty();

    String field = value(journal, "References");
    String document = value(journal, "RegisteredDocuments");
    for (String invalid : List.of("", field + "Удалён", lowerName(field), field.substring(0, field.lastIndexOf('.') + 1))) {
      Files.writeString(journal, xml.replace(field, invalid));
      assertThat(CfDumpValidation.validate(cf)).singleElement().satisfies(finding -> {
        assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_DANGLING_REFERENCE);
        assertThat(finding.path()).isEqualTo("DocumentJournals/Журнал1.xml");
        assertThat(finding.message()).contains("Колонка1", invalid);
      });
    }
    for (String invalid : List.of(document + "Удалён", lowerName(document))) {
      Files.writeString(journal, xml.replace(document, invalid));
      assertThat(CfDumpValidation.validate(cf)).singleElement().satisfies(finding -> {
        assertThat(finding.kind()).isEqualTo(CfDumpValidation.KIND_DANGLING_REFERENCE);
        assertThat(finding.message()).contains(invalid).doesNotContain("Attribute");
      });
    }
  }

  @Test
  void графаМожетСсылатьсяНаОбщийРеквизит() throws Exception {
    Path cf = SamplesSubmodulePaths.copy(CHILD_NODES, workspace.resolve("cf"));
    Path journal = cf.resolve("DocumentJournals/Журнал1.xml");
    String name = MdObjectAdd.addWithNextAvailableName(cf.resolve(CfLayout.CONFIGURATION_XML),
      SchemaVersion.V2_20, MdObjectAddType.COMMON_ATTRIBUTE, null, false);
    String reference = MdObjectAddType.COMMON_ATTRIBUTE.configurationXmlTag() + "." + name;
    String xml = Files.readString(journal).replace(value(journal, "References"), reference);
    Files.writeString(journal, xml);
    assertThat(CfDumpValidation.validate(cf)).isEmpty();

    Files.writeString(journal, xml.replace(reference, lowerName(reference)));
    assertThat(CfDumpValidation.validate(cf)).extracting(CfDumpFinding::kind)
      .containsExactly(CfDumpValidation.KIND_DANGLING_REFERENCE);
  }

  private static String lowerName(String reference) {
    int start = reference.lastIndexOf('.') + 1;
    return reference.substring(0, start) + reference.substring(start).toLowerCase(Locale.ROOT);
  }

  @Test
  void подчинённомуРегиструНуженДокументСДвижениями() throws IOException {
    Path cf = SamplesSubmodulePaths.copy(CHILD_NODES, workspace.resolve("cf"));
    Path register = cf.resolve("InformationRegisters/РегистрСведений1.xml");
    Files.writeString(register, Files.readString(register).replace("Independent", "RecorderSubordinate"));
    assertThat(CfDumpValidation.validate(cf)).extracting(CfDumpFinding::kind)
      .containsExactly(CfDumpValidation.KIND_MISSING_RECORDER);

    Path document = cf.resolve("Documents/Документ1.xml");
    String target = "InformationRegister." + value(register, "Name");
    String xml = Files.readString(document).replace(value(document, "RegisterRecords"), target);
    Files.writeString(document, xml.replace(target, lowerName(target)));
    assertThat(CfDumpValidation.validate(cf)).extracting(CfDumpFinding::kind)
      .containsExactly(CfDumpValidation.KIND_MISSING_RECORDER);

    Files.writeString(document, xml);
    assertThat(CfDumpValidation.validate(cf)).isEmpty();

    Files.writeString(document, xml.substring(0, xml.lastIndexOf('<')));
    assertThat(CfDumpValidation.validate(cf)).extracting(CfDumpFinding::kind)
      .containsExactly(CfDumpValidation.KIND_INVALID_XML);
  }

  private static String value(Path file, String tag) throws IOException {
    var root = XmlGraphReader.parse(file).getDocumentElement();
    return XmlGraphReader.text(XmlGraphReader.descendantsLocal(root, tag).getFirst());
  }

  @ParameterizedTest
  @EnumSource(SchemaVersion.class)
  void вЗаготовкахНеХватаетДокументовИПолей(SchemaVersion version) throws IOException {
    assertThat(CfDumpValidation.validate(SamplesSubmodulePaths.bareObjects(version)))
      .extracting(CfDumpFinding::kind)
      .containsExactlyInAnyOrder("empty-journal", "empty-register", "missing-resource", "missing-recorder");
  }

  @Test
  void приПотереДокументаСписокРегистраторовНеизвестен() throws IOException {
    Path cf = SamplesSubmodulePaths.copy(SamplesSubmodulePaths.bareObjects(SchemaVersion.V2_20), workspace.resolve("cf"));
    Files.delete(cf.resolve("Documents/Документ1.xml"));

    assertThat(CfDumpValidation.validate(cf)).extracting(CfDumpFinding::kind)
      .contains(CfDumpValidation.KIND_MISSING_FILE)
      .doesNotContain("missing-recorder");
  }
}
