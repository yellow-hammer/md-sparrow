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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Права роли: {@code Roles/<Имя>/Ext/Rights.xml}.
 *
 * <p>Файл хранит отличия от умолчания роли: при выключенном «Устанавливать права
 * для новых объектов» записаны выданные права, при включённом - снятые. Правка
 * значения, совпадающего с умолчанием, удаляет запись, иное значение пишется явно;
 * опустевший объект уходит целиком. Так же правит права {@link ObjectRights}.
 */
public final class RoleRightsFile {

  private RoleRightsFile() {
  }

  /** Право одного объекта. */
  public static final class RightEntry {
    public String name;
    public boolean value;
    /** Право выдано с ограничением доступа по условию. */
    public boolean restricted;

    public RightEntry() {
    }

    public RightEntry(String name, boolean value) {
      this.name = name;
      this.value = value;
    }

    public RightEntry(String name, boolean value, boolean restricted) {
      this.name = name;
      this.value = value;
      this.restricted = restricted;
    }
  }

  /** Права объекта. */
  public static final class ObjectRights {
    public String name;
    public List<RightEntry> rights = new ArrayList<>();
  }

  /** Содержимое файла прав. */
  public static final class Dto {
    public boolean setForNewObjects;
    public boolean setForAttributesByDefault;
    public boolean independentRightsOfChildObjects;
    public List<ObjectRights> objects = new ArrayList<>();
  }

  /** Правка: объект, право, выдать или снять. */
  public static final class Edit {
    public String object;
    public String right;
    public boolean value;
  }

  /**
   * Путь к файлу прав рядом с описанием роли.
   *
   * Формат прав у выгрузки конфигуратора и у проекта 1С:EDT один и тот же,
   * различается только место файла: {@code Ext/Rights.xml} против
   * {@code Rights.rights} рядом с описанием роли.
   */
  public static Path rightsPath(Path roleXml) {
    Path normalized = roleXml.toAbsolutePath().normalize();
    String name = normalized.getFileName().toString();
    if (name.endsWith(".mdo")) {
      return normalized.getParent().resolve("Rights.rights");
    }
    String stem = name.replaceFirst("[.][Xx][Mm][Ll]$", "");
    return normalized.getParent().resolve(stem).resolve("Ext").resolve("Rights.xml");
  }

  public static Dto read(Path roleXml) throws IOException {
    Dto out = new Dto();
    Path file = rightsPath(roleXml);
    if (!Files.isRegularFile(file)) {
      return out;
    }
    RightsText source = new RightsText(Files.readString(file, StandardCharsets.UTF_8));
    out.setForNewObjects = source.flag("setForNewObjects");
    out.setForAttributesByDefault = source.flag("setForAttributesByDefault");
    out.independentRightsOfChildObjects = source.flag("independentRightsOfChildObjects");
    for (RightsText.Block block : source.blocks()) {
      ObjectRights item = new ObjectRights();
      item.name = block.name();
      for (RightsText.Right right : block.rights()) {
        item.rights.add(new RightEntry(right.name(), right.value(), right.restricted()));
      }
      out.objects.add(item);
    }
    return out;
  }

  /**
   * Пишет флаги прав по умолчанию: точечная замена значения в своём теге.
   *
   * @param flags имя флага из шапки файла -> значение; неизвестные имена пропускаются
   */
  public static void applyFlags(Path roleXml, Map<String, Boolean> flags) throws IOException {
    applyEdits(roleXml, List.of(), flags);
  }

  /**
   * Применяет правки прав: значение, отличное от умолчания роли, пишется записью,
   * совпадающее с ним убирает запись; объект без оставшихся прав уходит из файла целиком.
   */
  public static void applyEdits(Path roleXml, List<Edit> edits) throws IOException {
    applyEdits(roleXml, edits, Map.of());
  }

  /**
   * Изменяет флаги и права за одну запись файла.
   *
   * @param roleXml описание роли
   * @param edits изменения прав
   * @param flags новые значения флагов в шапке
   */
  public static void applyEdits(Path roleXml, List<Edit> edits, Map<String, Boolean> flags) throws IOException {
    if ((edits == null || edits.isEmpty()) && (flags == null || flags.isEmpty())) {
      return;
    }
    SupportRules.ensureEditable(roleXml);
    Path file = rightsPath(roleXml);
    if (!Files.isRegularFile(file)) {
      throw new IllegalArgumentException("У роли нет файла прав: " + file);
    }
    RightsText source = new RightsText(Files.readString(file, StandardCharsets.UTF_8));
    boolean byDefault = source.flag("setForNewObjects");
    if (flags != null) {
      for (String name : List.of("setForNewObjects", "setForAttributesByDefault", "independentRightsOfChildObjects")) {
        if (flags.get(name) != null) {
          source.setFlag(name, flags.get(name));
        }
      }
      if (flags.get("setForNewObjects") != null) {
        byDefault = flags.get("setForNewObjects");
      }
    }
    Map<String, Map<String, Boolean>> byObject = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    for (Edit edit : edits == null ? List.<Edit>of() : edits) {
      if (edit == null || edit.object == null || edit.right == null) {
        continue;
      }
      byObject.computeIfAbsent(edit.object.trim(), key -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER))
        .put(edit.right.trim(), edit.value);
    }
    for (var entry : byObject.entrySet()) {
      source.edit(entry.getKey(), entry.getValue(), byDefault, List.of(), source::afterBlocks);
    }
    Files.writeString(file, source.updated(), StandardCharsets.UTF_8);
  }
}
