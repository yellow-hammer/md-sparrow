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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.yellowhammer.designerxml.cf.CommandInterfaceSections;
import io.github.yellowhammer.designerxml.cf.SubsystemCommandInterfaceFile;
import io.github.yellowhammer.edt.EdtObjectReader.EdtNode;

/**
 * Командный интерфейс подсистемы 1С:EDT.
 *
 * Лежит своим файлом рядом с описанием подсистемы: {@code CommandInterface.cmi}
 * вместо {@code Ext/CommandInterface.xml}. Разметка другая - команды собраны во
 * фрагменты по группам размещения, а скрытая команда записана пустым элементом
 * видимости, - но контракт для панели общий.
 */
public final class EdtSubsystemCommandInterface {

  /** Отступ уровня в файлах EDT. */
  private static final String INDENT = "  ";

  private EdtSubsystemCommandInterface() {
  }

  /**
   * Файл командного интерфейса рядом с описанием подсистемы.
   *
   * @param subsystemMdo описание подсистемы
   * @return файл командного интерфейса, даже если его ещё нет
   */
  public static Path interfacePath(Path subsystemMdo) {
    return subsystemMdo.toAbsolutePath().normalize().getParent().resolve("CommandInterface.cmi");
  }

  /**
   * Читает командный интерфейс.
   *
   * @param subsystemMdo описание подсистемы
   * @return секции интерфейса; пустые, если файла нет
   * @throws IOException если файл не читается
   */
  public static SubsystemCommandInterfaceFile.Dto read(Path subsystemMdo) throws IOException {
    return readFile(interfacePath(subsystemMdo));
  }

  /** Читает интерфейс раздела, включая главное окно конфигурации. */
  public static SubsystemCommandInterfaceFile.Dto readFile(Path file) throws IOException {
    return Files.isRegularFile(file) ? read(EdtObjectReader.read(file)) : new SubsystemCommandInterfaceFile.Dto();
  }

  private static SubsystemCommandInterfaceFile.Dto read(EdtNode root) {
    var dto = new SubsystemCommandInterfaceFile.Dto();
    for (EdtNode fragment : section(root, "commandsVisibility", "visibilityFragments")) {
      String command = fragment.property("command");
      if (!command.isEmpty()) {
        SubsystemCommandInterfaceFile.CommandEntry entry =
            new SubsystemCommandInterfaceFile.CommandEntry(command, visible(fragment));
        for (EdtNode visible : fragment.list("visible")) {
          for (EdtNode role : visible.list("for")) {
            entry.roles.add(new SubsystemCommandInterfaceFile.RoleValue(
                role.property("role"), "true".equals(role.property("value")) ? "true" : "false"));
          }
        }
        dto.visibility.add(entry);
      }
    }
    for (EdtNode fragment : section(root, "commandsPlacement", "placementFragments")) {
      String group = fragment.property("group");
      for (EdtNode command : fragment.list("commands")) {
        dto.placement.add(new SubsystemCommandInterfaceFile.CommandEntry(command.value(), group));
      }
    }
    for (EdtNode fragment : section(root, "commandsOrder", "orderFragments")) {
      String group = fragment.property("group");
      for (EdtNode command : fragment.list("commands")) {
        dto.order.add(new SubsystemCommandInterfaceFile.CommandEntry(command.value(), group));
      }
    }
    for (EdtNode order : root.list("subsystemsOrder")) {
      order.list("subsystems").forEach(item -> dto.subsystemsOrder.add(item.value()));
    }
    for (EdtNode order : root.list("groupsOrder")) {
      order.list("groups").forEach(item -> dto.groupsOrder.add(item.value()));
    }
    return dto;
  }

  /**
   * Сохраняет изменённые секции командного интерфейса.
   *
   * @param subsystemMdo описание подсистемы
   * @param dto секции интерфейса
   * @throws IOException если файл не пишется
   */
  public static void write(Path subsystemMdo, SubsystemCommandInterfaceFile.Dto dto) throws IOException {
    Path file = interfacePath(subsystemMdo);
    String xml = Files.isRegularFile(file) ? Files.readString(file) : emptyInterface(subsystemMdo);
    String eol = xml.contains("\r\n") ? "\r\n" : "\n";
    var before = read(EdtObjectReader.parse(xml));
    // При переносе из Конфигуратора GroupsOrder уже может совпадать с порядком групп,
    // который 1C:EDT восстанавливает из фрагментов commandsOrder при экспорте.
    if (!dto.groupsOrder.isEmpty() && !dto.groupsOrder.equals(before.groupsOrder)
        && !dto.groupsOrder.equals(dto.order.stream().map(entry -> entry.value).distinct().toList())) {
      throw new IllegalArgumentException("1C:EDT не поддерживает отдельный порядок групп. Измените порядок команд.");
    }
    var original = sections(before, eol);
    var edits = sections(dto, eol);
    edits.entrySet().removeIf(entry -> entry.getValue().equals(original.get(entry.getKey())));
    if (!before.groupsOrder.isEmpty() && !dto.groupsOrder.equals(before.groupsOrder)) {
      edits.put("groupsOrder", "");
    }
    CommandInterfaceSections.write(file, xml, edits);
  }

  private static Map<String, String> sections(SubsystemCommandInterfaceFile.Dto dto, String eol) {
    var sections = new LinkedHashMap<String, String>();
    sections.put("commandsVisibility", visibility(dto.visibility, eol));
    sections.put("commandsPlacement", grouped("commandsPlacement", "placementFragments", dto.placement, eol));
    sections.put("commandsOrder", grouped("commandsOrder", "orderFragments", dto.order, eol));
    sections.put("subsystemsOrder", subsystemsOrder(dto.subsystemsOrder, eol));
    return sections;
  }

  private static String emptyInterface(Path owner) throws IOException {
    String eol = Files.isRegularFile(owner) && Files.readString(owner).contains("\r\n") ? "\r\n" : "\n";
    return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + eol
        + "<cmi:CommandInterface xmlns:cmi=\"http://g5.1c.ru/v8/dt/cmi\">" + eol
        + "</cmi:CommandInterface>" + eol;
  }

  /**
   * Видимость команды по умолчанию: как у Common конфигуратора. EDT не пишет
   * значение false, поэтому скрытая команда - пустой элемент {@code <visible/>}.
   */
  private static String visible(EdtNode fragment) {
    List<EdtNode> visible = fragment.list("visible");
    return !visible.isEmpty() && "true".equals(visible.get(0).property("common")) ? "true" : "false";
  }

  /** Видимость команд: значение false EDT не пишет, от видимости остаётся пустой элемент. */
  private static String visibility(
      List<SubsystemCommandInterfaceFile.CommandEntry> entries,
      String eol) {
    if (entries.isEmpty()) {
      return "";
    }
    StringBuilder xml = new StringBuilder();
    xml.append(INDENT).append("<commandsVisibility>").append(eol);
    for (SubsystemCommandInterfaceFile.CommandEntry entry : entries) {
      xml.append(INDENT).append(INDENT).append("<visibilityFragments>").append(eol);
      xml.append(INDENT.repeat(3)).append("<command>").append(escape(entry.command)).append("</command>")
          .append(eol);
      appendVisible(xml, entry, eol);
      xml.append(INDENT).append(INDENT).append("</visibilityFragments>").append(eol);
    }
    xml.append(INDENT).append("</commandsVisibility>").append(eol);
    return xml.toString();
  }

  /** Видимость одной команды: общее значение и исключения по ролям. */
  private static void appendVisible(StringBuilder xml, SubsystemCommandInterfaceFile.CommandEntry entry, String eol) {
    List<SubsystemCommandInterfaceFile.RoleValue> roles = entry.roles == null ? List.of() : entry.roles.stream()
        .filter(role -> role != null && role.role != null && !role.role.isBlank())
        .toList();
    boolean common = "true".equals(entry.value);
    if (!common && roles.isEmpty()) {
      xml.append(INDENT.repeat(3)).append("<visible/>").append(eol);
      return;
    }
    xml.append(INDENT.repeat(3)).append("<visible>").append(eol);
    if (common) {
      xml.append(INDENT.repeat(4)).append("<common>true</common>").append(eol);
    }
    // Исключение по роли: значение false EDT тоже не пишет
    for (SubsystemCommandInterfaceFile.RoleValue role : roles) {
      xml.append(INDENT.repeat(4)).append("<for>").append(eol);
      if ("true".equals(role.value)) {
        xml.append(INDENT.repeat(5)).append("<value>true</value>").append(eol);
      }
      xml.append(INDENT.repeat(5)).append("<role>").append(escape(role.role.trim())).append("</role>").append(eol);
      xml.append(INDENT.repeat(4)).append("</for>").append(eol);
    }
    xml.append(INDENT.repeat(3)).append("</visible>").append(eol);
  }

  /** Размещение и порядок: команды собраны во фрагменты по группам. */
  private static String grouped(
      String section,
      String fragment,
      List<SubsystemCommandInterfaceFile.CommandEntry> entries,
      String eol) {
    if (entries.isEmpty()) {
      return "";
    }
    StringBuilder xml = new StringBuilder();
    xml.append(INDENT).append("<").append(section).append(">").append(eol);
    String group = null;
    boolean open = false;
    for (SubsystemCommandInterfaceFile.CommandEntry entry : entries) {
      String entryGroup = entry.value == null ? "" : entry.value;
      if (!open || !entryGroup.equals(group)) {
        if (open) {
          xml.append(INDENT).append(INDENT).append("</").append(fragment).append(">").append(eol);
        }
        xml.append(INDENT).append(INDENT).append("<").append(fragment).append(">").append(eol);
        if (!entryGroup.isEmpty()) {
          xml.append(INDENT.repeat(3)).append("<group>").append(escape(entryGroup)).append("</group>").append(eol);
        }
        group = entryGroup;
        open = true;
      }
      xml.append(INDENT.repeat(3)).append("<commands>").append(escape(entry.command)).append("</commands>")
          .append(eol);
    }
    if (open) {
      xml.append(INDENT).append(INDENT).append("</").append(fragment).append(">").append(eol);
    }
    xml.append(INDENT).append("</").append(section).append(">").append(eol);
    return xml.toString();
  }

  private static String subsystemsOrder(List<String> values, String eol) {
    if (values.isEmpty()) {
      return "";
    }
    StringBuilder xml = new StringBuilder();
    xml.append(INDENT).append("<subsystemsOrder>").append(eol);
    for (String value : values) {
      xml.append(INDENT).append(INDENT).append("<subsystems>").append(escape(value)).append("</subsystems>").append(eol);
    }
    xml.append(INDENT).append("</subsystemsOrder>").append(eol);
    return xml.toString();
  }

  /** Фрагменты секции: у секции их бывает несколько. */
  private static List<EdtNode> section(EdtNode root, String section, String fragment) {
    List<EdtNode> fragments = new ArrayList<>();
    for (EdtNode node : root.list(section)) {
      fragments.addAll(node.list(fragment));
    }
    return fragments;
  }

  private static String escape(String value) {
    return value == null ? "" : EdtXmlText.escape(value);
  }
}
