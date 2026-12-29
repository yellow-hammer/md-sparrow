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
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamException;

import com.google.gson.Gson;

import io.github.yellowhammer.designerxml.cf.XmlGranularPatch.Replacement;
import io.github.yellowhammer.designerxml.reflect.JaxbReflect;
import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.edt.EdtObjectReader;
import io.github.yellowhammer.edt.EdtObjectReader.EdtNode;
import io.github.yellowhammer.edt.EdtObjectRegions;
import io.github.yellowhammer.edt.EdtObjectRegions.Region;
import jakarta.xml.bind.JAXBException;

/** Записанные настройки фрагмента командного интерфейса управляемой формы. */
public final class FormCommandInterface {

  private static final String READABLE = "http://v8.1c.ru/8.3/xcf/readable";
  private static final String XSI = "http://www.w3.org/2001/XMLSchema-instance";
  private static final String NAME = "[\\p{L}_][\\p{L}\\p{N}_]*";
  private static final Pattern COMMAND = Pattern.compile(
      "(?:CommonCommand\\." + NAME + "|" + NAME + "\\." + NAME + "\\.(?:StandardCommand|Command)\\." + NAME + ")");
  private static final Pattern PARAMETER = Pattern.compile(NAME + "(?:\\." + NAME + ")*");
  private static final Pattern CUSTOM_GROUP = Pattern.compile("CommandGroup\\." + NAME);
  private static final List<String> NAVIGATION_GROUPS = List.of(
      "FormNavigationPanelImportant", "FormNavigationPanelGoTo", "FormNavigationPanelSeeAlso");
  private static final List<String> BAR_GROUPS = List.of(
      "FormCommandBarImportant", "FormCommandBarCreateBasedOn");

  private FormCommandInterface() {
  }

  /** Настройка команды. Позиция отсчитывается отдельно в каждой области. */
  public record Item(String panel, int position, String command, String kind, String parameter, String group,
                     BigDecimal index, Boolean defaultVisible, Boolean visible) {
  }

  /** Одна правка: add, remove, visibility, up или down. */
  public record Edit(String action, String panel, Integer position, String command, String parameter,
                     String group, Boolean visible) {
  }

  /** Текстовая замена с границами исходного файла. */
  public record Patch(int start, int end, String text) {
  }

  private record Tags(String root, String navigation, String bar, String record, String command, String type,
                      String path, String group, String index, String defaultVisibility, String visibility,
                      String common, String unit) {
    String panel(String panel) {
      return switch (panel) {
        case "navigation" -> navigation;
        case "bar" -> bar;
        default -> throw new IllegalArgumentException("Неизвестная область командного интерфейса: " + panel);
      };
    }
  }

  private static final Tags DESIGNER = new Tags("CommandInterface", "NavigationPanel", "CommandBar", "Item",
      "Command", "Type", "Attribute", "CommandGroup", "Index", "DefaultVisible", "Visible", "Common", "\t");
  private static final Tags EDT = new Tags("commandInterface", "navigationPanel", "commandBar", "cmiFragmentRecord",
      "command", "type", "commandParameter", "group", "index", null, "userVisible", "common", "  ");

  static List<Item> readDesigner(Object form) {
    Object root = JaxbReflect.getOptional(form, "getCommandInterface");
    if (root == null) {
      return List.of();
    }
    List<Item> out = new ArrayList<>();
    for (String panel : List.of("navigation", "bar")) {
      Object section = JaxbReflect.getOptional(root, "get" + DESIGNER.panel(panel));
      if (section == null) {
        continue;
      }
      List<?> rows = JaxbReflect.list(section, "getItem");
      for (int position = 0; position < rows.size(); position++) {
        Object row = rows.get(position);
        Object visibility = JaxbReflect.getOptional(row, "getVisible");
        out.add(new Item(panel, position, property(row, "getCommand"), kind(property(row, "getType")),
            property(row, "getAttribute"), property(row, "getCommandGroup"), decimal(property(row, "getIndex")),
            !Boolean.FALSE.equals(JaxbReflect.getOptional(row, "isDefaultVisible")),
            visibility == null ? null : Boolean.TRUE.equals(JaxbReflect.getOptional(visibility, "isCommon"))));
      }
    }
    return out;
  }

  /** Считанные настройки формы EDT. */
  public static List<Item> readEdt(EdtNode form) {
    return readTree(form, EDT);
  }

  private static List<Item> readTree(EdtNode form, Tags tags) {
    List<EdtNode> roots = form.list(tags.root);
    if (roots.isEmpty()) {
      return List.of();
    }
    List<Item> out = new ArrayList<>();
    for (String panel : List.of("navigation", "bar")) {
      List<EdtNode> sections = roots.getFirst().list(tags.panel(panel));
      if (sections.isEmpty()) {
        continue;
      }
      List<EdtNode> rows = sections.getFirst().list(tags.record);
      for (int position = 0; position < rows.size(); position++) {
        EdtNode row = rows.get(position);
        List<EdtNode> visible = row.list(tags.visibility);
        Boolean common = visible.isEmpty() ? null : "true".equals(visible.getFirst().property(tags.common))
            || "1".equals(visible.getFirst().property(tags.common));
        String parameter = tags == EDT && !row.list(tags.path).isEmpty()
            ? row.list(tags.path).getFirst().property("segments") : row.property(tags.path);
        String defaultValue = tags.defaultVisibility == null ? "" : row.property(tags.defaultVisibility);
        out.add(new Item(panel, position, row.property(tags.command), kind(row.property(tags.type)), parameter,
            row.property(tags.group), decimal(row.property(tags.index)),
            tags == EDT ? null : !"false".equals(defaultValue) && !"0".equals(defaultValue), common));
      }
    }
    return out;
  }

  private static String property(Object value, String getter) {
    Object found = JaxbReflect.getOptional(value, getter);
    return found == null ? "" : found.toString();
  }

  private static String kind(String value) {
    return value.isEmpty() || "AUTO".equals(value) ? "Auto" : "ADDED".equals(value) ? "Added" : value;
  }

  private static BigDecimal decimal(String value) {
    return value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value).stripTrailingZeros();
  }

  /** Применяет правку формы конфигуратора через обычную проверку файла формы и схемы. */
  public static void edit(Path file, SchemaVersion version, String payload) throws IOException, JAXBException {
    Edit request = parseEdit(payload);
    FormItemStructureEdit.edit(file, version, (xml, tree) -> patches(xml, false, request).stream()
        .map(p -> new Replacement(p.start, p.end, p.text)).toList(),
        dto -> verify(dto.commandInterface, request));
  }

  /** Разбирает параметры правки. */
  public static Edit parseEdit(String payload) {
    Edit edit = new Gson().fromJson(payload, Edit.class);
    if (edit == null || edit.action == null || edit.panel == null) {
      throw new IllegalArgumentException("Не задана правка командного интерфейса.");
    }
    return edit;
  }

  /** Считает границы правки в исходном файле обоих форматов. */
  public static List<Patch> patches(String xml, boolean edt, Edit request) throws IOException {
    Tags tags = edt ? EDT : DESIGNER;
    String sectionName = tags.panel(request.panel);
    EdtNode form = EdtObjectReader.parse(xml);
    List<Item> items = readTree(form, tags).stream()
        .filter(item -> item.panel.equals(request.panel)).toList();
    String prefix = edt ? "" : prefixOf(xml);
    try {
      Region root = EdtObjectRegions.property(xml, tags.root);
      Region section = root.found() ? EdtObjectRegions.childRegion(xml, root, sectionName) : EdtObjectRegions.MISSING;
      if ("add".equals(request.action)) {
        requireParameter(form, edt, request.parameter);
        return List.of(add(xml, tags, prefix, request, root, section, items));
      }
      Item selected = selected(items, request);
      List<Region> rows = EdtObjectRegions.nested(xml, section, tags.record);
      Region row = rows.get(selected.position);
      return switch (request.action) {
        case "edit" -> {
          requireParameter(form, edt, request.parameter);
          yield changePlacement(xml, tags, prefix, request, selected, items, row);
        }
        case "resetVisibility" -> resetVisibility(xml, tags, prefix, row, selected);
        case "remove" -> List.of(removePlacement(xml, tags, root, section, row));
        case "visibility" -> selected.visible != null && selected.visible.equals(request.visible)
            ? List.of() : List.of(visibility(xml, tags, prefix, row, request.visible));
        case "up", "down" -> move(xml, tags, prefix, selected, request.action, items, rows);
        default -> throw new IllegalArgumentException("Неизвестная правка командного интерфейса: " + request.action);
      };
    } catch (XMLStreamException e) {
      throw new IOException("Не удалось разобрать командный интерфейс формы.", e);
    }
  }

  private static void requireParameter(EdtNode form, boolean edt, String parameter) {
    if (parameter == null || parameter.isEmpty()) {
      return;
    }
    if (!PARAMETER.matcher(parameter).matches()) {
      throw new IllegalArgumentException("Параметр команды задаётся путём к реквизиту формы.");
    }
    int dot = parameter.indexOf('.');
    String root = dot < 0 ? parameter : parameter.substring(0, dot);
    boolean exists = edt ? form.list("attributes").stream().anyMatch(a -> root.equals(a.name()))
        : form.list("Attributes").stream().flatMap(a -> a.list("Attribute").stream())
            .anyMatch(a -> root.equals(a.attributes().get("name")));
    if (!exists) {
      throw new IllegalArgumentException("В форме нет реквизита «" + root + "» для параметра команды.");
    }
  }

  private static Item selected(List<Item> items, Edit request) {
    if (request.position == null || request.position < 0 || request.position >= items.size()) {
      throw new IllegalArgumentException("Запись командного интерфейса больше не существует.");
    }
    Item item = items.get(request.position);
    if (!item.command.equals(request.command)) {
      throw new IllegalArgumentException("Командный интерфейс изменился. Выберите команду снова.");
    }
    return item;
  }

  private static BigDecimal placementIndex(Edit request, List<Item> items) {
    String group = request.group;
    if (request.command == null || !COMMAND.matcher(request.command).matches()) {
      throw new IllegalArgumentException("Нужна ссылка на общую команду или команду объекта конфигурации.");
    }
    if (group == null || !(CUSTOM_GROUP.matcher(group).matches()
        || ("navigation".equals(request.panel) ? NAVIGATION_GROUPS : BAR_GROUPS).contains(group))) {
      throw new IllegalArgumentException("Нужна группа команд выбранной области формы.");
    }
    String parameter = request.parameter == null ? "" : request.parameter;
    if (items.stream().anyMatch(item -> item.command.equals(request.command)
        && item.group.equals(group) && item.parameter.equals(parameter))) {
      throw new IllegalArgumentException("Эта команда уже есть в выбранной группе.");
    }
    return items.stream().filter(item -> item.group.equals(group)).map(Item::index).max(Comparator.naturalOrder())
        .map(value -> value.add(BigDecimal.ONE)).orElse(BigDecimal.ZERO);
  }

  private static String parameterXml(String xml, Tags tags, String prefix, String parameter) {
    return tags == EDT
        ? block(edtParameterTag(xml, tags.path), tags.path, scalar("", "segments", parameter),
            tags.unit, XmlGranularPatch.fileEol(xml))
        : scalar(prefix, tags.path, parameter);
  }

  private static List<Patch> changePlacement(String xml, Tags tags, String prefix, Edit request,
      Item item, List<Item> items, Region row) throws XMLStreamException {
    if (!"Added".equals(item.kind)) {
      throw new IllegalArgumentException("Менять размещение можно только у добавленных команд.");
    }
    BigDecimal index = placementIndex(request, items.stream().filter(other -> other != item).toList());
    List<Patch> edits = new ArrayList<>();
    Region group = EdtObjectRegions.childRegion(xml, row, tags.group);
    if (!group.found()) {
      throw new IllegalArgumentException("У команды нет группы размещения.");
    }
    String eol = XmlGranularPatch.fileEol(xml);
    String parameter = request.parameter == null ? "" : request.parameter;
    if (!item.parameter.equals(parameter)) {
      Region path = EdtObjectRegions.childRegion(xml, row, tags.path);
      if (parameter.isEmpty()) {
        edits.add(remove(xml, path));
      } else if (path.found()) {
        Region value = tags == EDT ? EdtObjectRegions.childRegion(xml, path, "segments") : path;
        if (!value.found() || (tags == EDT && EdtObjectRegions.nested(xml, path, "segments").size() != 1)) {
          throw new IllegalArgumentException("Не удалось изменить составной параметр команды.");
        }
        edits.add(replaceScalar(xml, value, parameter));
      } else {
        edits.add(insertBefore(xml, group.start(), parameterXml(xml, tags, prefix, parameter), tags.unit, eol));
      }
    }
    if (!item.group.equals(request.group)) {
      edits.add(replaceScalar(xml, group, request.group));
      if (item.index.compareTo(index) != 0) {
        edits.add(indexPatch(xml, tags, prefix, row, index));
      }
    }
    return edits;
  }

  private static List<Patch> resetVisibility(String xml, Tags tags, String prefix, Region row, Item item)
      throws XMLStreamException {
    Region wrapper = EdtObjectRegions.childRegion(xml, row, tags.visibility);
    if (!wrapper.found()) {
      return List.of();
    }
    Region current = EdtObjectRegions.childRegion(xml, wrapper, tags.common);
    if (EdtObjectRegions.children(xml, wrapper).size() > (current.found() ? 1 : 0) || containsComment(xml, wrapper)) {
      // При наличии ролей нельзя удалять весь блок. В EDT отсутствие common означает «Нет».
      return List.of(visibility(xml, tags, prefix, row, Boolean.TRUE.equals(item.defaultVisible)));
    }
    return List.of(remove(xml, wrapper));
  }

  private static Patch add(String xml, Tags tags, String prefix, Edit request, Region root, Region section,
      List<Item> items) throws XMLStreamException {
    String group = request.group;
    String parameter = request.parameter == null ? "" : request.parameter;
    BigDecimal index = placementIndex(request, items);
    String eol = XmlGranularPatch.fileEol(xml);
    String unit = tags.unit;
    List<String> fields = new ArrayList<>(List.of(scalar(prefix, tags.command, request.command),
        scalar(prefix, tags.type, "Added")));
    if (!parameter.isEmpty()) {
      fields.add(parameterXml(xml, tags, prefix, parameter));
    }
    fields.add(scalar(prefix, tags.group, group));
    if (tags == EDT || index.signum() != 0) {
      fields.add(scalar(prefix, tags.index, index.toPlainString()));
    }
    if (tags == DESIGNER) {
      fields.add(scalar(prefix, tags.defaultVisibility, "false"));
    }
    fields.add(block(prefix + tags.visibility, prefix + tags.visibility, common(xml, tags, true), unit, eol));
    String record = block(prefix + tags.record, prefix + tags.record, String.join(eol, fields), unit, eol);
    if (section.found()) {
      return append(xml, section, record, unit, eol);
    }
    String sectionName = prefix + tags.panel(request.panel);
    String sectionXml = block(sectionName, sectionName, record, unit, eol);
    if (root.found()) {
      Region bar = EdtObjectRegions.childRegion(xml, root, tags.bar);
      if ("navigation".equals(request.panel) && bar.found()) {
        return insertBefore(xml, bar.start(), sectionXml, unit, eol);
      }
      return append(xml, root, sectionXml, unit, eol);
    }
    String interfaceName = prefix + tags.root;
    String fragment = block(interfaceName, interfaceName, sectionXml, unit, eol);
    Region next = EdtObjectRegions.property(xml, tags == EDT ? "extInfo" : "BaseForm");
    int offset = next.found() ? next.start() : xml.lastIndexOf("</");
    return insertBefore(xml, offset, fragment, unit, eol);
  }

  private static Patch visibility(String xml, Tags tags, String prefix, Region row, Boolean visible)
      throws XMLStreamException {
    if (visible == null) {
      throw new IllegalArgumentException("Укажите видимость команды.");
    }
    String eol = XmlGranularPatch.fileEol(xml);
    Region wrapper = EdtObjectRegions.childRegion(xml, row, tags.visibility);
    if (wrapper.found()) {
      Region current = EdtObjectRegions.childRegion(xml, wrapper, tags.common);
      if (current.found()) {
        if (tags == EDT && !visible) {
          return EdtObjectRegions.children(xml, wrapper).size() == 1
              ? new Patch(wrapper.start(), wrapper.end(), "<userVisible />") : remove(xml, current);
        }
        return replaceScalar(xml, current, String.valueOf(visible));
      }
      String value = common(xml, tags, visible);
      List<EdtObjectRegions.Child> children = EdtObjectRegions.children(xml, wrapper);
      return children.isEmpty() ? append(xml, wrapper, value, tags.unit, eol)
          : insertBefore(xml, children.getFirst().region().start(), value, tags.unit, eol);
    }
    String name = prefix + tags.visibility;
    if (tags == EDT && !visible) {
      return append(xml, row, "<userVisible />", tags.unit, eol);
    }
    return append(xml, row, block(name, name, common(xml, tags, visible), tags.unit, eol), tags.unit, eol);
  }

  private static Patch removePlacement(String xml, Tags tags, Region root, Region section, Region row)
      throws XMLStreamException {
    if (EdtObjectRegions.children(xml, section).size() != 1 || containsComment(xml, section)) {
      return remove(xml, row);
    }
    if (tags == DESIGNER) {
      return EdtObjectRegions.children(xml, root).size() == 1 && !containsComment(xml, root)
          ? remove(xml, root) : remove(xml, section);
    }
    int startEnd = xml.indexOf('>', section.start());
    return new Patch(startEnd, section.end(), "/>");
  }

  private static boolean containsComment(String xml, Region node) {
    int start = xml.indexOf("<!--", node.start());
    return start >= 0 && start < node.end();
  }

  private static String common(String xml, Tags tags, boolean visible) {
    if (tags == EDT) {
      return scalar("", tags.common, String.valueOf(visible));
    }
    Matcher namespace = namespacePrefix(xml, READABLE);
    if (namespace.find()) {
      return scalar(namespace.group(1) + ":", tags.common, String.valueOf(visible));
    }
    return "<xr:Common xmlns:xr=\"" + READABLE + "\">" + visible + "</xr:Common>";
  }

  private static String edtParameterTag(String xml, String name) {
    Matcher namespace = namespacePrefix(xml, XSI);
    String formPrefix = prefixOf(xml);
    String type = (formPrefix.isEmpty() ? "form:" : formPrefix) + "DataPath";
    return namespace.find() ? name + " " + namespace.group(1) + ":type=\"" + type + "\""
        : name + " xmlns:xsi=\"" + XSI + "\" xsi:type=\"" + type + "\"";
  }

  private static Matcher namespacePrefix(String xml, String namespace) {
    Matcher root = Pattern.compile("<(?:[\\w.-]+:)?Form[\\s>]").matcher(xml);
    String tag = root.find() ? xml.substring(root.start(), xml.indexOf('>', root.start()) + 1) : "";
    return Pattern.compile("xmlns:([\\w.-]+)=[\"']" + Pattern.quote(namespace) + "[\"']").matcher(tag);
  }

  private static List<Patch> move(String xml, Tags tags, String prefix, Item selected, String direction, List<Item> all,
      List<Region> rows) throws XMLStreamException {
    List<Item> group = new ArrayList<>(all.stream().filter(item -> item.group.equals(selected.group))
        .sorted(Comparator.comparing(Item::index).thenComparingInt(Item::position)).toList());
    int index = group.indexOf(selected);
    int target = index + ("up".equals(direction) ? -1 : 1);
    if (target < 0 || target >= group.size()) {
      return List.of();
    }
    List<BigDecimal> slots = group.stream().map(Item::index).toList();
    java.util.Collections.swap(group, index, target);
    List<Patch> out = new ArrayList<>();
    BigDecimal previous = null;
    for (int i = 0; i < slots.size(); i++) {
      BigDecimal value = slots.get(i);
      if (previous != null && previous.compareTo(value) >= 0) {
        value = previous.add(BigDecimal.ONE);
      }
      previous = value;
      Item item = group.get(i);
      if (item.index.compareTo(value) == 0) {
        continue;
      }
      Region row = rows.get(item.position);
      out.add(indexPatch(xml, tags, prefix, row, value));
    }
    return out;
  }

  private static Patch indexPatch(String xml, Tags tags, String prefix, Region row, BigDecimal value)
      throws XMLStreamException {
    Region current = EdtObjectRegions.childRegion(xml, row, tags.index);
    if (current.found()) {
      return replaceScalar(xml, current, value.toPlainString());
    }
    Region following = tags == DESIGNER ? EdtObjectRegions.childRegion(xml, row, tags.defaultVisibility)
        : EdtObjectRegions.MISSING;
    if (!following.found()) {
      following = EdtObjectRegions.childRegion(xml, row, tags.visibility);
    }
    String scalar = scalar(prefix, tags.index, value.toPlainString());
    String eol = XmlGranularPatch.fileEol(xml);
    return following.found() ? insertBefore(xml, following.start(), scalar, tags.unit, eol)
        : append(xml, row, scalar, tags.unit, eol);
  }

  private static Patch replaceScalar(String xml, Region node, String text) {
    int start = xml.indexOf('>', node.start()) + 1;
    int end = xml.lastIndexOf("</", node.end() - 1);
    return new Patch(start, end, text);
  }

  private static Patch remove(String xml, Region node) {
    int line = EdtObjectRegions.lineStart(xml, node.start());
    int nextLine = xml.indexOf('\n', node.end());
    if (xml.substring(line, node.start()).isBlank() && nextLine >= 0
        && xml.substring(node.end(), nextLine).isBlank()) {
      return new Patch(line, nextLine + 1, "");
    }
    return new Patch(node.start(), node.end(), "");
  }

  private static Patch append(String xml, Region parent, String fragment, String unit, String eol) {
    String indent = XmlGranularPatch.currentLineIndent(xml, parent.start());
    if (EdtObjectRegions.emptyTag(xml, parent)) {
      int end = parent.end() - 2;
      if (xml.charAt(end - 1) == ' ') {
        end--;
      }
      String name = xml.substring(parent.start() + 1, end).split("\\s", 2)[0];
      return new Patch(end, parent.end(), ">" + eol + indented(fragment, indent + unit, eol) + eol + indent + "</" + name + ">");
    }
    int closing = xml.lastIndexOf("</", parent.end() - 1);
    int line = EdtObjectRegions.lineStart(xml, closing);
    if (xml.substring(line, closing).isBlank()) {
      return new Patch(line, line, indented(fragment, indent + unit, eol) + eol);
    }
    return new Patch(closing, closing, eol + indented(fragment, indent + unit, eol) + eol + indent);
  }

  private static Patch insertBefore(String xml, int offset, String fragment, String fallbackIndent, String eol) {
    int line = EdtObjectRegions.lineStart(xml, offset);
    String indent = xml.substring(line, offset);
    if (indent.isBlank()) {
      if (indent.isEmpty() && xml.startsWith("</", offset)) {
        indent = fallbackIndent;
      }
      return new Patch(line, line, indented(fragment, indent, eol) + eol);
    }
    return new Patch(offset, offset, eol + indented(fragment, fallbackIndent, eol) + eol);
  }

  private static String prefixOf(String xml) {
    Matcher matcher = Pattern.compile("<([\\w.-]+:)Form[\\s>]").matcher(xml);
    return matcher.find() ? matcher.group(1) : "";
  }

  private static String scalar(String prefix, String name, String value) {
    return "<" + prefix + name + ">" + value + "</" + prefix + name + ">";
  }

  private static String block(String open, String close, String inner, String unit, String eol) {
    return "<" + open + ">" + eol + indented(inner, unit, eol) + eol + "</" + close + ">";
  }

  private static String indented(String fragment, String indent, String eol) {
    return indent + fragment.replace(eol, eol + indent);
  }

  /** Сверяет существенные данные записи с результатом модели формата. */
  public static void verify(List<Item> items, Edit edit) {
    List<Item> rows = items.stream().filter(item -> item.panel.equals(edit.panel)).toList();
    boolean valid = switch (edit.action) {
      case "add" -> rows.stream().anyMatch(item -> item.command.equals(edit.command) && item.group.equals(edit.group)
          && item.parameter.equals(edit.parameter == null ? "" : edit.parameter)
          && "Added".equals(item.kind) && Boolean.TRUE.equals(item.visible));
      case "edit" -> selected(rows, edit).group.equals(edit.group)
          && selected(rows, edit).parameter.equals(edit.parameter == null ? "" : edit.parameter);
      case "resetVisibility" -> {
        Item item = selected(rows, edit);
        yield item.visible == null || item.visible.equals(Boolean.TRUE.equals(item.defaultVisible));
      }
      case "visibility" -> edit.visible.equals(selected(rows, edit).visible);
      default -> true;
    };
    if (!valid) {
      throw new IllegalStateException("Командный интерфейс формы после правки отличается от ожидаемого.");
    }
  }
}
