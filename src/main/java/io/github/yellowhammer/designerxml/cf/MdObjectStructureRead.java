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

import io.github.yellowhammer.designerxml.DesignerXml;
import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.reflect.JaxbReflect;

import jakarta.xml.bind.JAXBElement;
import jakarta.xml.bind.JAXBException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Чтение структуры объекта метаданных (реквизиты, ТЧ, формы, команды, макеты).
 */
public final class MdObjectStructureRead {

  private static final List<KindDef> KINDS = List.of(
    new KindDef("catalog", "getCatalog"),
    new KindDef("constant", "getConstant"),
    new KindDef("enum", "getEnum"),
    new KindDef("document", "getDocument"),
    new KindDef("documentJournal", "getDocumentJournal"),
    new KindDef("report", "getReport"),
    new KindDef("dataProcessor", "getDataProcessor"),
    new KindDef("externalReport", "getExternalReport"),
    new KindDef("externalDataProcessor", "getExternalDataProcessor"),
    new KindDef("task", "getTask"),
    new KindDef("chartOfAccounts", "getChartOfAccounts"),
    new KindDef("chartOfCharacteristicTypes", "getChartOfCharacteristicTypes"),
    new KindDef("chartOfCalculationTypes", "getChartOfCalculationTypes"),
    new KindDef("informationRegister", "getInformationRegister"),
    new KindDef("accumulationRegister", "getAccumulationRegister"),
    new KindDef("accountingRegister", "getAccountingRegister"),
    new KindDef("calculationRegister", "getCalculationRegister"),
    new KindDef("businessProcess", "getBusinessProcess"),
    new KindDef("commonModule", "getCommonModule"),
    new KindDef("subsystem", "getSubsystem"),
    new KindDef("sessionParameter", "getSessionParameter"),
    new KindDef("exchangePlan", "getExchangePlan"),
    new KindDef("filterCriterion", "getFilterCriterion"),
    new KindDef("eventSubscription", "getEventSubscription"),
    new KindDef("scheduledJob", "getScheduledJob"),
    new KindDef("queue", "getQueue"),
    new KindDef("functionalOption", "getFunctionalOption"),
    new KindDef("functionalOptionsParameter", "getFunctionalOptionsParameter"),
    new KindDef("definedType", "getDefinedType"),
    new KindDef("settingsStorage", "getSettingsStorage"),
    new KindDef("commonCommand", "getCommonCommand"),
    new KindDef("commandGroup", "getCommandGroup"),
    new KindDef("commonForm", "getCommonForm"),
    new KindDef("commonTemplate", "getCommonTemplate"),
    new KindDef("commonAttribute", "getCommonAttribute"),
    new KindDef("commonPicture", "getCommonPicture"),
    new KindDef("xdtoPackage", "getXDTOPackage"),
    new KindDef("webService", "getWebService"),
    new KindDef("httpService", "getHTTPService"),
    new KindDef("interface", "getInterface"),
    new KindDef("wsReference", "getWSReference"),
    new KindDef("webSocketClient", "getWebSocketClient"),
    new KindDef("paletteColor", "getPaletteColor"),
    new KindDef("integrationService", "getIntegrationService"),
    new KindDef("bot", "getBot"),
    new KindDef("styleItem", "getStyleItem"),
    new KindDef("style", "getStyle"),
    new KindDef("language", "getLanguage"),
    new KindDef("paletteColor", "getPaletteColor"),
    new KindDef("documentNumerator", "getDocumentNumerator"),
    new KindDef("sequence", "getSequence"),
    new KindDef("externalDataSource", "getExternalDataSource"),
    new KindDef("table", "getTable"),
    new KindDef("role", "getRole")
  );

  private MdObjectStructureRead() {
  }

  public static MdObjectStructureDto read(Path objectXml, SchemaVersion version) throws IOException, JAXBException {
    if (!Files.isRegularFile(objectXml)) {
      throw new IllegalArgumentException("file not found: " + objectXml);
    }
    Object root = DesignerXml.read(objectXml, version);
    if (!(root instanceof JAXBElement<?> je)) {
      throw new IllegalArgumentException("expected JAXBElement root");
    }
    return ConfigurationLanguage.with(objectXml, () -> {
      Path directory = objectXml.toAbsolutePath().getParent();
      MdObjectStructureDto source = null;
      if (directory.endsWith("Tables") && invokeNoArgOrNull(je.getValue(), "getTable") != null) {
        // После переименования источника порождённые типы таблицы ещё содержат старое имя.
        Path owner = directory.getParent();
        source = read(owner.resolveSibling(owner.getFileName() + ".xml"), version);
      }
      MdObjectStructureDto dto = readFromRoot(je, source);
      if (source != null && (!objectXml.getFileName().toString().equals(dto.internalName + ".xml")
          || !source.tables.contains(dto.internalName))) {
        throw new IllegalArgumentException("Неизвестная таблица внешнего источника: " + objectXml);
      }
      fillChildContent(dto, objectXml);
      return dto;
    });
  }

  public static MdObjectStructureDto read(byte[] utf8Xml, SchemaVersion version) throws JAXBException {
    Object root = DesignerXml.unmarshal(version, new ByteArrayInputStream(utf8Xml));
    if (!(root instanceof JAXBElement<?> je)) {
      throw new IllegalArgumentException("expected JAXBElement root");
    }
    return readFromRoot(je, null);
  }

  private static MdObjectStructureDto readFromRoot(JAXBElement<?> je, MdObjectStructureDto source) {
    Object metaDataObject = je.getValue();
    KindHandle handle = resolveKind(metaDataObject);
    if (handle == null) {
      throw new IllegalArgumentException("unsupported MetaDataObject for cf-md-object-structure");
    }
    Object props = invokeNoArg(handle.objectNode, "getProperties");
    MdObjectStructureDto dto = new MdObjectStructureDto();
    dto.kind = handle.kind;
    dto.internalName = safeString(invokeNoArgOrNull(props, "getName"));

    dto.standardAttributeSynonyms.putAll(StandardAttributeLabels.ofObject(dto.kind));
    readStandardAttributes(props, dto.standardAttributes, dto.standardAttributeSynonyms, dto, "");
    readStandardTabularSections(props, dto);

    Object childObjects = invokeNoArgOrNull(handle.objectNode, "getChildObjects");
    if (childObjects == null) {
      return dto;
    }

    if ("table".equals(dto.kind)) {
      var fields = listOrEmpty(invokeNoArgOrNull(childObjects, "getField"));
      String dataSource = source == null ? tableDataSource(handle.objectNode, dto.internalName)
          : "ExternalDataSource." + source.internalName;
      dto.setTableFields(dataSource, fields.stream().map(field -> readNamedNode(field, dto, "")).toList());
    }

    List<Object> attributes = listOrEmpty(invokeNoArgOrNull(childObjects, "getAttribute"));
    for (Object attr : attributes) {
      dto.attributes.add(readNamedNode(attr, dto, ""));
    }

    List<Object> tabularSections = listOrEmpty(invokeNoArgOrNull(childObjects, "getTabularSection"));
    for (Object ts : tabularSections) {
      MdObjectStructureDto.MdTabularSectionDto tsDto = new MdObjectStructureDto.MdTabularSectionDto();
      Object tsProps = invokeNoArg(ts, "getProperties");
      tsDto.name = safeString(invokeNoArgOrNull(tsProps, "getName"));
      tsDto.synonym = readLocalStringRu(invokeNoArgOrNull(tsProps, "getSynonym"));
      tsDto.comment = safeString(invokeNoArgOrNull(tsProps, "getComment"));
      tsDto.standardAttributeSynonyms.putAll(StandardAttributeLabels.ofTabularSection());
      collectRequired(dto, tsProps, tsDto.name);
      String prefix = tsDto.name + ".";
      readStandardAttributes(tsProps, tsDto.standardAttributes, tsDto.standardAttributeSynonyms, dto, prefix);
      Object tsChildObjects = invokeNoArgOrNull(ts, "getChildObjects");
      if (tsChildObjects != null) {
        List<Object> tsAttributes = listOrEmpty(invokeNoArgOrNull(tsChildObjects, "getAttribute"));
        for (Object tsAttr : tsAttributes) {
          tsDto.attributes.add(readNamedNode(tsAttr, dto, prefix));
        }
      }
      dto.tabularSections.add(tsDto);
    }

    for (String name : readStringItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getForm")))) {
      dto.forms.add(new MdObjectStructureDto.MdFormDto(name, "", ""));
    }
    List<Object> commands = listOrEmpty(invokeNoArgOrNull(childObjects, "getCommand"));
    dto.commands.addAll(readStringItems(commands));
    for (Object command : commands) {
      String name = extractItemName(command);
      Object properties = invokeNoArgOrNull(command, "getProperties");
      String synonym = properties == null ? "" : LocalStringSync.first(invokeNoArgOrNull(properties, "getSynonym"));
      if (!name.isBlank() && synonym != null && !synonym.isEmpty()) {
        dto.commandSynonyms.put(name, synonym);
      }
    }
    for (String name : readStringItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getTemplate")))) {
      dto.templates.add(new MdObjectStructureDto.MdTemplateDto(name, "", "", false));
    }
    dto.values.addAll(readStringItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getEnumValue"))));
    dto.columns.addAll(readNamedItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getColumn")), dto));
    dto.accountingFlags.addAll(readNamedItems(
      listOrEmpty(invokeNoArgOrNull(childObjects, "getAccountingFlag")), dto));
    dto.extDimensionAccountingFlags.addAll(readNamedItems(
      listOrEmpty(invokeNoArgOrNull(childObjects, "getExtDimensionAccountingFlag")), dto));
    dto.dimensions.addAll(readNamedItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getDimension")), dto));
    dto.resources.addAll(readNamedItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getResource")), dto));
    dto.recalculations.addAll(readStringItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getRecalculation"))));
    dto.addressingAttributes.addAll(readNamedItems(
      listOrEmpty(invokeNoArgOrNull(childObjects, "getAddressingAttribute")), dto));
    readServiceChildren(childObjects, dto);
    dto.channels.addAll(readStringItems(
      listOrEmpty(invokeNoArgOrNull(childObjects, "getIntegrationServiceChannel"))));
    dto.tables.addAll(readStringItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getTable"))));
    dto.cubes.addAll(readStringItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getCube"))));
    dto.functions.addAll(readStringItems(listOrEmpty(invokeNoArgOrNull(childObjects, "getFunction"))));
    return dto;
  }

  private static void readServiceChildren(Object childObjects, MdObjectStructureDto dto) {
    for (Object operation : JaxbReflect.listOptional(childObjects, "getOperation")) {
      String name = extractItemName(operation);
      if (name.isBlank()) {
        continue;
      }
      dto.operations.add(name);
      Object children = JaxbReflect.getOptional(operation, "getChildObjects");
      dto.operationParameters.put(name, readStringItems(JaxbReflect.listOptional(children, "getParameter")));
      Object properties = JaxbReflect.getOptional(operation, "getProperties");
      String handler = safeString(JaxbReflect.getOptional(properties, "getProcedureName"));
      if (!handler.isBlank()) {
        dto.operationHandlers.put(name, handler);
      }
    }
    for (Object template : JaxbReflect.listOptional(childObjects, "getURLTemplate")) {
      String name = extractItemName(template);
      if (name.isBlank()) {
        continue;
      }
      dto.urlTemplates.add(name);
      Object children = JaxbReflect.getOptional(template, "getChildObjects");
      List<MdObjectStructureDto.HttpMethodDto> methods = new ArrayList<>();
      for (Object method : JaxbReflect.listOptional(children, "getMethod")) {
        String methodName = extractItemName(method);
        if (!methodName.isBlank()) {
          Object properties = JaxbReflect.getOptional(method, "getProperties");
          methods.add(new MdObjectStructureDto.HttpMethodDto(methodName,
            safeString(JaxbReflect.getOptional(properties, "getHandler"))));
        }
      }
      dto.urlTemplateMethods.put(name, methods);
    }
  }

  /** У отдельного XML без описания источника его имя доступно только в порождённых типах. */
  private static String tableDataSource(Object table, String name) {
    Object info = invokeNoArgOrNull(table, "getInternalInfo");
    if (info == null) {
      return "";
    }
    for (Object type : listOrEmpty(invokeNoArgOrNull(info, "getGeneratedType"))) {
      String[] parts = safeString(invokeNoArgOrNull(type, "getName")).split("[.]");
      if (parts.length == 3 && parts[0].startsWith("ExternalDataSourceTable") && parts[2].equals(name)) {
        return "ExternalDataSource." + parts[1];
      }
    }
    return "";
  }

  /**
   * Стандартные реквизиты узла: состав задаёт платформа, а перечисляет их сам файл.
   *
   * <p>Синоним лежит в файле только переопределённым, поэтому пустой ничего не затирает: подпись
   * платформы кладётся в {@code synonyms} до чтения.
   *
   * @param props    узел {@code Properties} объекта или табличной части
   * @param names    сюда складываются имена
   * @param synonyms сюда складываются синонимы: имя -> синоним
   * @param owner    структура объекта с путями обязательных полей
   * @param prefix   имя табличной части с точкой или пустая строка
   */
  private static void readStandardAttributes(Object props, List<String> names, Map<String, String> synonyms,
                                             MdObjectStructureDto owner, String prefix) {
    Object standardAttributes = invokeNoArgOrNull(props, "getStandardAttributes");
    if (standardAttributes == null) {
      return;
    }
    for (Object item : listOrEmpty(invokeNoArgOrNull(standardAttributes, "getStandardAttribute"))) {
      String name = safeString(invokeNoArgOrNull(item, "getName"));
      if (name.isEmpty()) {
        continue;
      }
      names.add(name);
      collectRequired(owner, item, prefix + name);
      String synonym = LocalStringSync.first(invokeNoArgOrNull(item, "getSynonym"));
      if (synonym != null && !synonym.isEmpty()) {
        synonyms.put(name, synonym);
      }
    }
  }

  /**
   * Стандартные табличные части объекта: состав задаёт платформа, а перечисляет их сам файл.
   *
   * <p>Синоним части и её стандартных реквизитов лежит в файле только переопределённым, иначе
   * остаётся подпись платформы.
   *
   * @param props узел {@code Properties} объекта
   * @param dto   сюда складываются части
   */
  private static void readStandardTabularSections(Object props, MdObjectStructureDto dto) {
    Object sections = invokeNoArgOrNull(props, "getStandardTabularSections");
    if (sections == null) {
      return;
    }
    for (Object item : listOrEmpty(invokeNoArgOrNull(sections, "getStandardTabularSection"))) {
      String name = safeString(invokeNoArgOrNull(item, "getName"));
      if (name.isEmpty()) {
        continue;
      }
      MdObjectStructureDto.MdTabularSectionDto section = new MdObjectStructureDto.MdTabularSectionDto();
      section.name = name;
      String synonym = LocalStringSync.first(invokeNoArgOrNull(item, "getSynonym"));
      section.synonym = synonym.isEmpty()
        ? StandardAttributeLabels.standardTabularSectionLabel(dto.kind, name)
        : synonym;
      section.comment = safeString(invokeNoArgOrNull(item, "getComment"));
      section.standardAttributeSynonyms.putAll(StandardAttributeLabels.ofStandardTabularSection(dto.kind, name));
      collectRequired(dto, item, name);
      readStandardAttributes(item, section.standardAttributes, section.standardAttributeSynonyms, dto, name + ".");
      dto.standardTabularSections.add(section);
    }
  }

  private static void collectRequired(MdObjectStructureDto owner, Object properties, String path) {
    if (properties != null && "SHOW_ERROR".equals(JaxbReflect.enumNameOptional(properties, "getFillChecking"))) {
      owner.requiredFields.add(path);
    }
  }

  private static MdObjectStructureDto.MdNodeDto readNamedNode(Object node, MdObjectStructureDto owner, String prefix) {
    Object props = invokeNoArg(node, "getProperties");
    MdObjectStructureDto.MdNodeDto dto = new MdObjectStructureDto.MdNodeDto(
      safeString(invokeNoArgOrNull(props, "getName")),
      readLocalStringRu(invokeNoArgOrNull(props, "getSynonym")),
      safeString(invokeNoArgOrNull(props, "getComment")));
    collectRequired(owner, props, prefix + dto.name);
    dto.type = MdTypeDescriptionBridge.read(invokeNoArgOrNull(props, "getType"));
    return dto;
  }

  static KindHandle resolveKind(Object metaDataObject) {
    for (KindDef kindDef : KINDS) {
      Object objectNode = invokeNoArgOrNull(metaDataObject, kindDef.getterName);
      if (objectNode != null) {
        return new KindHandle(kindDef.kind, objectNode);
      }
    }
    return null;
  }

  private static String readLocalStringRu(Object localString) {
    if (localString == null) {
      return "";
    }
    List<Object> items = listOrEmpty(invokeNoArgOrNull(localString, "getItem"));
    for (Object item : items) {
      String lang = safeString(invokeNoArgOrNull(item, "getLang"));
      if (ConfigurationLanguage.current().equals(lang)) {
        return safeString(invokeNoArgOrNull(item, "getContent"));
      }
    }
    return "";
  }

  /**
   * Имена дочерних узлов с синонимами: сам список остаётся именами, синонимы уходят отдельной картой.
   *
   * @param raw      узлы состава
   * @param owner    сюда складываются синонимы и обязательные поля
   * @return имена узлов
   */
  private static List<String> readNamedItems(List<Object> raw, MdObjectStructureDto owner) {
    List<String> out = new ArrayList<>();
    for (Object item : raw) {
      String name = extractItemName(item);
      if (name.isBlank()) {
        continue;
      }
      out.add(name);
      Object properties = invokeNoArgOrNull(item, "getProperties");
      collectRequired(owner, properties, name);
      String synonym = properties == null ? "" : LocalStringSync.first(invokeNoArgOrNull(properties, "getSynonym"));
      if (synonym != null && !synonym.isEmpty()) {
        owner.childSynonyms.put(name, synonym);
      }
    }
    return out;
  }

  /**
   * Вид макета и файл его содержимого.
   *
   * <p>Вид записан в описании макета рядом с объектом, а содержимое лежит своим
   * файлом: у выгрузки конфигуратора это {@code Ext/Template.xml} либо
   * {@code Ext/Template.bin} у двоичных видов.
   */
  private static void fillChildContent(MdObjectStructureDto dto, Path objectXml) {
    String stem = objectXml.getFileName().toString().replaceFirst("[.][Xx][Mm][Ll]$", "");
    Path objectDir = objectXml.resolveSibling(stem);
    Path templatesDir = objectDir.resolve("Templates");
    for (MdObjectStructureDto.MdTemplateDto template : dto.templates) {
      template.templateType = UnknownEnumValues.constantName(
        XmlElementTextReader.read(templatesDir.resolve(template.name + ".xml"), "TemplateType"));
      Path content = ChildContentFile.fileIn(templatesDir.resolve(template.name), "Template");
      if (content != null) {
        template.contentFile = objectDir.relativize(content).toString().replace('\\', '/');
        template.binaryContent = ChildContentFile.isBinary(content);
        template.templateContentKind = ChildContentFile.templateKind(content);
      }
    }
    Path formsDir = objectDir.resolve("Forms");
    for (MdObjectStructureDto.MdFormDto form : dto.forms) {
      form.formType = UnknownEnumValues.constantName(
        XmlElementTextReader.read(formsDir.resolve(form.name + ".xml"), "FormType"));
      Path content = ChildContentFile.fileIn(formsDir.resolve(form.name), "Form");
      if (content != null) {
        form.contentFile = objectDir.relativize(content).toString().replace('\\', '/');
      }
    }
  }

  private static List<String> readStringItems(List<Object> raw) {
    List<String> out = new ArrayList<>();
    for (Object item : raw) {
      String value = extractItemName(item);
      if (!value.isBlank()) {
        out.add(value);
      }
    }
    return out;
  }

  private static String extractItemName(Object item) {
    if (item == null) {
      return "";
    }
    if (item instanceof String s) {
      return s;
    }
    Object properties = invokeNoArgOrNull(item, "getProperties");
    if (properties != null) {
      Object nestedName = invokeNoArgOrNull(properties, "getName");
      if (nestedName != null) {
        return safeString(nestedName);
      }
    }
    Object name = invokeNoArgOrNull(item, "getName");
    if (name != null) {
      return safeString(name);
    }
    Object value = invokeNoArgOrNull(item, "getValue");
    if (value != null) {
      return safeString(value);
    }
    Object content = invokeNoArgOrNull(item, "getContent");
    if (content != null) {
      return safeString(content);
    }
    return safeString(item);
  }

  private static Object invokeNoArg(Object target, String methodName) {
    Object value = invokeNoArgOrNull(target, methodName);
    if (value == null) {
      throw new IllegalStateException("method returned null: " + methodName);
    }
    return value;
  }

  private static Object invokeNoArgOrNull(Object target, String methodName) {
    try {
      Method method = target.getClass().getMethod(methodName);
      return method.invoke(target);
    } catch (NoSuchMethodException e) {
      return null;
    } catch (InvocationTargetException | IllegalAccessException e) {
      throw new IllegalStateException("invoke failed: " + methodName, e);
    }
  }

  private static String safeString(Object value) {
    return value == null ? "" : String.valueOf(value);
  }

  @SuppressWarnings("unchecked")
  private static List<Object> listOrEmpty(Object value) {
    if (value instanceof List<?>) {
      return (List<Object>) value;
    }
    return new ArrayList<>();
  }

  static final class KindHandle {
    final String kind;
    final Object objectNode;

    KindHandle(String kind, Object objectNode) {
      this.kind = kind;
      this.objectNode = objectNode;
    }
  }

  private record KindDef(String kind, String getterName) {
  }
}
