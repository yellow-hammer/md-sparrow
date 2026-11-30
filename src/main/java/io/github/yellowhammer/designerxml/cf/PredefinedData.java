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
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtSupportRules;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Дерево предопределённых элементов в выгрузке конфигуратора и исходниках EDT. */
public final class PredefinedData {

  private static final String PREDEF_NS = "http://v8.1c.ru/8.3/xcf/predef";
  private static final String CORE_NS = "http://v8.1c.ru/8.1/data/core";
  private static final String XSI_NS = "http://www.w3.org/2001/XMLSchema-instance";
  private static final Pattern IDENTIFIER = Pattern.compile("[\\p{L}_][\\p{L}\\p{Nd}_]*");
  private static final Pattern INTEGER = Pattern.compile("[0-9]+");

  private PredefinedData() {
  }

  public record Data(String generation, String hierarchy, boolean numericCode, List<Item> items, Options options) {
  }

  /** Идентификаторы не меняются при переименовании и переносе. Пустой parentId — корень. */
  public record Item(String id, String parentId, String name, String code, String description, boolean folder,
                     Account account, Calculation calculation) {
    public Item(String id, String parentId, String name, String code, String description, boolean folder) {
      this(id, parentId, name, code, description, folder, null, null);
    }
  }

  public record Account(String type, boolean offBalance, String order, List<String> flags, List<Subconto> subconto) {
  }

  public record Subconto(String type, boolean turnover, List<String> flags) {
  }

  public record Calculation(boolean actionPeriodIsBase, List<String> displaced, List<String> base, List<String> leading) {
  }

  public record Options(List<String> accountFlags, List<String> subcontoFlags, List<String> subcontoTypes,
                        int maxSubconto, List<String> calculationTypes, List<String> baseCalculationPlans) {
  }

  public record Change(String generation, List<Item> items) {
  }

  private enum Kind {
    Catalog("CatalogPredefinedItems"),
    ChartOfCharacteristicTypes("PlanOfCharacteristicKindPredefinedItems"),
    ChartOfAccounts("ChartOfAccountsPredefinedItems"),
    ChartOfCalculationTypes("CalculationTypePredefinedItems");

    private final String containerType;

    Kind(String containerType) {
      this.containerType = containerType;
    }
  }

  public static Data read(Path object) throws IOException {
    return new Source(object).data();
  }

  public static void write(Path object, SchemaVersion version, Change change) throws IOException {
    Source source = new Source(object);
    if (source.edt) {
      EdtSupportRules.ensureEditable(object);
    } else {
      SupportRules.ensureEditable(object);
    }
    if (change == null || change.items() == null || change.generation() == null) {
      throw new IllegalArgumentException("Укажите версию и список предопределённых элементов.");
    }
    if (!source.generation().equals(change.generation())) {
      throw new IllegalArgumentException("Предопределённые данные изменились на диске. Перечитайте объект.");
    }
    if (source.items().equals(change.items())) {
      return;
    }
    source.write(version, change.items());
  }

  private record Original(Item item, Element node) {
  }

  private static final class Source {
    private final boolean edt;
    private final Kind kind;
    private final Path object;
    private Options options;
    private final Path file;
    private final Element owner;
    private final Map<String, String> objectNamespaces;
    private final Element properties;
    private final Element predefined;
    private final String xml;
    private final String objectXml;
    private final String eol;
    private final String indent;
    private final String hierarchy;
    private final boolean numericCode;
    private final Map<String, Original> originals = new LinkedHashMap<>();

    Source(Path object) throws IOException {
      this.object = object;
      edt = EdtLayout.isObjectFile(object);
      objectXml = Files.readString(object);
      Element root = XmlTextRegions.parse(objectXml);
      objectNamespaces = root.namespaces;
      owner = edt ? root : root.children.stream()
        .filter(node -> MdObjectXmlRegions.MD_CLASSES.equals(node.namespace))
        .findFirst().orElseThrow(() -> new IOException("В файле нет объекта метаданных."));
      try {
        kind = Kind.valueOf(owner.local);
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException("У этого вида объекта нет предопределённых данных.");
      }
      properties = edt ? owner : owner.child("Properties");
      if (properties == null) {
        throw new IOException("В файле нет свойств объекта.");
      }
      boolean hierarchical = bool(properties.value(tag("Hierarchical")));
      hierarchy = switch (kind) {
        case ChartOfAccounts -> "items";
        case ChartOfCalculationTypes -> "none";
        case ChartOfCharacteristicTypes -> hierarchical ? "folders" : "none";
        case Catalog -> !hierarchical ? "none"
          : "HierarchyOfItems".equals(properties.value(tag("HierarchyType"))) ? "items" : "folders";
      };
      numericCode = kind == Kind.Catalog && "Number".equals(properties.value(tag("CodeType")));
      if (edt) {
        file = object;
        xml = objectXml;
        predefined = owner.child("predefined");
      } else {
        String name = object.getFileName().toString().replaceFirst("(?i)[.]xml$", "");
        file = object.resolveSibling(name).resolve("Ext").resolve("Predefined.xml");
        boolean exists = Files.exists(file);
        xml = exists ? Files.readString(file) : "";
        predefined = exists ? XmlTextRegions.parse(xml) : null;
        if (predefined != null && (!predefined.local.equals("PredefinedData") || !PREDEF_NS.equals(predefined.namespace))) {
          throw new IOException("Файл Predefined.xml не содержит предопределённых данных.");
        }
      }
      eol = xml.isEmpty() ? "\r\n" : XmlGranularPatch.fileEol(xml);
      indent = edt ? "  " : "\t";
      if (predefined != null) {
        readItems(predefined, edt ? "items" : "Item", "");
      }
    }

    private void readItems(Element parent, String childTag, String parentId) throws IOException {
      for (Element node : parent.children(childTag)) {
        String id = node.id;
        if (id == null || id.isBlank()) {
          throw new IOException("У предопределённого элемента отсутствует идентификатор.");
        }
        Element code = node.child(tag("Code"));
        Element value = code == null ? null : code.child("value");
        Item item = new Item(id, parentId, node.value(tag("Name")),
          value != null ? value.value() : code == null ? "" : code.value(),
          node.value(tag("Description")), bool(node.value(tag("IsFolder"))),
          kind == Kind.ChartOfAccounts ? readAccount(node) : null,
          kind == Kind.ChartOfCalculationTypes ? readCalculation(node) : null);
        if (originals.putIfAbsent(id, new Original(item, node)) != null) {
          throw new IOException("Повторяется идентификатор предопределённого элемента: " + id);
        }
        if (edt) {
          readItems(node, kind == Kind.ChartOfAccounts ? "childItems" : "content", id);
        } else {
          for (Element children : node.children("ChildItems")) {
            readItems(children, "Item", id);
          }
        }
      }
    }

    private String tag(String designerTag) {
      return edt ? designerTag.substring(0, 1).toLowerCase(Locale.ROOT) + designerTag.substring(1) : designerTag;
    }

    String generation() {
      String text = predefined == null ? "" : xml.substring(predefined.start, predefined.end);
      return XmlTextRegions.generation(kind + "\n" + text);
    }

    Data data() {
      return new Data(generation(), hierarchy, numericCode, items(),
        kind == Kind.ChartOfAccounts || kind == Kind.ChartOfCalculationTypes ? options() : null);
    }

    List<Item> items() {
      return originals.values().stream().map(Original::item).toList();
    }

    private Account readAccount(Element node) {
      var dimensions = nested(node, "ExtDimensionTypes", "ExtDimensionType");
      return new Account(accountType(node.value(tag("AccountType"))), bool(node.value(tag("OffBalance"))),
        node.value(tag("Order")), readFlags(node, "AccountingFlags"), dimensions.stream().map(dimension -> new Subconto(
          edt ? dimension.value("characteristicType") : dimension.attributes.getOrDefault("name", ""),
          bool(dimension.value(tag("Turnover"))), readFlags(dimension, edt ? "ExtDimensionAccountingFlags" : "AccountingFlags")
        )).toList());
    }

    private String accountType(String value) {
      return value.isEmpty() ? "Active" : value;
    }

    private List<String> readFlags(Element node, String group) {
      return edt ? node.children(tag(group)).stream().map(Element::value).toList()
        : nested(node, group, "Flag").stream().filter(entry -> bool(entry.value()))
          .map(entry -> entry.attributes.getOrDefault("ref", "")).toList();
    }

    private Calculation readCalculation(Element node) {
      return new Calculation(bool(node.value(tag("ActionPeriodIsBase"))), calculationRefs(node, "Displaced"),
        calculationRefs(node, "Base"), calculationRefs(node, "Leading"));
    }

    private List<String> calculationRefs(Element node, String group) {
      return nested(node, group, "CalculationType").stream().map(Element::value).toList();
    }

    private List<Element> nested(Element node, String group, String child) {
      var entries = node.children(tag(group));
      return edt ? entries : entries.stream().flatMap(entry -> entry.children(child).stream()).toList();
    }

    private Options options() {
      if (options == null) {
        var availableSubconto = new ArrayList<String>();
        var availableCalculation = new ArrayList<String>();
        var basePlans = new ArrayList<String>();
        int limit = -1;
        if (kind == Kind.ChartOfAccounts) {
          String plan = properties.value(tag("ExtDimensionTypes"));
          relatedObject(plan).ifPresent(path -> addReferences(path, plan, availableSubconto));
          try {
            limit = Integer.parseInt(properties.value(tag("MaxExtDimensionCount")));
          } catch (NumberFormatException ignored) {
            // В минимальной выгрузке свойство может отсутствовать.
          }
        } else if (kind == Kind.ChartOfCalculationTypes) {
          basePlans.addAll(nested(properties, "BaseCalculationTypes", "Item").stream().map(Element::value).toList());
          Path root = sourceRoot();
          Path charts = root == null ? null : root.resolve("ChartsOfCalculationTypes");
          if (charts != null && Files.isDirectory(charts)) {
            try (var paths = Files.list(charts)) {
              for (Path entry : paths.sorted().toList()) {
                String filename = entry.getFileName().toString();
                if (edt ? !Files.isDirectory(entry) : !filename.endsWith(".xml")) {
                  continue;
                }
                String name = edt ? filename : filename.substring(0, filename.length() - 4);
                if (!name.equals(properties.value(tag("Name")))) {
                  String plan = "ChartOfCalculationTypes." + name;
                  relatedObject(plan).ifPresent(path -> addReferences(path, plan, availableCalculation));
                }
              }
            } catch (IOException ignored) {
              // Сохраняемые ссылки уже включены в строки, даже если соседний план недоступен.
            }
          }
        }
        options = new Options(declaredFlags("AccountingFlag"), declaredFlags("ExtDimensionAccountingFlag"),
          availableSubconto, limit, availableCalculation, basePlans);
      }
      return options;
    }

    private List<String> declaredFlags(String flagKind) {
      if (kind != Kind.ChartOfAccounts) {
        return List.of();
      }
      Element children = edt ? owner : owner.child("ChildObjects");
      if (children == null) {
        return List.of();
      }
      String prefix = "ChartOfAccounts." + properties.value(tag("Name")) + "." + flagKind + ".";
      return children.children(edt ? tag(flagKind) + "s" : flagKind).stream()
        .map(flag -> edt ? flag : flag.child("Properties")).filter(java.util.Objects::nonNull)
        .map(flag -> flag.value(tag("Name"))).filter(name -> !name.isEmpty()).map(name -> prefix + name).toList();
    }

    private Path sourceRoot() {
      try {
        return ObjectRights.target(object).sourceRoot();
      } catch (IOException | IllegalArgumentException ignored) {
        return null;
      }
    }

    private java.util.Optional<Path> relatedObject(String ref) {
      String[] parts = ref.split("[.]", -1);
      Path root = sourceRoot();
      if (root == null || parts.length != 2 || !IDENTIFIER.matcher(parts[1]).matches()) {
        return java.util.Optional.empty();
      }
      try {
        return edt ? EdtLayout.objectMdo(root, parts[0], parts[1]) : CfObjectPathResolver.objectXml(root, parts[0], parts[1]);
      } catch (IOException | IllegalArgumentException ignored) {
        return java.util.Optional.empty();
      }
    }

    private static void addReferences(Path file, String plan, List<String> out) {
      try {
        for (Item item : new Source(file).items()) {
          if (!item.folder()) {
            out.add(plan + "." + item.name());
          }
        }
      } catch (IOException | IllegalArgumentException ignored) {
        // Недоступные эталоны не мешают редактировать уже существующие строки.
      }
    }

    private void validateDetails(Item item, Item before) {
      if (item.calculation() != null && kind != Kind.ChartOfCalculationTypes) {
        throw new IllegalArgumentException("Связи можно указать только для вида расчёта.");
      }
      Account account = item.account();
      if (account != null) {
        if (kind != Kind.ChartOfAccounts || account.type() == null || !Set.of("Active", "Passive", "ActivePassive").contains(account.type())
          || account.order() == null || account.subconto() == null) {
          throw new IllegalArgumentException("Некорректные параметры счёта «" + item.name() + "».");
        }
        Account old = before == null ? null : before.account();
        if (account.equals(old)) {
          return;
        }
        Options candidates = options();
        if (old == null || !old.flags().equals(account.flags())) {
          checkReferences(account.flags(), candidates.accountFlags(), old == null ? List.of() : old.flags());
        }
        if (old != null && account.subconto().equals(old.subconto())) {
          return;
        }
        if (candidates.maxSubconto() >= 0 && account.subconto().size() > candidates.maxSubconto()) {
          throw new IllegalArgumentException("Превышено количество субконто счёта «" + item.name() + "».");
        }
        var previous = old == null ? List.<Subconto>of() : old.subconto();
        if (account.subconto().stream().anyMatch(value -> value == null || value.type() == null)) {
          throw new IllegalArgumentException("Укажите вид субконто.");
        }
        checkReferences(account.subconto().stream().map(Subconto::type).toList(), candidates.subcontoTypes(),
          previous.stream().map(Subconto::type).toList());
        for (Subconto value : account.subconto()) {
          var oldFlags = previous.stream().filter(candidate -> candidate.type().equals(value.type())).findFirst()
            .map(Subconto::flags).orElse(List.of());
          checkReferences(value.flags(), candidates.subcontoFlags(), oldFlags);
        }
      }

    }

    private static void checkReferences(List<String> actual, List<String> allowed, List<String> previous) {
      var known = new HashSet<>(allowed);
      known.addAll(previous);
      var seen = new HashSet<String>();
      if (actual == null || actual.stream().anyMatch(ref -> ref == null || ref.isBlank() || !known.contains(ref) || !seen.add(ref))) {
        throw new IllegalArgumentException("Указана неизвестная или повторяющаяся ссылка в предопределённых данных.");
      }
    }

    private void validate(List<Item> items, Map<String, Item> byId) {
      Map<String, String> names = new HashMap<>();
      for (Item item : items) {
        if (item == null || item.id() == null || item.parentId() == null || item.name() == null
          || item.code() == null || item.description() == null) {
          throw new IllegalArgumentException("Не заполнены поля предопределённого элемента.");
        }
        Original old = originals.get(item.id());
        if (old == null) {
          try {
            if (!UUID.fromString(item.id()).toString().equals(item.id())) {
              throw new IllegalArgumentException();
            }
          } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Некорректный идентификатор предопределённого элемента.");
          }
        }
        if (byId.putIfAbsent(item.id(), item) != null) {
          throw new IllegalArgumentException("Предопределённый элемент указан несколько раз: " + item.name());
        }
        Item before = old == null ? null : old.item();
        validateDetails(item, before);
        if ((before == null || !before.name().equals(item.name())) && !IDENTIFIER.matcher(item.name()).matches()) {
          throw new IllegalArgumentException("Некорректное имя предопределённого элемента: " + item.name());
        }
        if (names.putIfAbsent(item.name().toLowerCase(Locale.ROOT), item.id()) != null) {
          throw new IllegalArgumentException("Повторяется имя предопределённого элемента: " + item.name());
        }
        if (numericCode && !item.code().isEmpty() && (before == null || !before.code().equals(item.code()))
          && !INTEGER.matcher(item.code()).matches()) {
          throw new IllegalArgumentException("Код должен содержать только цифры: " + item.name());
        }
        if (item.folder() && !hierarchy.equals("folders") && (before == null || !before.folder())) {
          throw new IllegalArgumentException("У этого объекта нельзя создавать группы.");
        }
      }
      Map<String, Boolean> visited = new HashMap<>();
      for (Item item : items) {
        if (!item.parentId().isEmpty()) {
          Item parent = byId.get(item.parentId());
          if (parent == null || hierarchy.equals("none") || (hierarchy.equals("folders") && !parent.folder())) {
            throw new IllegalArgumentException("Недопустимый родитель элемента: " + item.name());
          }
        }
        visit(item, byId, visited);
        if (item.calculation() != null) {
          calculationForWrite(item, byId);
        }
      }
    }

    private void visit(Item item, Map<String, Item> byId, Map<String, Boolean> visited) {
      Boolean state = visited.putIfAbsent(item.id(), false);
      if (Boolean.FALSE.equals(state)) {
        throw new IllegalArgumentException("Элемент нельзя перенести в самого себя или в его потомка: " + item.name());
      }
      if (state == null) {
        Item parent = byId.get(item.parentId());
        if (parent != null) {
          visit(parent, byId, visited);
        }
        visited.put(item.id(), true);
      }
    }

    void write(SchemaVersion version, List<Item> items) throws IOException {
      Map<String, Item> byId = new HashMap<>();
      validate(items, byId);
      if (!edt && items.isEmpty()) {
        Files.deleteIfExists(file);
        return;
      }
      Map<String, List<Item>> byParent = new HashMap<>();
      for (Item item : items) {
        byParent.computeIfAbsent(item.parentId(), key -> new ArrayList<>()).add(item);
      }
      String updated;
      if (predefined != null) {
        List<XmlGranularPatch.Replacement> changes = new ArrayList<>();
        if (edt && items.isEmpty()) {
          changes.add(removal(predefined));
        } else {
          fill(predefined, edt ? "items" : "Item", "", byId, byParent, changes, true);
        }
        updated = XmlGranularPatch.apply(xml, changes);
      } else if (edt) {
        List<XmlGranularPatch.Replacement> changes = new ArrayList<>();
        Element next = owner.children.stream()
          .filter(node -> List.of("editType", "choiceMode", "attributes", "tabularSections", "forms",
            "commands", "templates").contains(node.local)).findFirst().orElse(null);
        String block = newContainer("predefined", "items", "", indent, byId, byParent);
        if (next == null) {
          append(owner, block, changes);
        } else {
          int pos = next.start - indentation(next.start).length();
          changes.add(new XmlGranularPatch.Replacement(pos, pos, block.substring(eol.length()) + eol));
        }
        updated = XmlGranularPatch.apply(xml, changes);
      } else {
        String header = "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + eol
          + "<PredefinedData xmlns=\"" + PREDEF_NS + "\" xmlns:v8=\"" + CORE_NS
          + "\" xmlns:xr=\"http://v8.1c.ru/8.3/xcf/readable\" xmlns:xs=\"http://www.w3.org/2001/XMLSchema\""
          + " xmlns:xsi=\"" + XSI_NS + "\" xsi:type=\"" + kind.containerType
          + "\" version=\"" + version.metadataObjectVersionAttribute() + "\">";
        updated = header + newItems("Item", "", indent, byId, byParent) + eol + "</PredefinedData>";
        Files.createDirectories(file.getParent());
      }
      if (!updated.equals(xml)) {
        XmlTextRegions.parse(updated);
        Files.writeString(file, updated);
      }
    }

    private void fill(Element parent, String childTag, String parentId, Map<String, Item> byId,
                      Map<String, List<Item>> byParent, List<XmlGranularPatch.Replacement> changes,
                      boolean appendNew) {
      for (Element node : parent.children(childTag)) {
        Item item = byId.get(node.id);
        if (item == null || !parentId.equals(item.parentId())) {
          changes.add(removal(node));
        } else {
          patchItem(node, item, byId, byParent, changes);
        }
      }
      if (!appendNew) {
        return;
      }
      String childIndent = indentation(parent.start) + indent;
      StringBuilder additions = new StringBuilder();
      for (Item item : byParent.getOrDefault(parentId, List.of())) {
        Original original = originals.get(item.id());
        if (original == null || !parentId.equals(original.item().parentId())) {
          additions.append(eol).append(childIndent).append(renderItem(childTag, item, childIndent, byId, byParent));
        }
      }
      append(parent, additions.toString(), changes);
    }

    private void patchItem(Element node, Item item, Map<String, Item> byId, Map<String, List<Item>> byParent,
                           List<XmlGranularPatch.Replacement> changes) {
      Item old = originals.get(item.id()).item();
      StringBuilder insertions = new StringBuilder();
      replaceValue(node, tag("Name"), old.name(), item.name(), changes, insertions);
      replaceValue(node, tag("Description"), old.description(), item.description(), changes, insertions);
      if (!old.code().equals(item.code())) {
        Element code = node.child(tag("Code"));
        Element value = code == null ? null : code.child("value");
        if (value != null) {
          changes.add(replaceText(value, item.code()));
        } else if (code != null) {
          if (code.empty() && edt && typedCode()) {
            changes.add(new XmlGranularPatch.Replacement(code.start, code.end, newCode(item.code(), indentation(code.start))));
          } else {
            changes.add(replaceText(code, item.code()));
          }
        } else {
          String offset = indentation(node.start) + indent;
          insertions.append(eol).append(offset).append(newCode(item.code(), offset));
        }
      }
      if (old.folder() != item.folder()) {
        replaceValue(node, tag("IsFolder"), Boolean.toString(old.folder()), Boolean.toString(item.folder()),
          changes, insertions);
      }
      if (!insertions.isEmpty()) {
        changes.add(new XmlGranularPatch.Replacement(node.openEnd, node.openEnd, insertions.toString()));
      }
      if (item.account() != null) {
        patchAccount(node, old.account(), item.account(), changes);
      }
      if (kind == Kind.ChartOfCalculationTypes) {
        if (item.calculation() == null) {
          patchCalculationRefs(node, byId, changes);
        } else {
          patchCalculation(node, old.calculation(), calculationForWrite(item, byId), changes);
        }
      }
      if (edt) {
        fill(node, kind == Kind.ChartOfAccounts ? "childItems" : "content", item.id(), byId, byParent, changes, true);
      } else {
        List<Element> children = node.children("ChildItems");
        if (children.isEmpty()) {
          if (byParent.containsKey(item.id())) {
            append(node, newContainer("ChildItems", "Item", item.id(), indentation(node.start) + indent,
              byId, byParent), changes);
          }
        } else {
          for (int i = 0; i < children.size(); i++) {
            Element container = children.get(i);
            boolean last = i == children.size() - 1;
            boolean keepsItems = container.children.stream().anyMatch(child -> {
              Item updated = byId.get(child.id);
              return !child.local.equals("Item") || (updated != null && item.id().equals(updated.parentId()));
            });
            if (!keepsItems && (!last || !byParent.containsKey(item.id()))) {
              changes.add(removal(container));
            } else {
              fill(container, "Item", item.id(), byId, byParent, changes, last);
            }
          }
        }
      }
    }

    private static final List<String> ACCOUNT_FIELDS =
      List.of("AccountType", "OffBalance", "Order", "AccountingFlags", "ExtDimensionTypes", "ChildItems");
    private static final List<String> CALCULATION_FIELDS = List.of("ActionPeriodIsBase", "Displaced", "Base", "Leading");

    private void patchAccount(Element node, Account old, Account account, List<XmlGranularPatch.Replacement> changes) {
      String offset = indentation(node.start) + indent;
      patchGroup(node, "AccountType", old.type().equals(account.type()),
        List.of(textElement(tag("AccountType"), account.type())), ACCOUNT_FIELDS, changes);
      patchGroup(node, "OffBalance", old.offBalance() == account.offBalance(),
        List.of(textElement(tag("OffBalance"), Boolean.toString(account.offBalance()))), ACCOUNT_FIELDS, changes);
      patchGroup(node, "Order", old.order().equals(account.order()),
        List.of(textElement(tag("Order"), account.order())), ACCOUNT_FIELDS, changes);
      patchGroup(node, "AccountingFlags", old.flags().equals(account.flags()),
        flagsMarkup(account.flags(), "AccountingFlags", options().accountFlags(), offset), ACCOUNT_FIELDS, changes);
      if (!old.subconto().equals(account.subconto())) {
        patchGroup(node, "ExtDimensionTypes", false, subcontoMarkup(account.subconto(), offset), ACCOUNT_FIELDS, changes);
      }
    }

    private Calculation calculationForWrite(Item item, Map<String, Item> byId) {
      Calculation value = item.calculation();
      Original previous = originals.get(item.id());
      Calculation old = previous == null ? new Calculation(false, List.of(), List.of(), List.of()) : previous.item().calculation();
      return new Calculation(value.actionPeriodIsBase(),
        resolveCalculationRefs(item, value.displaced(), old.displaced(), "Displaced", byId),
        resolveCalculationRefs(item, value.base(), old.base(), "Base", byId),
        resolveCalculationRefs(item, value.leading(), old.leading(), "Leading", byId));
    }

    private List<String> resolveCalculationRefs(Item item, List<String> refs, List<String> previous,
                                                String group, Map<String, Item> byId) {
      if (refs == null) {
        throw new IllegalArgumentException("Не задан список связанных видов расчёта.");
      }
      String plan = "ChartOfCalculationTypes." + properties.value(tag("Name"));
      String prefix = plan + ".";
      var resolved = new ArrayList<String>();
      var seen = new HashSet<String>();
      for (String ref : refs) {
        if (ref == null || ref.isBlank()) {
          throw new IllegalArgumentException("Не указан связанный вид расчёта.");
        }
        Item local = null;
        if (ref.startsWith("id:")) {
          local = byId.get(ref.substring(3));
          if (local == null) {
            throw new IllegalArgumentException("Связанный вид расчёта удалён.");
          }
        } else if (ref.startsWith(prefix)) {
          String name = ref.substring(prefix.length());
          Original original = originals.values().stream().filter(row -> row.item().name().equals(name))
            .findFirst().orElse(null);
          if (original != null) {
            local = byId.get(original.item().id());
            if (local == null) {
              throw new IllegalArgumentException("На вид расчёта «" + name + "» ссылаются другие предопределённые виды.");
            }
          } else {
            local = byId.values().stream().filter(candidate -> candidate.name().equals(name)).findFirst().orElse(null);
          }
        }
        String value = local == null ? ref : prefix + local.name();
        boolean allowedLocal = local != null && (!group.equals("Base") || options().baseCalculationPlans().contains(plan));
        boolean known = allowedLocal || previous.contains(ref) || allowedExternalCalculation(ref, group);
        boolean duplicate = !seen.add(value);
        if (!known || duplicate && !refs.equals(previous) || local != null && local.id().equals(item.id()) && !previous.contains(ref)) {
          throw new IllegalArgumentException("Недопустимая или повторяющаяся связь вида расчёта: " + ref);
        }
        resolved.add(value);
      }
      return resolved;
    }

    private boolean allowedExternalCalculation(String ref, String group) {
      if (group.equals("Displaced") || !options().calculationTypes().contains(ref)) {
        return false;
      }
      return !group.equals("Base") || options().baseCalculationPlans().contains(ref.substring(0, ref.lastIndexOf('.')));
    }

    private void patchCalculation(Element node, Calculation old, Calculation value,
                                  List<XmlGranularPatch.Replacement> changes) {
      String offset = indentation(node.start) + indent;
      patchGroup(node, "ActionPeriodIsBase", old.actionPeriodIsBase() == value.actionPeriodIsBase(),
        List.of(textElement(tag("ActionPeriodIsBase"), Boolean.toString(value.actionPeriodIsBase()))),
        CALCULATION_FIELDS, changes);
      patchGroup(node, "Displaced", old.displaced().equals(value.displaced()),
        calculationMarkup("Displaced", value.displaced(), offset), CALCULATION_FIELDS, changes);
      patchGroup(node, "Base", old.base().equals(value.base()),
        calculationMarkup("Base", value.base(), offset), CALCULATION_FIELDS, changes);
      patchGroup(node, "Leading", old.leading().equals(value.leading()),
        calculationMarkup("Leading", value.leading(), offset), CALCULATION_FIELDS, changes);
    }

    private void patchGroup(Element node, String group, boolean unchanged, List<String> markup, List<String> order,
                            List<XmlGranularPatch.Replacement> changes) {
      if (unchanged) {
        return;
      }
      var old = node.children(tag(group));
      String offset = indentation(node.start) + indent;
      String separator = eol + offset;
      if (old.isEmpty()) {
        if (markup.isEmpty()) {
          return;
        }
        var nextFields = order.subList(order.indexOf(group) + 1, order.size()).stream().map(this::tag).toList();
        var next = node.children.stream().filter(child -> nextFields.contains(child.local)).findFirst();
        String inserted = String.join(separator, markup);
        if (next.isPresent()) {
          int start = next.get().start;
          // Вставка у начала строки переживает замену или удаление следующего узла.
          int pos = start - indentation(start).length();
          String text = pos < start ? offset + inserted + eol : inserted + eol + offset;
          changes.add(new XmlGranularPatch.Replacement(pos, pos, text));
        } else {
          append(node, separator + inserted, changes);
        }
      } else if (markup.isEmpty()) {
        old.forEach(entry -> changes.add(removal(entry)));
      } else {
        var first = old.getFirst();
        changes.add(new XmlGranularPatch.Replacement(first.start, first.end, String.join(separator, markup)));
        old.subList(1, old.size()).forEach(entry -> changes.add(removal(entry)));
      }
    }

    private List<String> flagsMarkup(List<String> enabled, String group, List<String> declared, String offset) {
      if (edt) {
        return enabled.stream().map(ref -> textElement(tag(group), ref)).toList();
      }
      var refs = new LinkedHashSet<>(declared);
      refs.addAll(enabled);
      var flags = refs.stream().map(ref -> "<Flag ref=\"" + attribute(ref) + "\">"
        + enabled.contains(ref) + "</Flag>").toList();
      return flags.isEmpty() ? List.of() : List.of(block(group, offset, flags));
    }

    private List<String> subcontoMarkup(List<Subconto> values, String offset) {
      var entries = new ArrayList<String>();
      for (Subconto value : values) {
        var fields = new ArrayList<String>();
        if (edt) {
          fields.add(textElement("characteristicType", value.type()));
        }
        if (!edt || value.turnover()) {
          fields.add(textElement(tag("Turnover"), Boolean.toString(value.turnover())));
        }
        fields.addAll(flagsMarkup(value.flags(), edt ? "ExtDimensionAccountingFlags" : "AccountingFlags",
          options().subcontoFlags(), offset + indent.repeat(edt ? 1 : 2)));
        entries.add(edt ? block("extDimensionTypes", offset, fields)
          : block("ExtDimensionType", " name=\"" + attribute(value.type()) + "\"", offset + indent, fields));
      }
      return edt || entries.isEmpty() ? entries : List.of(block("ExtDimensionTypes", offset, entries));
    }

    private List<String> calculationMarkup(String group, List<String> refs, String offset) {
      return edt ? refs.stream().map(ref -> textElement(tag(group), ref)).toList()
        : refs.isEmpty() ? List.of() : List.of(block(group, offset,
          refs.stream().map(ref -> textElement("CalculationType", ref)).toList()));
    }

    private String block(String tag, String offset, List<String> entries) {
      return block(tag, "", offset, entries);
    }

    private String block(String tag, String attributes, String offset, List<String> entries) {
      String separator = eol + offset + indent;
      return "<" + tag + attributes + ">" + separator + String.join(separator, entries) + eol + offset + "</" + tag + ">";
    }

    private static String attribute(String value) {
      return escape(value).replace("\"", "&quot;");
    }

    /** Ведущие, базовые и вытесняющие виды ссылаются на имя элемента того же плана. */
    private void patchCalculationRefs(Element node, Map<String, Item> items,
                                      List<XmlGranularPatch.Replacement> changes) {
      String prefix = "ChartOfCalculationTypes." + properties.value(tag("Name")) + ".";
      for (String group : List.of("Leading", "Base", "Displaced")) {
        for (Element entry : node.children(tag(group))) {
          List<Element> refs = edt ? List.of(entry) : entry.children("CalculationType");
          for (Element ref : refs) {
            String value = ref.value();
            if (!value.startsWith(prefix)) {
              continue;
            }
            String name = value.substring(prefix.length());
            Original original = originals.values().stream().filter(row -> row.item().name().equals(name))
              .findFirst().orElse(null);
            if (original == null) {
              continue;
            }
            Item updated = items.get(original.item().id());
            if (updated == null) {
              throw new IllegalArgumentException("На вид расчёта «" + name + "» ссылаются другие предопределённые виды.");
            }
            if (!updated.name().equals(name)) {
              changes.add(replaceText(ref, prefix + updated.name()));
            }
          }
        }
      }
    }

    private void replaceValue(Element node, String tag, String old, String value,
                              List<XmlGranularPatch.Replacement> changes, StringBuilder insertions) {
      if (old.equals(value)) {
        return;
      }
      Element element = node.child(tag);
      if (element != null) {
        changes.add(replaceText(element, value));
      } else {
        insertions.append(eol).append(indentation(node.start)).append(indent).append(textElement(tag, value));
      }
    }

    private String renderItem(String childTag, Item item, String childIndent, Map<String, Item> byId,
                              Map<String, List<Item>> byParent) {
      Original original = originals.get(item.id());
      if (original != null) {
        Element node = original.node();
        List<XmlGranularPatch.Replacement> changes = new ArrayList<>();
        patchItem(node, item, byId, byParent, changes);
        String opening = xml.substring(node.start, node.openEnd).replaceFirst(
          "^<" + Pattern.quote(node.name) + "(?=[\\s>])", "<" + childTag);
        changes.add(new XmlGranularPatch.Replacement(node.start, node.openEnd, opening));
        changes.add(new XmlGranularPatch.Replacement(node.closeStart, node.end, "</" + childTag + ">"));
        String rendered = XmlGranularPatch.apply(xml.substring(node.start, node.end), changes.stream()
          .map(change -> new XmlGranularPatch.Replacement(change.start() - node.start, change.end() - node.start,
            change.text())).toList());
        String oldIndent = indentation(node.start);
        return rendered.replaceAll("(?m)^" + Pattern.quote(oldIndent) + "(?=[\\t ]*<)",
          java.util.regex.Matcher.quoteReplacement(childIndent));
      }
      String offset = childIndent + indent;
      StringBuilder result = new StringBuilder("<").append(childTag).append(" id=\"").append(item.id()).append("\">");
      result.append(eol).append(offset).append(textElement(tag("Name"), item.name()));
      if (edt) {
        result.append(eol).append(offset).append(textElement("description", item.description()));
      }
      result.append(eol).append(offset).append(newCode(item.code(), offset));
      if (!edt) {
        result.append(eol).append(offset).append(textElement("Description", item.description()));
      }
      switch (kind) {
        case ChartOfCharacteristicTypes -> {
          Element type = properties.child(tag("Type"));
          if (type != null) {
            result.append(eol).append(offset).append(xmlType(type, offset));
          } else if (!edt) {
            result.append(eol).append(offset).append("<Type/>");
          }
        }
        case ChartOfAccounts -> {
          Account account = item.account();
          result.append(eol).append(offset).append(textElement(tag("AccountType"), account == null ? "Active" : account.type()));
          if (!edt || account != null && account.offBalance()) {
            result.append(eol).append(offset).append(textElement(tag("OffBalance"), Boolean.toString(account != null && account.offBalance())));
          }
          result.append(eol).append(offset).append(textElement(tag("Order"), account == null ? item.code() : account.order()));
          if (account != null) {
            for (String entry : flagsMarkup(account.flags(), "AccountingFlags", options().accountFlags(), offset)) {
              result.append(eol).append(offset).append(entry);
            }
            for (String entry : subcontoMarkup(account.subconto(), offset)) {
              result.append(eol).append(offset).append(entry);
            }
          }
        }
        case ChartOfCalculationTypes -> {
          Calculation calculation = item.calculation() == null ? null : calculationForWrite(item, byId);
          if (!edt || calculation != null && calculation.actionPeriodIsBase()) {
            result.append(eol).append(offset).append(textElement(tag("ActionPeriodIsBase"),
              Boolean.toString(calculation != null && calculation.actionPeriodIsBase())));
          }
          if (calculation != null) {
            var entries = new ArrayList<>(calculationMarkup("Displaced", calculation.displaced(), offset));
            entries.addAll(calculationMarkup("Base", calculation.base(), offset));
            entries.addAll(calculationMarkup("Leading", calculation.leading(), offset));
            for (String entry : entries) {
              result.append(eol).append(offset).append(entry);
            }
          }
        }
        default -> { }
      }
      if (kind == Kind.Catalog || kind == Kind.ChartOfCharacteristicTypes) {
        if (!edt || item.folder()) {
          result.append(eol).append(offset).append(textElement(tag("IsFolder"), Boolean.toString(item.folder())));
        }
      }
      if (edt) {
        result.append(newItems(kind == Kind.ChartOfAccounts ? "childItems" : "content",
          item.id(), offset, byId, byParent));
      } else if (byParent.containsKey(item.id())) {
        result.append(newContainer("ChildItems", "Item", item.id(), offset, byId, byParent));
      }
      return result.append(eol).append(childIndent).append("</").append(childTag).append('>').toString();
    }

    private String xmlType(Element type, String offset) {
      String original = objectXml.substring(type.start, type.end);
      if (!edt) {
        // Тип может ссылаться на пространства имён, объявленные у корня описания объекта.
        StringBuilder declarations = new StringBuilder();
        objectNamespaces.forEach((prefix, uri) -> {
          if (!prefix.isEmpty() && !type.namespaces.containsKey(prefix) && original.contains(prefix + ":")) {
            declarations.append(" xmlns:").append(prefix).append("=\"").append(uri).append('"');
          }
        });
        int nameEnd = 1 + type.name.length();
        return original.substring(0, nameEnd) + declarations + original.substring(nameEnd);
      }
      return XmlGranularPatch.formatInsertion(xml, offset, original).stripLeading();
    }

    private boolean typedCode() {
      return kind == Kind.Catalog || kind == Kind.ChartOfCalculationTypes;
    }

    private String newCode(String code, String offset) {
      if (!edt || !typedCode()) {
        return textElement(tag("Code"), code);
      }
      String type = numericCode && !code.isEmpty() ? "NumberValue" : "StringValue";
      return "<code xmlns:xsi=\"" + XSI_NS + "\" xmlns:core=\"" + CORE_NS + "\" xsi:type=\"core:"
        + type + "\">" + eol + offset + indent + "<value>" + escape(code) + "</value>" + eol + offset + "</code>";
    }

    private String newContainer(String tag, String childTag, String parentId, String offset,
                                Map<String, Item> byId, Map<String, List<Item>> byParent) {
      return eol + offset + "<" + tag + ">" + newItems(childTag, parentId, offset + indent, byId, byParent)
        + eol + offset + "</" + tag + ">";
    }

    private String newItems(String childTag, String parentId, String offset, Map<String, Item> byId,
                            Map<String, List<Item>> byParent) {
      StringBuilder result = new StringBuilder();
      for (Item item : byParent.getOrDefault(parentId, List.of())) {
        result.append(eol).append(offset).append(renderItem(childTag, item, offset, byId, byParent));
      }
      return result.toString();
    }

    private String indentation(int start) {
      String prefix = xml.substring(lineStart(start), start);
      return prefix.isBlank() ? prefix : "";
    }

    private int lineStart(int at) {
      return xml.lastIndexOf('\n', at - 1) + 1;
    }

    private XmlGranularPatch.Replacement removal(Element node) {
      int line = lineStart(node.start);
      int next = xml.indexOf('\n', node.end);
      if (next >= 0 && xml.substring(line, node.start).isBlank() && xml.substring(node.end, next).isBlank()) {
        return new XmlGranularPatch.Replacement(line, next + 1, "");
      }
      return new XmlGranularPatch.Replacement(node.start, node.end, "");
    }

    private void append(Element node, String additions, List<XmlGranularPatch.Replacement> changes) {
      if (additions.isEmpty()) {
        return;
      }
      if (node.empty()) {
        String closingIndent = indentation(node.start);
        changes.add(new XmlGranularPatch.Replacement(node.openEnd - 2, node.end,
          ">" + additions + eol + closingIndent + "</" + node.name + ">"));
        return;
      }
      String offset = indentation(node.closeStart);
      int insert = node.closeStart - offset.length();
      if (insert > 0 && xml.charAt(insert - 1) == '\n') {
        changes.add(new XmlGranularPatch.Replacement(insert, insert, additions.substring(eol.length()) + eol));
      } else {
        changes.add(new XmlGranularPatch.Replacement(insert, insert, additions + eol + offset));
      }
    }

    private XmlGranularPatch.Replacement replaceText(Element element, String value) {
      if (element.empty()) {
        return new XmlGranularPatch.Replacement(element.openEnd - 2, element.end, value.isEmpty()
          ? "/>" : ">" + escape(value) + "</" + element.name + ">");
      }
      return new XmlGranularPatch.Replacement(element.openEnd, element.closeStart, escape(value));
    }

    private static String textElement(String tag, String value) {
      return value.isEmpty() ? "<" + tag + "/>" : "<" + tag + ">" + escape(value) + "</" + tag + ">";
    }
  }

  private static boolean bool(String value) {
    return value.equals("true") || value.equals("1");
  }

  private static String escape(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
      .replace("\r", "&#13;").replace("\n", "&#10;");
  }

}
