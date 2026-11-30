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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Вхождение объекта в состав функциональных опций, общих реквизитов и планов обмена. */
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
    exchangePlans("ExchangePlan");

    final String type;

    Section(String type) {
      this.type = type;
    }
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
    if (section == Section.exchangePlans && !EXCHANGE_TYPES.contains(target.kind())) {
      return new Model(target.object(), List.of());
    }
    List<Row> rows = new ArrayList<>();
    for (Map.Entry<String, Path> entry : sources(target, section, version).entrySet()) {
      Path file = entry.getValue();
      MdObjectPropertiesDto dto = properties(file, target.edt(), version);
      List<String> refs = section == Section.functionalOptions
        ? dto.contentRefs.stream().filter(ref -> related(target.object(), ref)).toList() : List.of();
      MdContentMemberDto member = switch (section) {
        case functionalOptions -> null;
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
        case functionalOptions -> {
          for (Edit edit : entry.getValue()) {
            if ("true".equals(edit.value())) {
              if (!dto.contentRefs.contains(edit.ref())) {
                dto.contentRefs.add(edit.ref());
              }
            } else if ("false".equals(edit.value())) {
              dto.contentRefs.removeIf(ref -> ref.equals(edit.ref()));
            } else {
              throw new IllegalArgumentException("Для функциональной опции укажите true или false.");
            }
          }
          writeProperties(file, target.edt(), version, dto);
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
          writeProperties(file, target.edt(), version, dto);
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
