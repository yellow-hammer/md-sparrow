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
package io.github.yellowhammer.edt;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.yellowhammer.designerxml.cf.MdObjectStructureDto;
import io.github.yellowhammer.designerxml.cf.StandardAttributeLabels;
import io.github.yellowhammer.designerxml.cf.ChildContentFile;
import io.github.yellowhammer.designerxml.cf.ConfigurationLanguage;
import org.eclipse.emf.ecore.EClass;

import io.github.yellowhammer.edt.EdtObjectReader.EdtNode;

/**
 * Строение объекта 1С:EDT: чем он раскрывается в дереве метаданных.
 *
 * Что бывает у вида объекта своим, знает схема, и названо это там так же, как
 * поля контракта. Исключения: значения перечисления строение зовёт короче, чем
 * свойства объекта, а прочие расхождения собраны в {@link EdtContractNames}.
 */
public final class EdtObjectStructure {

  /** Поле строения, названное иначе, чем свойство схемы. */
  private static final Map<String, String> RENAMED = Map.of("values", "enumValues");

  private EdtObjectStructure() {
  }

  /**
   * Читает строение объекта.
   *
   * @param objectMdo файл {@code <Тип>/<Имя>/<Имя>.mdo}
   * @param model метамодель EDT
   * @return строение в общем контракте
   * @throws IOException если файл не читается
   */
  public static MdObjectStructureDto read(Path objectMdo, EdtModel model) throws IOException {
    try {
      return ConfigurationLanguage.with(objectMdo, () -> readInLanguage(objectMdo, model));
    } catch (jakarta.xml.bind.JAXBException error) {
      throw new IOException(error);
    }
  }

  private static MdObjectStructureDto readInLanguage(Path objectMdo, EdtModel model) throws IOException {
    EdtNode node = EdtObjectReader.read(objectMdo);

    MdObjectStructureDto dto = new MdObjectStructureDto();
    dto.kind = EdtContractNames.objectKind(node.kind());
    dto.internalName = node.name();
    dto.attributes = nodes(node.list("attributes"), model);
    dto.tabularSections = tabularSections(node, model);
    dto.standardAttributes = names(node.list("standardAttributes"));
    // Подпись стандартного реквизита даёт платформа, а файл - только переопределения
    dto.standardAttributeSynonyms = new LinkedHashMap<>(StandardAttributeLabels.ofObject(dto.kind));
    dto.standardAttributeSynonyms.putAll(synonyms(node.list("standardAttributes")));
    dto.standardTabularSections = standardTabularSections(node, dto.kind);
    dto.commandSynonyms = synonyms(node.list("commands"));
    dto.childSynonyms = childSynonyms(node, model);
    collectRequired(dto, node, "");

    fillLists(dto, node);
    fillServiceChildren(dto, node);
    if ("ExternalDataSource".equals(node.kind())) {
      // В источнике записаны ссылки на таблицы, сами таблицы лежат в отдельных файлах.
      String prefix = "ExternalDataSource." + node.name() + ".Table.";
      dto.tables = node.list("tables").stream().map(EdtNode::value)
          .filter(ref -> ref.startsWith(prefix)).map(ref -> ref.substring(prefix.length())).toList();
    } else if ("Table".equals(node.kind())) {
      String dataSource = node.property("parentDataSource");
      Path directory = objectMdo.toAbsolutePath().getParent();
      Path tables = directory.getParent();
      if (tables != null && tables.endsWith("Tables")) {
        Path owner = tables.getParent();
        var source = read(owner.resolve(owner.getFileName() + ".mdo"), model);
        if (!directory.getFileName().toString().equals(node.name())
            || !objectMdo.getFileName().toString().equals(node.name() + ".mdo")
            || !source.tables.contains(node.name())) {
          throw new IllegalArgumentException("Неизвестная таблица внешнего источника: " + objectMdo);
        }
        dataSource = "ExternalDataSource." + source.internalName;
      }
      dto.setTableFields(dataSource, nodes(node.list("tableFields"), model));
    }
    fillTemplates(dto, node, objectMdo, model);
    fillForms(dto, node, objectMdo, model);
    return dto;
  }

  private static void fillServiceChildren(MdObjectStructureDto dto, EdtNode node) {
    for (EdtNode operation : node.list("operations")) {
      String name = operation.name();
      if (name.isBlank()) {
        continue;
      }
      dto.operationParameters.put(name, names(operation.list("parameters")));
      String handler = operation.property("procedureName");
      if (!handler.isBlank()) {
        dto.operationHandlers.put(name, handler);
      }
    }
    for (EdtNode template : node.list("urlTemplates")) {
      if (!template.name().isBlank()) {
        dto.urlTemplateMethods.put(template.name(), template.list("methods").stream()
          .filter(method -> !method.name().isBlank())
          .map(method -> new MdObjectStructureDto.HttpMethodDto(method.name(), method.property("handler")))
          .toList());
      }
    }
  }

  /**
   * Формы объекта: вид из описания владельца, содержимое своим файлом рядом.
   */
  private static void fillForms(
      MdObjectStructureDto dto, EdtNode node, Path objectMdo, EdtModel model) {
    // Вид по умолчанию в файле не записан, его знает только схема
    EClass formClass = model.classOf("BasicForm");
    Path formsDir = objectMdo.resolveSibling("Forms");
    for (EdtNode form : node.list("forms")) {
      String name = form.name();
      if (name.isEmpty()) {
        continue;
      }
      MdObjectStructureDto.MdFormDto item = new MdObjectStructureDto.MdFormDto(
          name, EdtPropertyValues.text(form, formClass, "formType"), "");
      Path content = ChildContentFile.fileIn(formsDir.resolve(name), "Form");
      if (content != null) {
        item.contentFile = objectMdo.getParent().relativize(content).toString().replace('\\', '/');
      }
      dto.forms.add(item);
    }
  }

  /**
   * Макеты объекта: вид из описания владельца, содержимое своим файлом рядом.
   *
   * Списком строк макеты не обходятся: у каждого вида своё имя файла содержимого,
   * а рефлексия по {@code List<String>} такое поле не заполняет.
   */
  private static void fillTemplates(
      MdObjectStructureDto dto, EdtNode node, Path objectMdo, EdtModel model) {
    // Вид по умолчанию в файле не записан, его знает только схема
    EClass templateClass = model.classOf("BasicTemplate");
    Path templatesDir = objectMdo.resolveSibling("Templates");
    for (EdtNode template : node.list("templates")) {
      String name = template.name();
      if (name.isEmpty()) {
        continue;
      }
      String type = EdtPropertyValues.text(template, templateClass, "templateType");
      MdObjectStructureDto.MdTemplateDto item =
        new MdObjectStructureDto.MdTemplateDto(name, type, "", false);
      Path content = ChildContentFile.fileIn(templatesDir.resolve(name), "Template");
      if (content != null) {
        item.contentFile = objectMdo.getParent().relativize(content).toString().replace('\\', '/');
        item.binaryContent = ChildContentFile.isBinary(content);
        item.templateContentKind = ChildContentFile.templateKind(content);
      }
      dto.templates.add(item);
    }
  }

  /**
   * Заполняет списки имён подчинённых узлов.
   *
   * Реквизиты и табличные части прочитаны отдельно: у них своё описание, а
   * остальное дерево показывает именами.
   */
  private static void fillLists(MdObjectStructureDto dto, EdtNode node) {
    for (Field field : MdObjectStructureDto.class.getFields()) {
      if (Modifier.isStatic(field.getModifiers()) || field.getType() != List.class) {
        continue;
      }
      if (!field.getGenericType().getTypeName().endsWith("<java.lang.String>")) {
        continue;
      }
      String feature = RENAMED.getOrDefault(field.getName(), EdtContractNames.feature(field.getName()));
      List<EdtNode> children = node.list(feature);
      if (children.isEmpty()) {
        continue;
      }
      try {
        field.set(dto, names(children));
      } catch (IllegalAccessException error) {
        throw new IllegalStateException("Не удалось прочитать узлы " + feature, error);
      }
    }
  }

  /** Проверка заполнения у полей объекта, его табличных частей и их колонок. */
  private static void collectRequired(MdObjectStructureDto dto, EdtNode owner, String prefix) {
    for (String feature : List.of("standardAttributes", "attributes", "dimensions", "resources",
        "addressingAttributes", "tableFields", "tabularSections", "standardTabularSections")) {
      for (EdtNode field : owner.list(feature)) {
        String path = prefix + field.name();
        if ("ShowError".equals(field.property("fillChecking"))) {
          dto.requiredFields.add(path);
        }
        if ("tabularSections".equals(feature) || "standardTabularSections".equals(feature)) {
          collectRequired(dto, field, path + ".");
        }
      }
    }
  }

  /** Синонимы полей данных: измерения, ресурсы и прочие узлы, которые в дереве идут именами. */
  private static Map<String, String> childSynonyms(EdtNode node, EdtModel model) {
    Map<String, String> synonyms = new LinkedHashMap<>();
    for (EdtModel.Composition item : model.composition(node.kind())) {
      synonyms.putAll(synonyms(node.list(item.feature())));
    }
    return synonyms;
  }

  private static List<String> names(List<EdtNode> nodes) {
    return nodes.stream().map(EdtNode::name).filter(name -> !name.isEmpty()).toList();
  }

  private static Map<String, String> synonyms(List<EdtNode> nodes) {
    Map<String, String> synonyms = new LinkedHashMap<>();
    for (EdtNode node : nodes) {
      String synonym = EdtPropertyValues.localized(node, "synonym");
      if (!node.name().isEmpty() && !synonym.isEmpty()) {
        synonyms.put(node.name(), synonym);
      }
    }
    return synonyms;
  }

  private static List<MdObjectStructureDto.MdNodeDto> nodes(List<EdtNode> children, EdtModel model) {
    List<MdObjectStructureDto.MdNodeDto> nodes = new ArrayList<>();
    for (EdtNode child : children) {
      MdObjectStructureDto.MdNodeDto node = new MdObjectStructureDto.MdNodeDto(
          child.name(),
          EdtPropertyValues.localized(child, "synonym"),
          child.property("comment"));
      node.type = EdtTypeDescription.read(child, "type", model);
      nodes.add(node);
    }
    return nodes;
  }

  private static List<MdObjectStructureDto.MdTabularSectionDto> tabularSections(EdtNode node, EdtModel model) {
    List<MdObjectStructureDto.MdTabularSectionDto> sections = new ArrayList<>();
    for (EdtNode child : node.list("tabularSections")) {
      MdObjectStructureDto.MdTabularSectionDto section = new MdObjectStructureDto.MdTabularSectionDto();
      section.name = child.name();
      section.synonym = EdtPropertyValues.localized(child, "synonym");
      section.comment = child.property("comment");
      section.attributes = nodes(child.list("attributes"), model);
      section.standardAttributes = names(child.list("standardAttributes"));
      section.standardAttributeSynonyms = new LinkedHashMap<>(StandardAttributeLabels.ofTabularSection());
      section.standardAttributeSynonyms.putAll(synonyms(child.list("standardAttributes")));
      sections.add(section);
    }
    return sections;
  }

  /** Стандартные табличные части: подписи даёт платформа, а файл - только переопределения. */
  private static List<MdObjectStructureDto.MdTabularSectionDto> standardTabularSections(EdtNode node, String kind) {
    List<MdObjectStructureDto.MdTabularSectionDto> sections = new ArrayList<>();
    for (EdtNode child : node.list("standardTabularSections")) {
      MdObjectStructureDto.MdTabularSectionDto section = new MdObjectStructureDto.MdTabularSectionDto();
      section.name = child.name();
      String synonym = EdtPropertyValues.localized(child, "synonym");
      section.synonym = synonym.isEmpty()
          ? StandardAttributeLabels.standardTabularSectionLabel(kind, section.name)
          : synonym;
      section.comment = child.property("comment");
      section.standardAttributes = names(child.list("standardAttributes"));
      section.standardAttributeSynonyms =
          new LinkedHashMap<>(StandardAttributeLabels.ofStandardTabularSection(kind, section.name));
      section.standardAttributeSynonyms.putAll(synonyms(child.list("standardAttributes")));
      sections.add(section);
    }
    return sections;
  }
}
