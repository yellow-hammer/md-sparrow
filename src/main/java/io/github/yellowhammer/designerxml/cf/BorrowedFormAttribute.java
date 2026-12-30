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
import io.github.yellowhammer.designerxml.staging.WriteSession;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtSupportRules;
import jakarta.xml.bind.JAXBException;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Перенос одного реквизита из основной формы в обе версии формы расширения. */
public final class BorrowedFormAttribute {
  private final boolean edt;
  private final String source;
  private final Element original;
  private final Element attribute;
  private final List<Binding> bindings = new ArrayList<>();
  private final Set<String> paths = new LinkedHashSet<>();

  private record Binding(Element item, Element field, String path) { }
  private record Edit(int start, int end, String text) { }

  private BorrowedFormAttribute(boolean edt, String source, String name) throws IOException {
    this.edt = edt;
    this.source = source;
    original = XmlTextRegions.parse(source);
    if (!"Form".equals(original.local) || original.child("BaseForm") != null) {
      throw new IllegalArgumentException("Укажите форму основной конфигурации.");
    }
    attribute = attributes(original).stream().filter(a -> name.equalsIgnoreCase(name(a))).findFirst()
      .orElseThrow(() -> new IllegalArgumentException("Реквизит не найден в основной форме."));
    collectBindings(original);
  }

  /**
   * Находит существующие файлы расширения, которые могут понадобиться помимо формы, её снимка,
   * владельца и конфигурации. Редактор передаёт их несохранённые версии в общий черновик.
   *
   * @param form путь рабочей формы в расширении
   * @param configuration описание расширения
   * @param main описание основной конфигурации
   * @param name имя реквизита основной формы
   * @return пути относительно каталога исходников расширения
   * @throws IOException при ошибке чтения
   */
  public static List<String> relatedFiles(Path form, Path configuration, Path main, String name) throws IOException {
    boolean edt = EdtLayout.isFormFile(form.toString());
    Path target = root(configuration, edt);
    Path source = root(main, edt);
    var transfer = original(form, target, source, name, edt);
    var dependencies = new BorrowDependencies(configuration, source, target, null, edt);
    return dependencies.relatedFiles(transfer.attribute).stream().map(Path::toString).toList();
  }

  /**
   * Заимствует реквизит с привязками элементов и зависимостями его типа в сеансе записи CLI.
   *
   * @param form содержимое рабочей формы расширения
   * @param configuration описание расширения
   * @param main описание основной конфигурации
   * @param name имя реквизита верхнего уровня
   * @param version версия выгрузки 1C:Конфигуратора, для 1C:EDT не требуется
   * @return идентификатор заимствованного реквизита
   * @throws IOException при ошибке чтения или записи
   * @throws JAXBException при ошибке проверки метаданных
   */
  public static String borrow(Path form, Path configuration, Path main, String name, SchemaVersion version)
      throws IOException, JAXBException {
    if (form.getFileSystem() == FileSystems.getDefault()) {
      try (var session = WriteSession.open()) {
        String id = borrow(session.path(form), session.path(configuration), session.path(main), name, version);
        session.publish();
        return id;
      }
    }
    boolean edt = EdtLayout.isFormFile(form.toString());
    Path target = root(configuration, edt);
    Path source = root(main, edt);
    var transfer = original(form, target, source, name, edt);
    Path relative = target.relativize(form.normalize());
    Path baseFile = form.resolveSibling("BaseForm").resolve("Form.form");
    String current = Files.readString(form);
    Element work = XmlTextRegions.parse(current);
    String saved = edt && Files.isRegularFile(baseFile) ? Files.readString(baseFile) : null;
    Element base = saved == null ? work.child("BaseForm") : XmlTextRegions.parse(saved);
    if (base == null || !"Form".equals(work.local) || edt && !"Form".equals(base.local)) {
      throw new IllegalArgumentException("Заимствовать реквизит можно только в заимствованной форме.");
    }
    if (edt) {
      EdtSupportRules.ensureEditable(configuration);
    } else {
      SupportRules.ensureEditable(form);
    }
    int id = Math.max(transfer.nextId(work), transfer.nextId(base));
    List<Edit> edits = new ArrayList<>();
    transfer.plan(current, work, id, edits);
    String afterBase = null;
    if (edt) {
      List<Edit> baseEdits = new ArrayList<>();
      transfer.plan(saved, base, id, baseEdits);
      afterBase = apply(saved, baseEdits);
    } else {
      transfer.plan(current, base, id, edits);
    }
    String after = apply(current, edits);
    var dependencies = new BorrowDependencies(configuration, source, target, version, edt);
    dependencies.include(transfer.attribute, relative, transfer.paths);
    Element type = transfer.attribute.child("valueType");
    if (edt && type != null && "DynamicList".equals(type.value("types"))) {
      String key = transfer.name(transfer.attribute);
      CatalogNameConstraints.check(key);
      Path settings = relative.getFileSystem().getPath("Attributes", key, "ExtInfo", "ListSettings.dcss");
      Path from = source.resolve(relative).resolveSibling(settings);
      if (Files.isRegularFile(from)) {
        for (Path destination : List.of(form, baseFile)) {
          Path copy = destination.resolveSibling(settings);
          Files.createDirectories(copy.getParent());
          Files.copy(from, copy);
        }
      }
    }
    if (afterBase != null) {
      Files.writeString(baseFile, afterBase);
    }
    Files.writeString(form, after);
    return Integer.toString(id);
  }

  private static BorrowedFormAttribute original(Path form, Path target, Path source, String name, boolean edt)
      throws IOException {
    Path relative = target.relativize(form.normalize());
    if (source.equals(target) || relative.startsWith("..") || relative.getNameCount() < 3
        || !form.getFileName().toString().equals(edt ? "Form.form" : "Form.xml")
        || "BaseForm".equals(form.getParent().getFileName().toString())) {
      throw new IllegalArgumentException("Укажите рабочую форму расширения.");
    }
    return new BorrowedFormAttribute(edt, Files.readString(source.resolve(relative)), name);
  }

  private static Path root(Path config, boolean edt) {
    if (edt != EdtLayout.isObjectFile(config)) {
      throw new IllegalArgumentException("Форматы исходной формы и расширения не совпадают.");
    }
    return edt ? config.getParent().getParent() : config.getParent();
  }

  private List<Element> attributes(Element form) {
    if (edt) {
      return form.children("attributes");
    }
    Element section = form.child("Attributes");
    if (section == null) {
      throw new IllegalArgumentException("В форме нет раздела реквизитов.");
    }
    return section.children("Attribute");
  }

  private String name(Element node) {
    return edt ? node.value("name") : node.attributes.get("name");
  }

  private String id(Element node) {
    return edt ? node.value("id") : node.id;
  }

  private int nextId(Element form) {
    int next = 1_000_001;
    for (Element node : attributes(form)) {
      if (name(attribute).equalsIgnoreCase(name(node))) {
        throw new IllegalArgumentException("В расширении уже есть такой реквизит формы.");
      }
      next = Math.max(next, Math.addExact(Integer.parseInt(id(node)), 1));
    }
    return next;
  }

  private void collectBindings(Element item) {
    for (Element child : item.children) {
      if (child.local.equals(edt ? "attributes" : "Attributes")) {
        continue;
      }
      if (child.local.equals("dataPath") || child.local.endsWith("DataPath")) {
        String path = edt ? child.value("segments") : child.value();
        if (name(attribute).equalsIgnoreCase(path.split("\\.", 2)[0]) && id(item) != null && !id(item).isEmpty()) {
          bindings.add(new Binding(item, child, path));
        }
      } else {
        collectBindings(child);
      }
    }
  }

  private void plan(String xml, Element form, int id, List<Edit> edits) {
    String eol = XmlLines.newline(xml);
    String block = source.substring(attribute.start, attribute.end);
    if (edt) {
      Element key = attribute.child("id");
      block = source.substring(attribute.start, key.openEnd) + id + source.substring(key.closeStart, attribute.end);
    } else {
      block = block.replaceFirst(" id=\"[0-9]+\"", " id=\"" + id + "\"");
    }
    block = sortTypes(block).replace("\r\n", "\n").replace("\n", eol);
    if (edt) {
      List<Element> attrs = attributes(form);
      if (attrs.isEmpty()) {
        int position = form.children.stream().filter(n -> Set.of("formCommands", "parameters", "commandInterface",
          "conditionalAppearance", "extInfo").contains(n.local)).findFirst().map(n -> n.start - 2)
          .orElse(form.closeStart);
        edits.add(new Edit(position, position, "  " + block + eol));
      } else {
        int end = attrs.getLast().end;
        edits.add(new Edit(end, end, eol + "  " + block));
      }
      if ("true".equals(attribute.value("main")) && form.child("extInfo") == null && original.child("extInfo") != null) {
        Element info = original.child("extInfo");
        String extra = source.substring(info.start, info.end);
        for (Element handler : info.children("handlers").reversed()) {
          int[] lines = XmlLines.wholeLines(source, handler.start, handler.end, "handlers");
          extra = extra.substring(0, lines[0] - info.start) + extra.substring(lines[1] - info.start);
        }
        edits.add(new Edit(form.closeStart, form.closeStart, "  " + extra.replace("\r\n", "\n").replace("\n", eol) + eol));
      }
    } else {
      Element section = form.child("Attributes");
      String pad = XmlLines.indentAt(xml, section.start);
      if (form.local.equals("BaseForm")) {
        block = block.replaceAll("(?m)^(?=\\t+<)", "\t");
      }
      String row = pad + "\t" + block + eol;
      if (section.empty()) {
        edits.add(new Edit(section.start, section.end, "<Attributes>" + eol + row + pad + "</Attributes>"));
      } else {
        int pos = section.closeStart - pad.length();
        edits.add(new Edit(pos, pos, row));
      }
    }
    restoreBindings(form, xml, edits);
    if (edt) {
      for (var ns : original.namespaces.entrySet()) {
        String prefix = ns.getKey();
        if (!prefix.isEmpty() && !form.namespaces.containsKey(prefix) && block.contains(prefix + ":")) {
          int pos = form.openEnd - 1;
          edits.add(new Edit(pos, pos, " xmlns:" + prefix + "=\"" + ns.getValue() + "\""));
        }
      }
    }
  }

  /** Упорядочиваем только ссылки самого реквизита. У колонок и настроек свои независимые типы. */
  private String sortTypes(String block) {
    Element type = attribute.child(edt ? "valueType" : "Type");
    if (type == null) {
      return block;
    }
    List<Element> values = type.children(edt ? "types" : "Type");
    if (values.size() < 2 || values.stream().anyMatch(t -> !t.value().contains("."))) {
      return block;
    }
    List<String> sorted = values.stream().map(Element::value).sorted(String.CASE_INSENSITIVE_ORDER).toList();
    StringBuilder result = new StringBuilder(block);
    int delta = block.length() - attribute.end;
    for (int i = values.size() - 1; i >= 0; i--) {
      Element value = values.get(i);
      result.replace(value.openEnd + delta, value.closeStart + delta, sorted.get(i));
    }
    return result.toString();
  }

  private void restoreBindings(Element item, String xml, List<Edit> edits) {
    if (!bindings.isEmpty() && id(item) != null && !id(item).isEmpty()) {
      for (Binding binding : bindings) {
        Element from = binding.item;
        if (!id(item).equals(id(from)) || !item.name.equals(from.name) || !java.util.Objects.equals(item.type, from.type)) {
          continue;
        }
        paths.add(binding.path);
        if (item.child(binding.field.local) != null) {
          continue;
        }
        // Ищем ближайшего оставшегося соседа, так как события и другие привязки могли быть исключены.
        int pos = item.closeStart;
        for (int i = from.children.indexOf(binding.field) + 1; i < from.children.size(); i++) {
          Element next = item.child(from.children.get(i).local);
          if (next != null) {
            pos = next.start;
            break;
          }
        }
        String pad = XmlLines.indentAt(xml, item.start) + (edt ? "  " : "\t");
        String field = source.substring(binding.field.start, binding.field.end);
        String oldPad = XmlLines.indentAt(source, binding.field.start);
        field = field.replace("\r\n", "\n").replace("\n" + oldPad, XmlLines.newline(xml) + pad);
        String text = pad + field + XmlLines.newline(xml);
        if (item.empty()) {
          edits.add(new Edit(item.openEnd - 2, item.end, ">" + XmlLines.newline(xml) + text
            + XmlLines.indentAt(xml, item.start) + "</" + item.name + ">"));
        } else {
          int at = xml.lastIndexOf('\n', pos - 1) + 1;
          edits.add(new Edit(at, at, text));
        }
      }
    }
    for (Element child : item.children) {
      if (!Set.of("BaseForm", "Attributes", "attributes").contains(child.local)) {
        restoreBindings(child, xml, edits);
      }
    }
  }

  private static String apply(String xml, List<Edit> edits) throws IOException {
    StringBuilder result = new StringBuilder(xml);
    // Несколько привязок перед одним соседом вставляем с конца, чтобы сохранить их исходный порядок.
    for (Edit edit : edits.reversed().stream().sorted(Comparator.comparingInt(Edit::start).reversed()).toList()) {
      result.replace(edit.start, edit.end, edit.text);
    }
    String after = result.toString();
    XmlTextRegions.parse(after);
    return after;
  }
}
