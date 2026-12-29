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

import static io.github.yellowhammer.designerxml.cf.ObjectRights.declaredObjects;

import io.github.yellowhammer.designerxml.Cancellation;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtObjectReader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Права роли: {@code Roles/<Имя>/Ext/Rights.xml}.
 *
 * <p>Файл хранит отличия от умолчания роли: при выключенном «Устанавливать права
 * для новых объектов» записаны выданные права, при включённом - снятые. Правка
 * значения, совпадающего с умолчанием, удаляет запись, иное значение пишется явно;
 * опустевший объект уходит целиком. Так же правит права {@link ObjectRights}.
 */
public final class RoleRightsFile {

  private static final Pattern IDENTIFIER = Pattern.compile("[\\p{L}_][\\p{L}\\p{Nd}_]*");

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

  /** Шаблон ограничения доступа. Имя может включать список параметров. */
  public record Template(String name, String condition) {
  }

  /** Содержимое файла прав. */
  public static final class Dto {
    public boolean setForNewObjects;
    public boolean setForAttributesByDefault;
    public boolean independentRightsOfChildObjects;
    public List<ObjectRights> objects = new ArrayList<>();
    public List<Template> templates = List.of();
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
    out.templates = source.templates();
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
   * Имена реквизитов для показа всех объектов роли. В файле прав есть только отличия от умолчания.
   *
   * @param roleXml описание роли в выгрузке или проекте EDT
   * @return полные имена реквизитов объектов и табличных частей
   * @throws IOException если не удалось прочитать состав конфигурации
   */
  public static List<String> attributeNames(Path roleXml) throws IOException {
    Path configuration = ConfigurationLanguage.configurationFileOf(roleXml);
    return configuration == null ? List.of() : attributesOf(configuration, declaredObjects(configuration).values());
  }

  private static List<String> attributesOf(Path configuration, Iterable<String> owners) throws IOException {
    boolean edt = EdtLayout.isObjectFile(configuration);
    Path root = edt ? configuration.getParent().getParent() : configuration.getParent();
    var version = edt ? null : SupportedSchemaVersions.requireSupported(
      MetaDataObjectHeadReader.readMetaDataObjectVersion(configuration));
    List<String> names = new ArrayList<>();
    for (String owner : owners) {
      Cancellation.checkpoint();
      int dot = owner.indexOf('.');
      String kind = owner.substring(0, dot);
      String name = owner.substring(dot + 1);
      if (!IDENTIFIER.matcher(name).matches() || RoleRightsCatalog.kind(kind) == null) {
        continue;
      }
      if (edt) {
        if (EdtModel.bundled().composition(kind).stream().noneMatch(item -> "attributes".equals(item.feature()))) {
          continue;
        }
        var file = EdtLayout.objectMdo(root, kind, name);
        if (file.isPresent()) {
          var object = EdtObjectReader.read(file.get());
          for (var attribute : object.list("attributes")) {
            names.add(owner + ".Attribute." + attribute.name());
          }
          for (var section : object.list("tabularSections")) {
            for (var attribute : section.list("attributes")) {
              names.add(owner + ".TabularSection." + section.name() + ".Attribute." + attribute.name());
            }
          }
        }
      } else if (ChildObjectKinds.of(version, kind).contains("Attribute")) {
        var file = CfObjectPathResolver.objectXml(root, kind, name);
        if (file.isPresent()) {
          for (var node : ChildNodeNames.rootNodes(Files.readString(file.get()), kind)) {
            if ("Attribute".equals(node.kind())) {
              names.add(owner + ".Attribute." + node.name());
            } else if ("TabularSection".equals(node.kind())) {
              for (var child : node.children()) {
                if ("Attribute".equals(child.kind())) {
                  names.add(owner + ".TabularSection." + node.name() + ".Attribute." + child.name());
                }
              }
            }
          }
        }
      }
    }
    return names;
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
    applyEdits(roleXml, edits, flags, null);
  }

  /** Без списка шаблонов меняются только права и флаги. */
  public static void applyEdits(Path roleXml, List<Edit> edits, Map<String, Boolean> flags,
      List<Template> templates) throws IOException {
    if (templates == null && (edits == null || edits.isEmpty()) && (flags == null || flags.isEmpty())) {
      return;
    }
    if (EdtLayout.isObjectFile(roleXml)) {
      io.github.yellowhammer.edt.EdtSupportRules.ensureEditable(roleXml);
    } else {
      SupportRules.ensureEditable(roleXml);
    }
    Path file = rightsPath(roleXml);
    if (!Files.isRegularFile(file)) {
      throw new IllegalArgumentException("У роли нет файла прав: " + file);
    }
    RightsText source = new RightsText(Files.readString(file, StandardCharsets.UTF_8));
    if (flags != null) {
      for (String name : List.of("setForNewObjects", "setForAttributesByDefault", "independentRightsOfChildObjects")) {
        if (flags.get(name) != null) {
          source.setFlag(name, flags.get(name));
        }
      }
    }
    Map<String, List<Edit>> byObject = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    for (Edit edit : edits == null ? List.<Edit>of() : edits) {
      if (edit == null || edit.object == null || edit.right == null) {
        throw new IllegalArgumentException("Для изменения права нужны объект и имя права.");
      }
      byObject.computeIfAbsent(edit.object.trim(), key -> new ArrayList<>()).add(edit);
    }
    // Отдельный файл роли можно править без конфигурации. В проекте имя нового блока берём из состава.
    Path configuration = ConfigurationLanguage.configurationFileOf(roleXml);
    Map<String, String> declared = null;
    for (var entry : byObject.entrySet()) {
      String object = entry.getKey();
      if (configuration != null && source.block(object) == null) {
        if (declared == null) {
          declared = declaredObjects(configuration);
        }
        // Новые блоки реквизитов сверяем с описанием их владельца.
        String[] parts = object.split("\\.", 3);
        if (parts.length == 3 && !declared.containsKey(object)) {
          String owner = declared.get(parts[0] + "." + parts[1]);
          if (owner != null) {
            for (String attribute : attributesOf(configuration, List.of(owner))) {
              declared.put(attribute, attribute);
            }
          }
        }
        object = declared.get(object);
        if (object == null) {
          throw new IllegalArgumentException("Объект не найден в составе конфигурации: " + entry.getKey());
        }
      }
      editObject(source, object, entry.getValue(), flags, configuration != null);
    }
    if (templates != null) {
      source.setTemplates(templates);
    }
    Files.writeString(file, source.updated(), StandardCharsets.UTF_8);
  }

  private static void editObject(RightsText source, String object, List<Edit> edits, Map<String, Boolean> flags,
                                 boolean inProject) {
    String[] path = object.split("\\.", -1);
    for (String part : path) {
      if (path.length % 2 != 0 || !IDENTIFIER.matcher(part).matches()) {
        throw new IllegalArgumentException("Некорректное имя объекта в правах роли: " + object);
      }
    }
    Map<String, Boolean> changes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    String tag = path[path.length - 2];
    boolean attribute = "Attribute".equalsIgnoreCase(tag);
    if (path.length > 2 && !attribute) {
      RightsText.Block block = source.block(object);
      for (Edit edit : edits) {
        String right = edit.right.trim();
        if (block == null || block.rights().stream().noneMatch(item -> item.name().equalsIgnoreCase(right))) {
          throw new IllegalArgumentException("У подчинённого объекта " + object + " не найдено право " + right + ".");
        }
        changes.put(right, edit.value);
      }
      source.edit(object, changes, null, List.of(), source::afterBlocks);
      return;
    }

    if (attribute && (path.length == 2 || !inProject && source.block(object) == null)) {
      throw new IllegalArgumentException("Реквизит не найден в правах роли: " + object);
    }
    RoleRightsCatalog.Kind kind = RoleRightsCatalog.kind(tag);
    if (kind == null) {
      throw new IllegalArgumentException("У объекта вида " + tag + " нет прав в ролях.");
    }
    for (Edit edit : edits) {
      String right = kind.rights().stream().filter(edit.right.trim()::equalsIgnoreCase).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("У объекта вида " + tag + " нет права " + edit.right + "."));
      kind.change(changes, right, edit.value);
    }
    String flag = attribute ? "setForAttributesByDefault" : "setForNewObjects";
    boolean byDefault = flags != null && flags.get(flag) != null ? flags.get(flag) : source.flag(flag);
    source.edit(object, changes, byDefault, kind.rights(), source::afterBlocks);
  }
}
