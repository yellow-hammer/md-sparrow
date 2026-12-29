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
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectStructure;
import jakarta.xml.bind.JAXBException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Проверка заполнения по источнику данных поля, в том числе у реквизитов чужого объекта. */
public final class FormFillChecking {

  private FormFillChecking() {
  }

  /**
   * @param form содержимое текущей версии формы, в том числе ещё не записанной
   * @param configuration описание конфигурации либо null для отдельного файла
   * @param version версия выгрузки либо null для 1C:EDT
   * @return пути с проверкой заполнения ShowError
   */
  public static Set<String> requiredPaths(FormContentDto form, Path configuration, SchemaVersion version) {
    var required = new LinkedHashSet<String>();
    var used = new LinkedHashSet<String>();
    collectPaths(form.items, used);
    var objects = new HashMap<Path, MdObjectStructureDto>();
    for (FormAttributeDto attribute : form.attributes) {
      if (attribute.required) {
        required.add(attribute.name);
      }
      String prefix = attribute.name + ".";
      for (FormAttributeDto column : attribute.columns) {
        if (column.required) {
          required.add(prefix + column.name);
        }
      }
      if (configuration == null || used.stream().noneMatch(path -> path.startsWith(prefix))) {
        continue;
      }
      Path root = configuration.toAbsolutePath().normalize().getParent();
      boolean edt = EdtLayout.isObjectFile(configuration);
      Path source = edt ? root.getParent() : root;
      try {
        if (attribute.type != null && List.of("cfg:ConstantsSet").equals(attribute.type.types)) {
          for (String path : used) {
            if (path.startsWith(prefix) && file(source, edt, "Constant", path.substring(prefix.length()))
                .map(xml -> XmlElementTextReader.read(xml, edt ? "fillChecking" : "FillChecking"))
                .filter("ShowError"::equals).isPresent()) {
              required.add(path);
            }
          }
        } else {
          var object = FormItemStructureEdit.objectOf(attribute, (kind, name) ->
              lookup(source, edt, kind, name, version, objects));
          object.ifPresent(dto -> dto.requiredFields.forEach(field -> required.add(prefix + field)));
        }
      } catch (IOException | JAXBException | IllegalArgumentException ignored) {
        // Неполная выгрузка не должна мешать открытию формы и показу её собственных отметок.
      }
    }
    return required;
  }

  private static void collectPaths(List<FormItemDto> items, Set<String> used) {
    for (FormItemDto item : items) {
      if (item.dataPath != null && ("InputField".equals(item.type) || "Table".equals(item.type))) {
        used.add(item.dataPath);
      }
      collectPaths(item.items, used);
    }
  }

  private static Optional<Path> file(Path root, boolean edt, String kind, String name) throws IOException {
    if (!name.matches("[\\p{L}_][\\p{L}\\p{Nd}_]*")) {
      return Optional.empty();
    }
    return edt ? EdtLayout.objectMdo(root, kind, name) : CfObjectPathResolver.objectXml(root, kind, name);
  }

  private static Optional<MdObjectStructureDto> lookup(Path root, boolean edt, String kind, String name,
      SchemaVersion version, Map<Path, MdObjectStructureDto> objects) throws IOException, JAXBException {
    var file = file(root, edt, kind, name);
    if (file.isEmpty()) {
      return Optional.empty();
    }
    Path path = file.get();
    if (!objects.containsKey(path)) {
      objects.put(path, edt ? EdtObjectStructure.read(path, EdtModel.bundled()) : MdObjectStructureRead.read(path, version));
    }
    return Optional.of(objects.get(path));
  }
}
