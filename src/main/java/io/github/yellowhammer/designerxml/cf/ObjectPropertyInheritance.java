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
import io.github.yellowhammer.designerxml.cf.XmlTextRegions.Element;
import io.github.yellowhammer.edt.EdtExtensionFeatures;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectProperties;
import io.github.yellowhammer.edt.EdtSupportRules;

import jakarta.xml.bind.JAXBException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Чтение свойств основной конфигурации и сброс свойств заимствованного объекта. */
public final class ObjectPropertyInheritance {
  private ObjectPropertyInheritance() {
  }

  public record Data(MdObjectPropertiesDto base, List<String> present, Map<String, String> resettable) {
  }

  public static Data read(Path object, Path configuration, SchemaVersion version) throws IOException, JAXBException {
    var source = new Source(object, version);
    if (!source.adopted()) {
      return null;
    }
    boolean baseEdt = EdtLayout.isObjectFile(configuration);
    Path root = configuration.toAbsolutePath().getParent();
    if (baseEdt) {
      root = root.getParent();
    }
    String name = source.properties.value(source.edt ? "name" : "Name");
    var candidate = baseEdt ? EdtLayout.objectMdo(root, source.owner.local, name)
      : CfObjectPathResolver.objectXml(root, source.owner.local, name);
    if (candidate.isEmpty() || Files.isSameFile(object, candidate.get())) {
      return null;
    }
    Path file = candidate.get();
    SchemaVersion baseVersion = baseEdt ? null : SchemaVersion.valueOf(MetaDataObjectHeadReader.toSchemaVersionFlag(
      MetaDataObjectHeadReader.readMetaDataObjectVersion(file)));
    var base = new Source(file, baseVersion);
    String uid = source.edt ? source.owner.attributes.getOrDefault("extendedConfigurationObject", "")
      : source.properties.value("ExtendedConfigurationObject");
    if (base.adopted() || !base.owner.local.equals(source.owner.local) ||
      !uid.isBlank() && !uid.equalsIgnoreCase(base.owner.attributes.get("uuid"))) {
      return null;
    }
    return new Data(base.dto, List.copyOf(source.values.keySet()), source.resettable());
  }

  public static void reset(Path object, SchemaVersion version, Map<String, String> resets) throws IOException, JAXBException {
    if (EdtLayout.isObjectFile(object)) {
      EdtSupportRules.ensureEditable(object);
    } else {
      SupportRules.ensureEditable(object);
    }
    var source = new Source(object, version);
    if (!source.adopted() || resets == null || resets.isEmpty()) {
      throw new IllegalArgumentException("Укажите переопределённые свойства заимствованного объекта.");
    }
    var permitted = source.resettable();
    var edits = new ArrayList<XmlGranularPatch.Replacement>();
    for (var entry : resets.entrySet()) {
      String key = entry.getKey();
      if (entry.getValue() == null || !entry.getValue().equals(permitted.get(key))) {
        throw new IllegalArgumentException("Переопределение «" + key + "» изменилось на диске. Перечитайте свойства.");
      }
      for (Element element : source.values.get(key)) {
        edits.add(source.remove(element));
      }
      for (Element state : source.states.getOrDefault(key, List.of())) {
        edits.add(source.remove(state));
      }
    }
    String updated = XmlGranularPatch.apply(source.xml, edits);
    Element root = XmlTextRegions.parse(updated);
    // У заимствованного объекта пустой блок остаётся на месте, включая атрибут типа в EDT.
    Element block = source.edt ? root.child("extension") : root.child(source.owner.local).child("InternalInfo");
    if (block != null && !block.empty() && updated.substring(block.openEnd, block.closeStart).isBlank()
        && resets.keySet().stream().anyMatch(source.states::containsKey)) {
      updated = updated.substring(0, block.openEnd - 1) + "/>" + updated.substring(block.end);
    }
    Files.writeString(object, updated);
  }

  private static final class Source {
    final String xml;
    final boolean edt;
    final Element owner;
    final Element properties;
    final MdObjectPropertiesDto dto;
    final Map<String, List<Element>> values = new LinkedHashMap<>();
    final Map<String, List<Element>> states = new LinkedHashMap<>();

    Source(Path file, SchemaVersion version) throws IOException, JAXBException {
      xml = Files.readString(file);
      edt = EdtLayout.isObjectFile(file);
      Element root = XmlTextRegions.parse(xml);
      owner = edt ? root : root.children.stream().filter(child -> MdObjectXmlRegions.MD_CLASSES.equals(child.namespace))
        .findFirst().orElseThrow(() -> new IOException("В файле нет объекта метаданных."));
      properties = edt ? owner : owner.child("Properties");
      if (properties == null) {
        throw new IOException("В файле нет свойств объекта.");
      }
      dto = edt ? EdtObjectProperties.readDto(file, EdtModel.bundled()) : MdObjectPropertiesEdit.readDto(file, version);
      for (Element value : properties.children) {
        String key = edt ? value.local : AdoptedStates.key(value.local);
        values.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
      }

      Element extension = owner.child(edt ? "extension" : "InternalInfo");
      if (extension != null) {
        var entries = edt ? extension.children : extension.children("PropertyState");
        for (Element state : entries) {
          String key = edt ? state.local : AdoptedStates.key(state.value("Property"));
          states.computeIfAbsent(key, ignored -> new ArrayList<>()).add(state);
        }
      }
    }

    boolean adopted() {
      return AdoptedStates.ADOPTED.equals(dto.objectBelonging);
    }

    Map<String, String> resettable() throws IOException {
      Map<String, String> result = new LinkedHashMap<>();
      var allowed = EdtExtensionFeatures.ofObject(EdtModel.bundled(), dto.kind);
      Map<String, String> overrides = dto.propertyStates == null ? Map.of() : dto.propertyStates;
      for (String key : allowed) {
        var property = values.get(key);
        if (property == null || !key.equals("synonym") && !Set.of("Extended", "Notify").contains(overrides.getOrDefault(key, ""))) {
          continue;
        }
        StringBuilder snapshot = new StringBuilder(owner.attributes.getOrDefault("uuid", ""));
        for (Element node : property) {
          snapshot.append(xml, node.start, node.end).append('\n');
        }
        for (Element node : states.getOrDefault(key, List.of())) {
          snapshot.append(xml, node.start, node.end).append('\n');
        }
        result.put(key, XmlTextRegions.generation(snapshot.toString()));
      }
      return result;
    }

    XmlGranularPatch.Replacement remove(Element node) {
      int start = xml.lastIndexOf('\n', node.start - 1) + 1;
      int end = xml.indexOf('\n', node.end);
      if (end >= 0 && xml.substring(start, node.start).isBlank() && xml.substring(node.end, end).isBlank()) {
        return new XmlGranularPatch.Replacement(start, end + 1, "");
      }
      return new XmlGranularPatch.Replacement(node.start, node.end, "");
    }
  }
}
