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

import io.github.yellowhammer.designerxml.Cancellation;
import io.github.yellowhammer.designerxml.DesignerXml;
import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.reflect.JaxbReflect;
import io.github.yellowhammer.edt.EdtConfigurationLists;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectProperties;
import io.github.yellowhammer.edt.EdtObjectReader;
import io.github.yellowhammer.edt.EdtSubsystemCommandInterface;
import jakarta.xml.bind.JAXBException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Источники команд формы для редактора. Привязка параметров учитывает ещё не записанные реквизиты формы.
 *
 * @param commands команды и типы их параметров
 * @param placements размещение команд по разделам
 * @param sections состав разделов в порядке командного интерфейса
 * @param sectionTitles подписи разделов по ссылке на подсистему
 * @param sectionPictures картинки разделов
 * @param defined состав определяемых типов
 * @param hierarchical объекты с иерархией
 * @param nonPosting документы без проведения
 */
public record FormGlobalCommands(
    List<Command> commands,
    Map<String, Map<String, String>> placements,
    Map<String, List<String>> sections,
    Map<String, String> sectionTitles,
    Map<String, String> sectionPictures,
    Map<String, List<String>> defined,
    List<String> hierarchical,
    List<String> nonPosting) {

  /** Имя ссылки, представление и допустимые типы параметра. */
  public record Command(String name, String title, List<String> types, String group) {
    /** Собирает параметр команды из описания типа метаданных. */
    public Command(String name, String title, MdTypeDescriptionDto parameter, String group) {
      this(name, title, FormGlobalCommands.types(parameter), group);
    }
  }

  // Порядок методов JAXB при обходе через reflection может меняться между запусками.
  private static final List<String> OWNERS = List.of(
    "Catalog", "Document", "DocumentJournal", "Enum", "ExchangePlan", "BusinessProcess", "Task",
    "InformationRegister", "AccumulationRegister", "AccountingRegister", "CalculationRegister",
    "ChartOfAccounts", "ChartOfCharacteristicTypes", "ChartOfCalculationTypes", "FilterCriterion",
    "Report", "DataProcessor", "CommonForm", "CommonCommand", "DefinedType");

  /**
   * @param configuration описание конфигурации
   * @param version версия выгрузки или null для 1C:EDT
   * @return доступные по составу конфигурации команды и источники параметров
   * @throws IOException если конфигурация не читается
   * @throws JAXBException если описание не соответствует формату выгрузки
   */
  public static FormGlobalCommands read(Path configuration, SchemaVersion version) throws IOException, JAXBException {
    return ConfigurationLanguage.with(configuration,
      () -> new Collector().collect(configuration.toAbsolutePath().normalize(), version));
  }

  record SubsystemSources(List<String> openable, List<Command> standaloneCommands) {
  }

  /** Для подсистемы достаточно прочитать владельцев из её состава. */
  static SubsystemSources collectOwners(Path root, boolean edt, SchemaVersion version, List<String> refs)
      throws IOException, JAXBException {
    Collector collector = new Collector();
    Path configuration = root.resolve(edt ? EdtLayout.CONFIGURATION_MDO : CfLayout.CONFIGURATION_XML);
    boolean hasReportForm = hasReportForm(configuration, edt);
    for (String ref : new LinkedHashSet<>(refs)) {
      int dot = ref.indexOf('.');
      if (dot <= 0 || dot == ref.length() - 1) {
        continue;
      }
      String kind = ref.substring(0, dot);
      if (OWNERS.contains(kind) && !"DefinedType".equals(kind)) {
        collector.collectOwner(root, edt, version, kind, ref.substring(dot + 1), hasReportForm);
      }
    }
    return new SubsystemSources(List.copyOf(collector.synonyms.keySet()),
      collector.commands.stream().filter(command -> command.types().isEmpty()).toList());
  }

  private static boolean hasReportForm(Path configuration, boolean edt) {
    return !XmlElementTextReader.read(configuration, edt ? "defaultReportForm" : "DefaultReportForm").isBlank();
  }

  private static final class Collector {
    private final Map<String, String> synonyms = new LinkedHashMap<>();
    private final List<Command> commands = new ArrayList<>();
    private final Map<String, Map<String, String>> placements = new LinkedHashMap<>();
    private final Map<String, List<String>> sections = new LinkedHashMap<>();
    private final Map<String, String> sectionTitles = new LinkedHashMap<>();
    private final Map<String, String> sectionPictures = new LinkedHashMap<>();
    private final Map<String, List<String>> defined = new LinkedHashMap<>();
    private final List<String> hierarchical = new ArrayList<>();
    private final List<String> nonPosting = new ArrayList<>();

    private FormGlobalCommands collect(Path configuration, SchemaVersion version) throws IOException, JAXBException {
      boolean edt = EdtLayout.isObjectFile(configuration);
      Path root = edt ? configuration.getParent().getParent() : configuration.getParent();
      var objects = edt ? EdtConfigurationLists.all(configuration, EdtModel.bundled())
        : ConfigurationChildObjectLister.listAll(configuration, version);
      var nodes = edt ? EdtConfigurationLists.subsystems(configuration, EdtModel.bundled())
        : SubsystemTreeBuilder.build(configuration, version);
      var order = (edt ? EdtSubsystemCommandInterface.read(configuration)
        : SubsystemCommandInterfaceFile.read(configuration)).subsystemsOrder;
      collectPlacement("Главное", edt
        ? EdtSubsystemCommandInterface.readFile(configuration.resolveSibling("MainSectionCommandInterface.cmi"))
        : SubsystemCommandInterfaceFile.readFile(root.resolve("Ext/MainSectionCommandInterface.xml")));
      var ordered = new LinkedHashSet<String>();
      for (String section : order) {
        ordered.add(section.substring(section.lastIndexOf('.') + 1));
      }
      nodes.forEach(node -> ordered.add(node.name()));
      for (String name : ordered) {
        var node = nodes.stream().filter(item -> name.equals(item.name())).findFirst().orElse(null);
        if (node == null) {
          continue;
        }
        Path file = Path.of(node.xmlPath());
        String flag = XmlElementTextReader.read(file, edt ? "includeInCommandInterface" : "IncludeInCommandInterface");
        if (edt ? !"true".equals(flag) : "false".equals(flag)) {
          continue;
        }
        var properties = edt ? EdtObjectProperties.readDto(file, EdtModel.bundled())
          : MdObjectPropertiesEdit.readDto(file, version);
        String title = properties.synonym;
        Set<String> refs = new LinkedHashSet<>();
        addRefs(node, refs);
        String key = "Subsystem." + name;
        sectionTitles.put(key, title == null || title.isBlank() ? name : title);
        sections.put(key, List.copyOf(refs));
        if (properties.picture != null && !properties.picture.isBlank()) {
          sectionPictures.put(key, properties.picture);
        }
        collectPlacement(key, edt ? EdtSubsystemCommandInterface.read(file) : SubsystemCommandInterfaceFile.read(file));
      }
      boolean hasReportForm = hasReportForm(configuration, edt);
      for (String kind : OWNERS) {
        for (String name : objects.getOrDefault(kind, List.of())) {
          collectOwner(root, edt, version, kind, name, hasReportForm);
        }
      }
      for (String command : SubsystemCommandInterfaceFile.contentCommands(configuration, List.copyOf(synonyms.keySet()))) {
        String ref = command.substring(0, command.indexOf(".StandardCommand."));
        String kind = ref.substring(0, ref.indexOf('.'));
        String title = synonyms.get(ref);
        if (title == null || title.isBlank()) {
          title = ref.substring(ref.indexOf('.') + 1);
        }
        String group = switch (kind) {
          case "Report" -> "ActionsPanelReports";
          case "DataProcessor", "CommonForm" -> "ActionsPanelTools";
          default -> "NavigationPanelOrdinary";
        };
        commands.add(new Command(command, title, List.of(), group));
        if (SubsystemCommandInterfaceFile.CREATABLE.contains(kind)) {
          commands.add(new Command(ref + ".StandardCommand.Create", title + ": создать", List.of(), "ActionsPanelCreate"));
        }
      }
      // Порядок разделов и размещения команд используется при построении меню.
      return new FormGlobalCommands(List.copyOf(commands), Collections.unmodifiableMap(placements),
        Collections.unmodifiableMap(sections), Collections.unmodifiableMap(sectionTitles),
        Collections.unmodifiableMap(sectionPictures),
        Collections.unmodifiableMap(defined), List.copyOf(hierarchical), List.copyOf(nonPosting));
    }

    private void collectOwner(Path root, boolean edt, SchemaVersion version, String kind, String name,
                              boolean hasReportForm) throws IOException, JAXBException {
      Cancellation.checkpoint();
      if (name.contains("/") || name.contains("\\") || name.contains(".")) {
        return;
      }
      Path file = (edt ? EdtLayout.objectMdo(root, kind, name)
        : CfObjectPathResolver.objectXml(root, kind, name)).orElse(null);
      if (file == null || !Files.isRegularFile(file)) {
        return;
      }
      String ref = kind + "." + name;
      if (edt) {
        collectEdt(file, ref, kind, hasReportForm);
      } else {
        collectXml(file, ref, kind, version, hasReportForm);
      }
    }

    private void collectPlacement(String section, SubsystemCommandInterfaceFile.Dto model) {
      var positions = new LinkedHashMap<String, String>();
      for (var entry : model.order) {
        positions.put(entry.command, entry.value);
      }
      for (var entry : model.placement) {
        positions.put(entry.command, entry.value);
      }
      for (var entry : model.visibility) {
        if ("true".equals(entry.value)) {
          positions.putIfAbsent(entry.command, "");
        }
      }
      if (!positions.isEmpty()) {
        placements.put(section, Collections.unmodifiableMap(positions));
      }
    }

    private static void addRefs(SubsystemTreeBuilder.SubsystemNodeDto node, Set<String> refs) {
      refs.addAll(node.contentRefs());
      for (var child : node.children()) {
        addRefs(child, refs);
      }
    }

    /** Наличие формы в составе само по себе не даёт команду открытия. Собственные команды остаются. */
    private static boolean canOpen(String kind, String form, boolean hasReportForm, String schema) {
      if (form != null && !form.isBlank()) {
        return true;
      }
      return switch (kind) {
        case "DataProcessor" -> false;
        case "Report" -> hasReportForm || (schema != null && !schema.isBlank());
        default -> true;
      };
    }

    private void collectXml(Path file, String ref, String kind, SchemaVersion version, boolean hasReportForm)
        throws IOException, JAXBException {
      Object root = JaxbReflect.value(DesignerXml.read(file, version));
      Object owner = JaxbReflect.getOptional(root, "get" + kind);
      if (owner == null) {
        return;
      }
      Object props = JaxbReflect.get(owner, "getProperties");
      if ("DefinedType".equals(kind)) {
        defined.put("cfg:" + ref, types(MdTypeDescriptionBridge.read(JaxbReflect.getOptional(props, "getType"))));
        return;
      }
      if ("CommonCommand".equals(kind)) {
        addXml(ref, props);
        return;
      }
      if (canOpen(kind, JaxbReflect.getStringOptional(props, "getDefaultForm"), hasReportForm,
          JaxbReflect.getStringOptional(props, "getMainDataCompositionSchema"))) {
        synonyms.put(ref, LocalStringSync.first(JaxbReflect.getOptional(props, "getSynonym")));
      }
      if (JaxbReflect.getBooleanOptional(props, "isHierarchical")) {
        hierarchical.add(ref);
      }
      if ("DENY".equals(String.valueOf(JaxbReflect.getOptional(props, "getPosting")))) {
        nonPosting.add(ref);
      }
      Object children = JaxbReflect.getOptional(owner, "getChildObjects");
      if (children != null) {
        for (Object command : JaxbReflect.listOptional(children, "getCommand")) {
          Object p = JaxbReflect.get(command, "getProperties");
          addXml(ref + ".Command." + JaxbReflect.getString(p, "getName"), p);
        }
      }
    }

    private void addXml(String name, Object props) {
      commands.add(new Command(name, LocalStringSync.first(JaxbReflect.getOptional(props, "getSynonym")),
        MdTypeDescriptionBridge.read(JaxbReflect.getOptional(props, "getCommandParameterType")),
        JaxbReflect.getStringOptional(props, "getGroup")));
    }

    private void collectEdt(Path file, String ref, String kind, boolean hasReportForm) throws IOException {
      if ("DefinedType".equals(kind)) {
        defined.put("cfg:" + ref, types(EdtObjectProperties.readType(file, "type", EdtModel.bundled())));
        return;
      }
      var owner = EdtObjectReader.read(file);
      if (!kind.equals(owner.kind())) {
        return;
      }
      if ("CommonCommand".equals(kind)) {
        commands.add(EdtObjectProperties.formCommand(owner, ref, EdtModel.bundled()));
        return;
      }
      if (canOpen(kind, owner.property("defaultForm"), hasReportForm, owner.property("mainDataCompositionSchema"))) {
        synonyms.put(ref, EdtObjectProperties.synonym(owner));
      }
      if ("true".equals(owner.property("hierarchical"))) {
        hierarchical.add(ref);
      }
      if ("Deny".equalsIgnoreCase(owner.property("posting"))) {
        nonPosting.add(ref);
      }
      for (var child : owner.list("commands")) {
        commands.add(EdtObjectProperties.formCommand(child, ref + ".Command." + child.name(), EdtModel.bundled()));
      }
    }
  }

  /** Типы и наборы типов одинаково участвуют в подборе параметра команды. */
  private static List<String> types(MdTypeDescriptionDto type) {
    if (type == null) {
      return List.of();
    }
    List<String> all = new ArrayList<>(type.types);
    all.addAll(type.typeSets);
    return List.copyOf(all);
  }
}
