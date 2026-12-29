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
import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.edt.EdtConfigurationLists;
import io.github.yellowhammer.edt.EdtExchangePlanContent;
import io.github.yellowhammer.edt.EdtExtensionFeatures;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectProperties;
import io.github.yellowhammer.edt.EdtObjectWriter;
import io.github.yellowhammer.edt.EdtSupportRules;
import jakarta.xml.bind.JAXBException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Вхождение объекта в состав других объектов конфигурации. */
public final class ObjectComposition {

  private static final Pattern CHILD = Pattern.compile(
    "[.](?:Attribute|TabularSection|Command|Dimension|Resource)[.][\\p{L}\\p{Nd}_]+"
      + "(?:[.]Attribute[.][\\p{L}\\p{Nd}_]+)?");
  private static final Set<String> EXCHANGE_TYPES = Set.of("Constant", "Catalog", "Document",
    "ChartOfCharacteristicTypes", "ChartOfAccounts", "ChartOfCalculationTypes", "InformationRegister",
    "AccumulationRegister", "AccountingRegister", "CalculationRegister", "BusinessProcess", "Task", "Sequence");

  private ObjectComposition() {
  }

  private enum Section {
    functionalOptions("FunctionalOption"),
    commonAttributes("CommonAttribute"),
    exchangePlans("ExchangePlan"),
    documentJournals("DocumentJournal"),
    sequences("Sequence"),
    recorders("Document");

    final String type;

    Section(String type) {
      this.type = type;
    }
  }

  private static void checkTarget(Path object, SchemaVersion version, Section section, ObjectRights.Target target)
      throws IOException, JAXBException {
    if ((section == Section.documentJournals || section == Section.sequences) && !"Document".equals(target.kind())) {
      throw new IllegalArgumentException("Для включения в журнал или последовательность нужен документ.");
    }
    if (section == Section.recorders) {
      boolean supported = switch (target.kind()) {
        case "AccumulationRegister", "AccountingRegister", "CalculationRegister" -> true;
        case "InformationRegister" -> "RECORDER_SUBORDINATE".equals(properties(object, target.edt(), version).register.writeMode);
        default -> false;
      };
      if (!supported) {
        throw new IllegalArgumentException("Для этого объекта нет регистраторов.");
      }
    }
  }

  /**
   * Проверяет прямую правку списка документов теми же правилами, что и изменение состава из карточки документа.
   *
   * @param file файл журнала или последовательности
   * @param before исходные свойства
   * @param after свойства для записи
   * @throws IOException если не удалось прочитать связи
   */
  public static void checkDocumentLinks(Path file, MdObjectPropertiesDto before, MdObjectPropertiesDto after)
      throws IOException {
    if (before.documentJournal != null && after.documentJournal != null) {
      checkDocumentLinks(file, before, before.documentJournal.registeredDocuments, after.documentJournal.registeredDocuments);
    } else if ("sequence".equals(before.kind)) {
      checkDocumentLinks(file, before, before.documents, after.documents);
    }
  }

  private static void checkDocumentLinks(Path file, MdObjectPropertiesDto owner, List<String> before, List<String> after)
      throws IOException {
    if (before == null || before.isEmpty() || after == null || before.equals(after)) {
      return;
    }
    var removed = new HashSet<>(before);
    removed.removeAll(after);
    if (removed.isEmpty()) {
      return;
    }
    boolean journal = owner.documentJournal != null;
    if (journal && after.isEmpty() && !AdoptedStates.ADOPTED.equals(owner.objectBelonging)) {
      throw new IllegalArgumentException("В журнале " + owner.internalName + " должен остаться хотя бы один документ.");
    }
    boolean edt = EdtLayout.isObjectFile(file);
    var root = XmlTextRegions.parse(Files.readString(file));
    var object = edt ? root : root.child(journal ? "DocumentJournal" : "Sequence");
    if (object == null) {
      throw new IllegalArgumentException("Не удалось проверить связи документов в " + owner.internalName + ".");
    }
    var children = edt ? object : object.child("ChildObjects");
    if (children == null) {
      return;
    }
    String kind = edt ? (journal ? "columns" : "dimensions") : (journal ? "Column" : "Dimension");
    String entry = edt ? (journal ? "references" : "documentMap") : "Item";
    for (var child : children.children(kind)) {
      var properties = edt ? child : child.child("Properties");
      if (properties == null) {
        continue;
      }
      var list = edt ? properties : properties.child(journal ? "References" : "DocumentMap");
      if (list == null) {
        continue;
      }
      for (var item : list.children(entry)) {
        String ref = item.value().strip();
        int end = ref.indexOf('.', ref.indexOf('.') + 1);
        String document = end < 0 ? ref : ref.substring(0, end);
        if (removed.contains(document)) {
          String name = properties.value(edt ? "name" : "Name");
          throw new IllegalArgumentException("Нельзя исключить " + document + ". На него ссылается "
            + (journal ? "графа журнала " : "измерение последовательности ") + owner.internalName + "." + name + ".");
        }
      }
    }
  }

  private static List<String> references(Section section, MdObjectPropertiesDto dto) {
    return switch (section) {
      case documentJournals -> dto.documentJournal.registeredDocuments;
      case sequences -> dto.documents;
      case recorders -> dto.document.registerRecords;
      case functionalOptions -> dto.contentRefs;
      default -> List.of();
    };
  }

  public record Model(String object, List<Row> rows) {
  }

  public record Row(String name, String synonym, boolean readonly, List<String> refs, String mode,
                    String conditionalSeparation, boolean distributed) {
  }

  /** Значение: true/false для опции, AUTO/USE/DONT_USE для реквизита, Allow/Deny либо пусто для плана. */
  public record Edit(String name, String ref, String value) {
  }

  public static Model read(Path object, SchemaVersion version, String sectionName) throws IOException, JAXBException {
    Section section = Section.valueOf(sectionName);
    ObjectRights.Target target = ObjectRights.target(object);
    checkTarget(object, version, section, target);
    if (section == Section.exchangePlans && !EXCHANGE_TYPES.contains(target.kind())) {
      return new Model(target.object(), List.of());
    }
    List<Row> rows = new ArrayList<>();
    for (Map.Entry<String, Path> entry : sources(target, section, version).entrySet()) {
      Path file = entry.getValue();
      MdObjectPropertiesDto dto = properties(file, target.edt(), version);
      List<String> refs = references(section, dto).stream().filter(ref -> related(target.object(), ref)).toList();
      MdContentMemberDto member = switch (section) {
        case functionalOptions, documentJournals, sequences, recorders -> null;
        case commonAttributes -> member(dto.contentMembers, target.object());
        case exchangePlans -> member(exchangeMembers(file, target.edt()), target.object());
      };
      String mode = member == null || member.mode == null || member.mode.isBlank()
        ? section == Section.commonAttributes ? "AUTO" : member == null ? "" : "Deny"
        : member.mode;
      rows.add(new Row(entry.getKey(), dto.synonym, !canEdit(file, target.edt(), dto), refs, mode,
        member == null || member.conditionalSeparation == null ? "" : member.conditionalSeparation,
        dto.exchangePlan != null && Boolean.TRUE.equals(dto.exchangePlan.distributedInfoBase)));
    }
    return new Model(target.object(), rows);
  }

  public static void apply(Path object, SchemaVersion version, String sectionName, List<Edit> edits)
    throws IOException, JAXBException {
    Section section = Section.valueOf(sectionName);
    ObjectRights.Target target = ObjectRights.target(object);
    checkTarget(object, version, section, target);
    if (edits == null || (section == Section.exchangePlans && !EXCHANGE_TYPES.contains(target.kind()))) {
      throw new IllegalArgumentException("Для объекта нет изменений в составе.");
    }
    Map<String, List<Edit>> bySource = new LinkedHashMap<>();
    for (Edit edit : edits) {
      if (edit == null || edit.value() == null || edit.ref() == null || edit.name() == null
        || !related(target.object(), edit.ref())
        || (section != Section.functionalOptions && !target.object().equals(edit.ref()))) {
        throw new IllegalArgumentException("Некорректная ссылка в составе.");
      }
      bySource.computeIfAbsent(edit.name(), key -> new ArrayList<>()).add(edit);
    }
    Map<String, Path> sources = sources(target, section, version);
    Map<Path, MdObjectPropertiesDto> pending = new LinkedHashMap<>();
    for (var entry : bySource.entrySet()) {
      Path file = sources.get(entry.getKey());
      if (file == null) {
        throw new IllegalArgumentException("Объект состава не найден: " + entry.getKey());
      }
      MdObjectPropertiesDto dto = properties(file, target.edt(), version);
      if (!canEdit(file, target.edt(), dto)) {
        throw new IllegalArgumentException("Состав закрыт для редактирования: " + entry.getKey());
      }
      switch (section) {
        case functionalOptions, documentJournals, sequences, recorders -> {
          List<String> refs = references(section, dto);
          List<String> original = section == Section.documentJournals || section == Section.sequences
            ? List.copyOf(refs) : List.of();
          for (Edit edit : entry.getValue()) {
            if ("true".equals(edit.value())) {
              if (!refs.contains(edit.ref())) {
                refs.add(edit.ref());
              }
            } else if ("false".equals(edit.value())) {
              refs.removeIf(ref -> ref.equals(edit.ref()));
            } else {
              throw new IllegalArgumentException("Для участия в составе укажите true или false.");
            }
          }
          checkDocumentLinks(file, dto, original, refs);
          pending.put(file, dto);
        }
        case commonAttributes -> {
          for (Edit edit : entry.getValue()) {
            if (!Set.of("AUTO", "USE", "DONT_USE").contains(edit.value())) {
              throw new IllegalArgumentException("Некорректный режим использования общего реквизита.");
            }
            MdContentMemberDto stored = member(dto.contentMembers, edit.ref());
            if (stored != null) {
              if (edit.value().equals("AUTO")
                && (stored.conditionalSeparation == null || stored.conditionalSeparation.isBlank())) {
                dto.contentMembers.remove(stored);
              } else {
                stored.mode = edit.value();
              }
            } else if (!edit.value().equals("AUTO")) {
              dto.contentMembers.add(new MdContentMemberDto(edit.ref(), edit.value(), ""));
            }
          }
          pending.put(file, dto);
        }
        case exchangePlans -> {
          List<MdContentMemberDto> members = exchangeMembers(file, target.edt());
          List<MdContentMemberDto> before = new ArrayList<>(members);
          for (Edit edit : entry.getValue()) {
            if (!Set.of("", "Allow", "Deny").contains(edit.value())) {
              throw new IllegalArgumentException("Некорректный режим авторегистрации.");
            }
            MdContentMemberDto stored = member(members, edit.ref());
            if (edit.value().isEmpty()) {
              members.remove(stored);
            } else if (stored == null) {
              members.add(new MdContentMemberDto(edit.ref(), edit.value(), ""));
            } else {
              members.set(members.indexOf(stored), new MdContentMemberDto(stored.ref, edit.value(), stored.conditionalSeparation));
            }
          }
          if (!before.equals(members)) {
            if (target.edt()) {
              EdtExchangePlanContent.write(file, members);
            } else {
              ExchangePlanContentFile.write(file, version, members);
            }
          }
        }
      }
    }
    // Сначала проверяем доступность всех владельцев и допустимость правок.
    for (var change : pending.entrySet()) {
      writeProperties(change.getKey(), target.edt(), version, change.getValue());
    }
  }

  /** Типы реквизитов для подбора в состав, включая реквизиты табличных частей. */
  public static Map<String, List<String>> criterionFields(Path object, SchemaVersion version)
      throws IOException, JAXBException {
    var target = ObjectRights.target(object);
    if (!"FilterCriterion".equals(target.kind())) {
      throw new IllegalArgumentException("Для подбора реквизитов нужен критерий отбора.");
    }
    Path root = target.sourceRoot();
    var objects = target.edt()
      ? EdtConfigurationLists.all(root.resolve(EdtLayout.CONFIGURATION_MDO), EdtModel.bundled())
      : ConfigurationChildObjectLister.listAll(root.resolve(CfLayout.CONFIGURATION_XML), version);
    Map<String, List<String>> fields = new LinkedHashMap<>();
    for (var group : objects.entrySet()) {
      String kind = group.getKey();
      if (!Set.of("Catalog", "Document", "ChartOfAccounts", "ChartOfCalculationTypes", "ChartOfCharacteristicTypes",
          "ExchangePlan", "BusinessProcess", "Task", "InformationRegister", "AccumulationRegister",
          "AccountingRegister", "CalculationRegister").contains(kind)) {
        continue;
      }
      for (String name : group.getValue()) {
        Cancellation.checkpoint();
        var file = target.edt() ? EdtLayout.objectMdo(root, kind, name) : CfObjectPathResolver.objectXml(root, kind, name);
        if (file.isEmpty()) {
          continue;
        }
        var dto = properties(file.get(), target.edt(), version);
        String owner = kind + "." + name;
        collectFields(fields, owner + ".Attribute.", dto.attributes);
        collectFields(fields, owner + ".Dimension.", dto.dimensions);
        collectFields(fields, owner + ".Resource.", dto.resources);
        if (dto.tabularSections != null) {
          for (var section : dto.tabularSections) {
            collectFields(fields, owner + ".TabularSection." + section.name + ".Attribute.", section.attributes);
          }
        }
      }
    }
    return fields;
  }

  private static void collectFields(Map<String, List<String>> fields, String prefix, List<MdNamedPropertyDto> rows) {
    if (rows == null) {
      return;
    }
    for (var row : rows) {
      if (row.type != null) {
        List<String> types = new ArrayList<>(row.type.types);
        types.addAll(row.type.typeSets);
        fields.put(prefix + row.name, types);
      }
    }
  }

  private static boolean related(String object, String ref) {
    return object.equals(ref) || (ref.startsWith(object) && CHILD.matcher(ref.substring(object.length())).matches());
  }

  private static Map<String, Path> sources(ObjectRights.Target target, Section section, SchemaVersion version)
    throws IOException, JAXBException {
    Path root = target.sourceRoot();
    List<String> names = target.edt()
      ? EdtConfigurationLists.names(root.resolve(EdtLayout.CONFIGURATION_MDO), EdtModel.bundled(), section.type)
      : ConfigurationChildObjectLister.listNames(root.resolve(CfLayout.CONFIGURATION_XML), version, section.type);
    Map<String, Path> files = new LinkedHashMap<>();
    for (String name : names) {
      var file = target.edt() ? EdtLayout.objectMdo(root, section.type, name)
        : CfObjectPathResolver.objectXml(root, section.type, name);
      file.ifPresent(path -> files.put(name, path));
    }
    return files;
  }

  private static boolean canEdit(Path file, boolean edt, MdObjectPropertiesDto dto) throws IOException {
    if (AdoptedStates.ADOPTED.equals(dto.objectBelonging)) {
      return false;
    }
    try {
      if (edt) {
        EdtSupportRules.ensureEditable(file);
      } else {
        SupportRules.ensureEditable(file);
      }
      return true;
    } catch (IllegalStateException e) {
      return false;
    }
  }

  private static MdObjectPropertiesDto properties(Path file, boolean edt, SchemaVersion version)
    throws IOException, JAXBException {
    return edt ? EdtObjectProperties.readDto(file, EdtModel.bundled()) : MdObjectPropertiesEdit.readDto(file, version);
  }

  private static void writeProperties(Path file, boolean edt, SchemaVersion version, MdObjectPropertiesDto dto)
    throws IOException, JAXBException {
    if (edt) {
      EdtObjectWriter.writeDto(file, dto, EdtModel.bundled());
    } else {
      MdObjectPropertiesEdit.writeDto(file, version, dto,
        EdtExtensionFeatures.byDesignerContainer(EdtModel.bundled(), dto.kind));
    }
  }

  private static List<MdContentMemberDto> exchangeMembers(Path file, boolean edt) throws IOException {
    return edt ? EdtExchangePlanContent.read(file) : ExchangePlanContentFile.read(file);
  }

  private static MdContentMemberDto member(List<MdContentMemberDto> members, String ref) {
    return members.stream().filter(entry -> ref.equals(entry.ref)).findFirst().orElse(null);
  }
}
