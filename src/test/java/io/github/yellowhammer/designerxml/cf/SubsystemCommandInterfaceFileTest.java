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

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.Ssl31SubmodulePaths;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

class SubsystemCommandInterfaceFileTest {

  @TempDir Path tempDir;

  private static List<SubsystemCommandInterfaceFile.DefaultCommand> commandsFor(Path file) throws Exception {
    boolean edt = EdtLayout.isObjectFile(file);
    var refs = edt ? EdtObjectProperties.readDto(file, EdtModel.bundled()).contentRefs
      : MdObjectPropertiesEdit.readDto(file, SchemaVersion.V2_20).contentRefs;
    return SubsystemCommandInterfaceFile.defaultsForContent(file, edt ? null : SchemaVersion.V2_20, refs);
  }

  @Test
  void contentCommandsRespectObjectFlagsOnlyInProject() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot()
      .resolve("src/cf/Subsystems/_ДемоИнтегрируемыеПодсистемыПродолжение/Subsystems/_ДемоПечать.xml");
    Path detached = Files.copy(source, tempDir.resolve(source.getFileName()));
    var refs = MdObjectPropertiesEdit.readDto(source, SchemaVersion.V2_20).contentRefs;

    assertThat(SubsystemCommandInterfaceFile.contentCommands(source, refs)).containsExactly(
      "InformationRegister.ПользовательскиеМакетыПечати.StandardCommand.OpenList",
      "CommonCommand.МакетыФайловВыгрузки");
    assertThat(SubsystemCommandInterfaceFile.contentCommands(detached, refs)).containsExactly(
      "DataProcessor._ДемоПечатнаяФорма.StandardCommand.Open",
      "InformationRegister.ПользовательскиеМакетыПечати.StandardCommand.OpenList",
      "CommonCommand.МакетыФайловВыгрузки");
  }

  @Test
  void groupsAndCreationMatchDesignerInBothFormats() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Subsystems/_ДемоАнкетирование.xml");
    Path edt = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src",
      "Subsystems", "_ДемоАнкетирование", "_ДемоАнкетирование.mdo");
    for (Path file : List.of(source, edt)) {
      var commands = commandsFor(file);
      assertThat(SubsystemCommandInterfaceFile.allowedCommands(file, commands, List.of())).hasSize(18);
      assertThat(SubsystemCommandInterfaceFile.allowedCommands(file, commands, List.of("Role.ПолныеПрава")))
        .hasSize(16).noneMatch(command -> command.startsWith("Enum."));
      assertThat(SubsystemCommandInterfaceFile.allowedCommands(file, commands, List.of("Role.Подсистема_ДемоАнкетирование")))
        .doesNotContain("Document.Анкета.StandardCommand.Create");
      assertThat(commands).hasSize(18).anyMatch(c -> "Document.НазначениеОпросов.StandardCommand.Create".equals(c.command())
        && "Проведение опроса".equals(c.presentation()));
      assertThat(commands).filteredOn(c -> "ActionsPanelCreate".equals(c.group())).hasSize(9)
        .allMatch(c -> !c.common()).extracting(c -> c.command())
        .contains("Document.Анкета.StandardCommand.Create",
          "Catalog.ВопросыШаблонаАнкеты.StandardCommand.CreateFolder",
          "Catalog.ШаблоныАнкет.StandardCommand.CreateFolder",
          "ChartOfCharacteristicTypes.ВопросыДляАнкетирования.StandardCommand.CreateFolder")
        .doesNotContain("Catalog.ВариантыОтветовАнкет.StandardCommand.CreateFolder");
      assertThat(commands).anyMatch(c -> "CommonCommand._ДемоПанельОтчетовАнкетирование".equals(c.command())
        && c.common() && "NavigationPanelOrdinary".equals(c.group()));
    }
  }

  @Test
  void commonCommandNamedCreateRequiresView() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Subsystems/_ДемоАнкетирование.xml");
    Path edt = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src",
      "Subsystems", "_ДемоАнкетирование", "_ДемоАнкетирование.mdo");
    for (Path file : List.of(source, edt)) {
      var commands = commandsFor(file);
      var common = commands.stream().filter(c -> c.command().startsWith("CommonCommand.")).findFirst().orElseThrow();
      var creation = commands.stream().filter(c -> "ActionsPanelCreate".equals(c.group()))
        .map(c -> c.command().substring(c.command().lastIndexOf('.') + 1)).distinct().toList();
      assertThat(creation).containsExactlyInAnyOrder("Create", "CreateFolder");
      for (String name : creation) {
        String renamed = common.command().substring(0, common.command().lastIndexOf('.') + 1) + name;
        var command = new SubsystemCommandInterfaceFile.DefaultCommand(renamed, common.group(),
          common.common(), common.presentation());
        assertThat(SubsystemCommandInterfaceFile.allowedCommands(file, List.of(command), List.of("Role.ПолныеПрава")))
          .containsExactly(renamed);
      }
    }
  }

  @Test
  void extensionCommandUsesItsOwnViewPermission() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot().resolve("src/cfe/_ДемоРасширение/Subsystems/_ДемоРасширение.xml");
    Path edt = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31._ДемоРасширение", "src",
      "Subsystems", "_ДемоРасширение", "_ДемоРасширение.mdo");
    for (Path file : List.of(source, edt)) {
      var commands = commandsFor(file);
      var report = commands.stream().filter(row -> row.command().contains(".Command.")).findFirst().orElseThrow();
      assertThat(SubsystemCommandInterfaceFile.allowedCommands(file, commands, List.of("Role._ДемоПолныеПрава")))
        .contains(report.command());
      assertThat(SubsystemCommandInterfaceFile.allowedCommands(file, commands, List.of("Role._ДемоБазовыеПрава")))
        .doesNotContain(report.command());
    }
  }

  @Test
  void viewingOwnerDoesNotGrantAccessToItsCommand() throws Exception {
    String section = "_ДемоБизнесПроцессыИЗадачи/Subsystems/НастройкаРолевойАдресации";
    Path source = Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Subsystems/" + section + ".xml");
    Path edt = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src",
      "Subsystems", section, "НастройкаРолевойАдресации.mdo");
    for (Path file : List.of(source, edt)) {
      var commands = commandsFor(file);
      String standalone = "InformationRegister.ИсполнителиЗадач.Command.РолиИИсполнителиЗадач";
      assertThat(commands).extracting(SubsystemCommandInterfaceFile.DefaultCommand::command)
        .contains(standalone).doesNotContain("InformationRegister.ИсполнителиЗадач.Command.ИсполнителиРоли");
      assertThat(SubsystemCommandInterfaceFile.allowedCommands(file, commands,
        List.of("Role._ДемоДобавлениеИзменениеЗаданийСРолевойАдресацией"))).doesNotContain(standalone);
      assertThat(SubsystemCommandInterfaceFile.allowedCommands(file, commands,
        List.of("Role.ДобавлениеИзменениеРолейИсполнителей"))).contains(standalone);
    }
  }

  @Test
  void readsVisibilityAndPlacement() throws Exception {
    SubsystemCommandInterfaceFile.Dto dto = SubsystemCommandInterfaceFile.read(
      Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Subsystems/_ДемоАнкетирование.xml"));
    assertThat(dto.visibility)
      .anyMatch(entry -> "Document.Анкета.StandardCommand.OpenList".equals(entry.command)
        && "false".equals(entry.value));
    assertThat(dto.placement).isNotEmpty();
  }

  @Test
  void writeVisibilityKeepsOtherSections() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot()
      .resolve("src/cf/Subsystems/_ДемоАнкетирование/Ext/CommandInterface.xml");
    Path subsystemXml = tempDir.resolve("Подсистема.xml");
    Files.writeString(subsystemXml, "<x/>");
    Path target = SubsystemCommandInterfaceFile.interfacePath(subsystemXml);
    Files.createDirectories(target.getParent());
    Files.copy(source, target);

    SubsystemCommandInterfaceFile.Dto before = SubsystemCommandInterfaceFile.read(subsystemXml);
    before.visibility.get(0).value = "true";
    SubsystemCommandInterfaceFile.writeVisibility(subsystemXml, SchemaVersion.V2_20, before.visibility);

    SubsystemCommandInterfaceFile.Dto after = SubsystemCommandInterfaceFile.read(subsystemXml);
    assertThat(after.visibility.get(0).value).isEqualTo("true");
    assertThat(after.visibility).hasSameSizeAs(before.visibility);
    assertThat(after.placement).hasSameSizeAs(before.placement);
    assertThat(Files.readString(target)).contains("<CommandsPlacement>");
  }

  @Test
  void writePlacementChangesGroupAndKeepsSections() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot()
      .resolve("src/cf/Subsystems/_ДемоАнкетирование/Ext/CommandInterface.xml");
    Path subsystemXml = tempDir.resolve("Подсистема.xml");
    Files.writeString(subsystemXml, "<x/>");
    Path target = SubsystemCommandInterfaceFile.interfacePath(subsystemXml);
    Files.createDirectories(target.getParent());
    Files.copy(source, target);

    SubsystemCommandInterfaceFile.Dto before = SubsystemCommandInterfaceFile.read(subsystemXml);
    before.placement.get(0).value = "NavigationPanelImportant";
    SubsystemCommandInterfaceFile.writePlacement(subsystemXml, SchemaVersion.V2_20, before.placement);

    SubsystemCommandInterfaceFile.Dto after = SubsystemCommandInterfaceFile.read(subsystemXml);
    assertThat(after.placement.get(0).value).isEqualTo("NavigationPanelImportant");
    assertThat(after.placement).hasSameSizeAs(before.placement);
    assertThat(after.visibility).hasSameSizeAs(before.visibility);
    assertThat(after.order).hasSameSizeAs(before.order);
  }

  @Test
  void writeOrderReordersCommandsInsideSection() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot()
      .resolve("src/cf/Subsystems/_ДемоАнкетирование/Ext/CommandInterface.xml");
    Path subsystemXml = tempDir.resolve("Подсистема.xml");
    Files.writeString(subsystemXml, "<x/>");
    Path target = SubsystemCommandInterfaceFile.interfacePath(subsystemXml);
    Files.createDirectories(target.getParent());
    Files.copy(source, target);

    SubsystemCommandInterfaceFile.Dto before = SubsystemCommandInterfaceFile.read(subsystemXml);
    java.util.List<SubsystemCommandInterfaceFile.CommandEntry> reversed = new java.util.ArrayList<>(before.order);
    java.util.Collections.reverse(reversed);
    SubsystemCommandInterfaceFile.writeOrder(subsystemXml, SchemaVersion.V2_20, reversed);

    SubsystemCommandInterfaceFile.Dto after = SubsystemCommandInterfaceFile.read(subsystemXml);
    assertThat(after.order.get(0).command).isEqualTo(before.order.get(before.order.size() - 1).command);
    assertThat(after.subsystemsOrder).isEqualTo(before.subsystemsOrder);
  }

  @Test
  void writeSubsystemsAndGroupsOrderKeepsOtherSections() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot()
      .resolve("src/cf/Subsystems/_ДемоАнкетирование/Ext/CommandInterface.xml");
    Path subsystemXml = tempDir.resolve("Подсистема.xml");
    Files.writeString(subsystemXml, "<x/>");
    Path target = SubsystemCommandInterfaceFile.interfacePath(subsystemXml);
    Files.createDirectories(target.getParent());
    Files.copy(source, target);

    SubsystemCommandInterfaceFile.Dto before = SubsystemCommandInterfaceFile.read(subsystemXml);
    java.util.List<String> subsystems = new java.util.ArrayList<>(before.subsystemsOrder);
    java.util.Collections.reverse(subsystems);
    SubsystemCommandInterfaceFile.writeSubsystemsOrder(subsystemXml, SchemaVersion.V2_20, subsystems);
    SubsystemCommandInterfaceFile.writeGroupsOrder(subsystemXml, SchemaVersion.V2_20, before.groupsOrder);

    SubsystemCommandInterfaceFile.Dto after = SubsystemCommandInterfaceFile.read(subsystemXml);
    assertThat(after.subsystemsOrder).isEqualTo(subsystems);
    assertThat(after.groupsOrder).isEqualTo(before.groupsOrder);
    assertThat(after.visibility).hasSameSizeAs(before.visibility);
    assertThat(after.placement).hasSameSizeAs(before.placement);
  }

  /** Исключения видимости по ролям из формы ssl31: у формы и командного интерфейса один тип значения. */
  static java.util.List<SubsystemCommandInterfaceFile.RoleValue> formRoleVisibility() throws Exception {
    String form = Files.readString(Ssl31SubmodulePaths.projectRoot()
      .resolve("src/cf/Documents/_ДемоПоступлениеТоваров/Forms/ФормаДокумента/Ext/Form.xml"));
    java.util.regex.Matcher block = java.util.regex.Pattern.compile(
      "<Visible>\\s*<xr:Common>false</xr:Common>(.*?)</Visible>", java.util.regex.Pattern.DOTALL).matcher(form);
    assertThat(block.find()).isTrue();
    java.util.regex.Matcher value = java.util.regex.Pattern.compile(
      "<xr:Value name=\"([^\"]+)\">([^<]+)</xr:Value>").matcher(block.group(1));
    java.util.List<SubsystemCommandInterfaceFile.RoleValue> out = new java.util.ArrayList<>();
    while (value.find()) {
      out.add(new SubsystemCommandInterfaceFile.RoleValue(value.group(1), value.group(2)));
    }
    assertThat(out).extracting(role -> role.value).contains("true", "false");
    return out;
  }

  @Test
  void writeVisibilityKeepsRoleExceptions() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot()
      .resolve("src/cf/Subsystems/_ДемоАнкетирование/Ext/CommandInterface.xml");
    Path subsystemXml = tempDir.resolve("Подсистема.xml");
    Files.writeString(subsystemXml, "<x/>");
    Path target = SubsystemCommandInterfaceFile.interfacePath(subsystemXml);
    Files.createDirectories(target.getParent());
    Files.copy(source, target);
    java.util.List<SubsystemCommandInterfaceFile.RoleValue> roles = formRoleVisibility();

    SubsystemCommandInterfaceFile.Dto before = SubsystemCommandInterfaceFile.read(subsystemXml);
    before.visibility.get(0).roles = roles;
    SubsystemCommandInterfaceFile.writeVisibility(subsystemXml, SchemaVersion.V2_20, before.visibility);

    SubsystemCommandInterfaceFile.Dto after = SubsystemCommandInterfaceFile.read(subsystemXml);
    assertThat(after.visibility.get(0).roles).usingRecursiveFieldByFieldElementComparator().isEqualTo(roles);
    // Повторная запись прочитанного не теряет исключений
    SubsystemCommandInterfaceFile.writeVisibility(subsystemXml, SchemaVersion.V2_20, after.visibility);
    assertThat(SubsystemCommandInterfaceFile.read(subsystemXml).visibility.get(0).roles)
      .usingRecursiveFieldByFieldElementComparator().isEqualTo(roles);
    assertThat(after.visibility.subList(1, after.visibility.size())).allSatisfy(entry -> assertThat(entry.roles).isEmpty());
  }

  private Path copySubsystem() throws Exception {
    Path source = Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Subsystems/_ДемоАнкетирование.xml");
    Path owner = Files.copy(source, tempDir.resolve(source.getFileName()));
    Path file = SubsystemCommandInterfaceFile.interfacePath(owner);
    Files.createDirectories(file.getParent());
    Files.copy(SubsystemCommandInterfaceFile.interfacePath(source), file);
    return owner;
  }

  @Test
  void compactInterfaceKeepsAdjacentSections() throws Exception {
    Path owner = copySubsystem();
    Path file = SubsystemCommandInterfaceFile.interfacePath(owner);
    String compact = Files.readString(file).replaceAll(">\\s+<", "><");
    Files.writeString(file, compact);
    var before = SubsystemCommandInterfaceFile.read(owner);
    assertThat(before.visibility).isNotEmpty();
    assertThat(before.placement).isNotEmpty();
    var timestamp = java.nio.file.attribute.FileTime.fromMillis(1500000000000L);
    Files.setLastModifiedTime(file, timestamp);
    SubsystemCommandInterfaceFile.writeVisibility(owner, SchemaVersion.V2_20, before.visibility);
    assertThat(Files.getLastModifiedTime(file)).isEqualTo(timestamp);
    assertThat(Files.readString(file)).isEqualTo(compact);

    var visibility = XmlTextRegions.parse(compact).child("CommandsVisibility");
    SubsystemCommandInterfaceFile.writeVisibility(owner, SchemaVersion.V2_20, List.of());
    assertThat(Files.readString(file)).isEqualTo(compact.substring(0, visibility.start) + compact.substring(visibility.end));
    SubsystemCommandInterfaceFile.writeVisibility(owner, SchemaVersion.V2_20, before.visibility);
    assertThat(SubsystemCommandInterfaceFile.read(owner)).usingRecursiveComparison().isEqualTo(before);
  }

  @Test
  void resetDoesNotLeaveEmptyInterface() throws Exception {
    Path owner = copySubsystem();
    Path file = SubsystemCommandInterfaceFile.interfacePath(owner);
    var visibility = SubsystemCommandInterfaceFile.read(owner).visibility;
    Files.delete(file);
    SubsystemCommandInterfaceFile.writeVisibility(owner, SchemaVersion.V2_20, List.of());
    assertThat(file).doesNotExist();

    SubsystemCommandInterfaceFile.writeVisibility(owner, SchemaVersion.V2_20, visibility);
    String xml = Files.readString(file);
    var root = XmlTextRegions.parse(xml);
    Files.writeString(file, xml.substring(0, root.openEnd - 1) + "/>" + xml.substring(root.end));
    SubsystemCommandInterfaceFile.writeVisibility(owner, SchemaVersion.V2_20, visibility);
    assertThat(Files.readString(file)).isEqualTo(xml);
    SubsystemCommandInterfaceFile.writeVisibility(owner, SchemaVersion.V2_20, List.of());
    assertThat(file).doesNotExist();
  }

  @Test
  void writeCreatesFileWhenMissing() throws Exception {
    Path subsystemXml = tempDir.resolve("Новая.xml");
    Files.writeString(subsystemXml, "<x/>");
    SubsystemCommandInterfaceFile.writeVisibility(
      subsystemXml,
      SchemaVersion.V2_20,
      java.util.List.of(new SubsystemCommandInterfaceFile.CommandEntry("Catalog.Товары.StandardCommand.OpenList", "true")));
    SubsystemCommandInterfaceFile.Dto dto = SubsystemCommandInterfaceFile.read(subsystemXml);
    assertThat(dto.visibility).hasSize(1);
  }
}
