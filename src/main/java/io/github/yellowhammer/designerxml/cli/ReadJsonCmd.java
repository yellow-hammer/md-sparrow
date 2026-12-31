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
package io.github.yellowhammer.designerxml.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.cf.BorrowedFormAttribute;
import io.github.yellowhammer.designerxml.cf.CfLayout;
import io.github.yellowhammer.designerxml.cf.ChildChoiceProperties;
import io.github.yellowhammer.designerxml.cf.ObjectPropertyInheritance;
import io.github.yellowhammer.designerxml.cf.EnumValueLabels;
import io.github.yellowhammer.designerxml.cf.ChildContentFile;
import io.github.yellowhammer.designerxml.cf.MetaDataObjectHeadReader;
import io.github.yellowhammer.designerxml.cf.ObjectBelongingReader;
import io.github.yellowhammer.designerxml.cf.ExchangePlanContentFile;
import io.github.yellowhammer.designerxml.cf.PredefinedData;
import io.github.yellowhammer.designerxml.cf.AdditionalIndexes;
import io.github.yellowhammer.designerxml.cf.ObjectCharacteristics;
import io.github.yellowhammer.designerxml.cf.StandardAttributeProperties;
import io.github.yellowhammer.designerxml.cf.ObjectComposition;
import io.github.yellowhammer.designerxml.cf.SubsystemCommandInterfaceFile;
import io.github.yellowhammer.designerxml.cf.DcsRead;
import io.github.yellowhammer.designerxml.cf.DcsSettingsRead;
import io.github.yellowhammer.designerxml.cf.DcsTypeDictionary;
import io.github.yellowhammer.designerxml.cf.DcsXsdValidation;
import io.github.yellowhammer.designerxml.cf.JobSchedule;
import io.github.yellowhammer.designerxml.cf.SpreadsheetRead;
import io.github.yellowhammer.designerxml.cf.ObjectRights;
import io.github.yellowhammer.designerxml.cf.RoleRightsCatalog;
import io.github.yellowhammer.designerxml.cf.RoleRightsFile;
import io.github.yellowhammer.designerxml.cf.SupportRules;
import io.github.yellowhammer.designerxml.cf.UiLabels;
import io.github.yellowhammer.designerxml.cf.CatalogFormDto;
import io.github.yellowhammer.designerxml.cf.CfDumpValidation;
import io.github.yellowhammer.designerxml.cf.CatalogFormEdit;
import io.github.yellowhammer.designerxml.cf.ConfigurationCatalogLister;
import io.github.yellowhammer.designerxml.cf.ConfigurationChildObjectLister;
import io.github.yellowhammer.designerxml.cf.ConfigurationRefTypeLister;
import io.github.yellowhammer.designerxml.cf.ConfigurationPropertiesDto;
import io.github.yellowhammer.bsl.BspVersions;
import io.github.yellowhammer.designerxml.cf.ConfigurationPropertiesEdit;
import io.github.yellowhammer.designerxml.cf.ExternalArtifactPropertiesDto;
import io.github.yellowhammer.designerxml.cf.FormContentDto;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyDictionary;
import io.github.yellowhammer.designerxml.cf.FormItemKind;
import io.github.yellowhammer.designerxml.cf.FormContentRead;
import io.github.yellowhammer.designerxml.cf.FormFillChecking;
import io.github.yellowhammer.designerxml.cf.FormListSchema;
import io.github.yellowhammer.designerxml.cf.GoldenScaffold;
import io.github.yellowhammer.designerxml.cf.ExternalArtifactPropertiesEdit;
import io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto;
import io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit;
import io.github.yellowhammer.designerxml.cf.MdQueryTables;
import io.github.yellowhammer.edt.EdtConfigurationLists;
import io.github.yellowhammer.edt.EdtConfigurationScaffold;
import io.github.yellowhammer.edt.EdtConfigurationProperties;
import io.github.yellowhammer.edt.EdtExchangePlanContent;
import io.github.yellowhammer.edt.EdtFormContent;
import io.github.yellowhammer.edt.EdtFormItemProperties;
import io.github.yellowhammer.edt.EdtFormItemStructureEdit;
import io.github.yellowhammer.edt.EdtSubsystemCommandInterface;
import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.designerxml.cf.AdoptedStates;
import io.github.yellowhammer.edt.EdtExtensionFeatures;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtSupportRules;
import io.github.yellowhammer.edt.EdtObjectOpen;
import io.github.yellowhammer.edt.EdtObjectProperties;
import io.github.yellowhammer.edt.EdtObjectStructure;
import io.github.yellowhammer.edt.EdtPropertyEnums;
import io.github.yellowhammer.designerxml.cf.MdObjectPropertyEnums;
import io.github.yellowhammer.designerxml.cf.MdObjectOpen;
import io.github.yellowhammer.designerxml.cf.FormGlobalCommands;
import io.github.yellowhammer.designerxml.cf.MdObjectStructureDto;
import io.github.yellowhammer.designerxml.cf.MdObjectStructureRead;
import io.github.yellowhammer.designerxml.cf.ProjectMetadataGraphBuilder;
import io.github.yellowhammer.designerxml.cf.ProjectMetadataGraphDto;
import io.github.yellowhammer.designerxml.cf.ProjectMetadataTreeBuilder;
import io.github.yellowhammer.designerxml.cf.ProjectMetadataTreeDto;
import io.github.yellowhammer.designerxml.cf.ProjectSourceDirs;
import io.github.yellowhammer.designerxml.cf.StandardCommandLabels;
import io.github.yellowhammer.designerxml.cf.SubsystemTreeBuilder;
import io.github.yellowhammer.onescript.OneScriptLibrary;
import jakarta.xml.bind.JAXBException;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;

import java.util.Map;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/**
 * Read-команды метаданных по параметрам из UTF-8 JSON-файла; результат — JSON в stdout.
 *
 * <p>Назначение и причины — см. {@link CliParams}: канал обходит искажение не-ASCII путей в
 * {@code argv} процесса JVM на Windows, передавая пути через UTF-8 JSON. На stdout печатается
 * тот же JSON, что и у соответствующих одиночных read-подкоманд.
 */
@Command(
  name = "read-json",
  description =
    "Прочитать метаданные (свойства/структура/дерево/граф/списки) по параметрам из UTF-8 JSON-файла; "
      + "результат — JSON в stdout (надёжный обход искажения не-ASCII путей в argv JVM на Windows)."
)
final class ReadJsonCmd implements Callable<Integer> {

  @Option(
    names = "--params",
    required = true,
    description = "Путь к UTF-8 JSON с параметрами (поле op и поля операции). Сам путь должен быть ASCII."
  )
  Path paramsFile;

  @ParentCommand
  DesignerXmlCli root;

  @Override
  public Integer call() {
    CliParams p;
    try {
      p = CliParams.read(paramsFile, root::path);
    } catch (JsonSyntaxException e) {
      System.err.println("некорректный JSON параметров: " + e.getMessage());
      return 2;
    } catch (IllegalArgumentException e) {
      System.err.println(e.getMessage());
      return 2;
    } catch (IOException e) {
      System.err.println("не удалось прочитать файл параметров: " + e.getMessage());
      return 2;
    }
    try {
      System.out.println(dispatch(p));
      return 0;
    } catch (Exception e) {
      System.err.println(e.getMessage());
      return 2;
    }
  }

  /**
   * Выполняет read-операцию из {@code p.op}, переиспользуя сервисы чтения.
   *
   * @return JSON для stdout
   */
  /**
   * Что умеем читать в формате 1С:EDT.
   *
   * Остальное - формы, схемы компоновки, правила поставки и внешние обработки:
   * это отдельные форматы, и молчать о них нельзя, иначе вызывающая программа
   * получит пустой ответ вместо объяснения.
   */
  private static final java.util.Set<String> EDT_OPERATIONS = java.util.Set.of(
    "project-metadata-tree",
    "cf-md-graph",
    "cf-md-object-get",
    "cf-md-object-structure-get",
    "cf-md-query-tables",
    "cf-md-object-enums",
    "cf-md-object-open-get",
    "cf-md-subsystem-tree",
    "cf-configuration-properties-get",
    "cf-list-catalogs",
    "cf-list-child-objects",
    "cf-list-all-child-objects",
    "cf-list-ref-types",
    "cf-role-rights-get",
    "cf-object-rights-get",
    "cf-md-exchange-plan-content-get",
    "cf-md-predefined-get",
    "cf-md-child-choice-get",
    "cf-md-object-inheritance-get",
    "cf-md-additional-indexes-get",
    "cf-md-characteristics-get",
    "cf-md-standard-attributes-get",
    "cf-md-characteristics-options",
    "cf-object-composition-get",
    "cf-filter-criterion-fields",
    "cf-md-subsystem-command-interface-get",
    "external-artifact-properties-get",
    "cf-form-attribute-borrow-files",
    "cf-form-content-get",
    "cf-form-item-properties",
    "cf-form-item-kinds",
    "cf-form-standard-commands",
    "cf-form-global-commands",
    "cf-dcs-info",
    "cf-dcs-settings-info",
    "cf-dcs-validate",
    "cf-dcs-type-dictionary",
    "cf-template-content-kind",
    "cf-job-schedule-get",
    "cf-spreadsheet-get",
    "bsp-libraries-get",
    "cf-support-object-get",
    "cf-support-get",
    "cf-support-object-states",
    "cf-enum-labels");

  /** Отказывает в чтении того, чего в формате 1С:EDT ещё не умеем. */
  private static void refuseEdtRead(CliParams p) {
    boolean edt = EdtLayout.isObjectFile(p.objectXml)
      || EdtLayout.isObjectFile(p.configurationXml)
      || EdtLayout.isFormFile(p.formXml);
    if (edt && !EDT_OPERATIONS.contains(p.op)) {
      throw new IllegalArgumentException(
        "Чтение \"" + p.op + "\" в формате 1С:EDT пока не поддержано.");
    }
  }

  /**
   * Правила поддержки проекта EDT: тот же ответ, что у выгрузки, из файла поставки.
   *
   * @return ответ либо {@code null}, если операция не о поддержке или файлы не в проекте EDT
   */
  private static String readEdtSupport(CliParams p, Gson gson) throws IOException {
    switch (p.op) {
      case "cf-support-get" -> {
        java.nio.file.Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        if (!EdtLayout.isObjectFile(configuration)) {
          return null;
        }
        EdtSupportRules.Rules rules = EdtSupportRules.read(configuration);
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("vendor", rules.vendor);
        out.put("version", rules.version);
        out.put("name", rules.name);
        out.put("rulesEnabled", rules.editingEnabled);
        out.put("vendorPayloadPresent", !rules.isEmpty());
        out.put("editingEnabled", rules.editingEnabled);
        out.put("configurationState", rules.configurationState());
        out.put("rootState", EdtSupportRules.objectState(configuration));
        out.put("generationId", rules.generationId);
        out.put("objectCount", rules.modeByUuid.size());
        return gson.toJson(out);
      }
      case "cf-support-object-states" -> {
        java.nio.file.Path file = p.reqPath(p.objectXml, "objectXml");
        return EdtSupportRules.sourceRoot(file) == null ? null : gson.toJson(EdtSupportRules.statesForObject(file));
      }
      case "cf-support-object-get" -> {
        java.nio.file.Path file = p.reqPath(p.objectXml, "objectXml");
        if (EdtSupportRules.sourceRoot(file) == null) {
          return null;
        }
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        try {
          EdtSupportRules.ensureEditable(file);
          out.put("editable", true);
        } catch (IllegalStateException e) {
          out.put("editable", false);
          out.put("reason", e.getMessage());
        }
        EdtSupportRules.Rules rules = EdtSupportRules.read(file);
        out.put("state", EdtSupportRules.objectState(file));
        if (!rules.isEmpty()) {
          out.put("vendor", rules.vendor);
          out.put("version", rules.version);
          out.put("configurationState", rules.configurationState());
          out.put("generationId", rules.generationId);
        }
        return gson.toJson(out);
      }
      default -> {
        return null;
      }
    }
  }

  private static MdObjectPropertiesDto readObject(Path file, CliParams p) throws IOException, JAXBException {
    return EdtLayout.isObjectFile(file)
      ? EdtObjectProperties.readDto(file, EdtModel.bundled())
      : MdObjectPropertiesEdit.readDto(file, p.version());
  }

  private static String dispatch(CliParams p) throws Exception {
    // Правила поддержки учитываются, пока вызывающая программа не сказала иначе
    SupportRules.setEnforced(!p.ignoreSupport);
    refuseEdtRead(p);
    Gson gson = new GsonBuilder().disableHtmlEscaping().create();
    String edtSupport = readEdtSupport(p, gson);
    if (edtSupport != null) {
      return edtSupport;
    }
    switch (p.op) {
      case "bsp-external-versions-get": {
        Map<String, String> versions = new java.util.LinkedHashMap<>();
        for (String module : p.moduleFiles == null ? java.util.List.<String>of() : p.moduleFiles) {
          String version = BspVersions.externalVersion(p.path(module));
          if (version != null) {
            versions.put(module, version);
          }
        }
        return gson.toJson(versions);
      }
      case "bsp-libraries-get": {
        Path file = p.reqPath(p.configurationXml, "configurationXml");
        return gson.toJson(BspVersions.libraries(file, EdtLayout.isObjectFile(file), p.name));
      }
      case "cf-metadata-file-info": {
        Path file = p.reqPath(p.objectXml, "objectXml");
        String schema = MetaDataObjectHeadReader.readFileSchemaFlag(file);
        boolean extension = "Configuration.xml".equalsIgnoreCase(file.getFileName().toString())
          && ObjectBelongingReader.read(file) != null;
        return gson.toJson(Map.of("schemaVersion", schema, "configurationExtension", extension));
      }
      case "cf-template-content-kind": {
        return gson.toJson(ChildContentFile.templateKind(p.reqPath(p.objectXml, "objectXml")));
      }
      case "cf-md-object-get": {
        MdObjectPropertiesDto dto = readObject(p.reqPath(p.objectXml, "objectXml"), p);
        if (AdoptedStates.ADOPTED.equals(dto.objectBelonging)) {
          EdtExtensionFeatures.apply(dto, EdtModel.bundled());
        }
        return gson.toJson(dto);
      }
      case "cf-enum-labels": {
        // Значения формата и подписи платформы одним словарём: у потребителя своих копий нет
        java.util.Map<String, Object> labels = new java.util.LinkedHashMap<>();
        labels.put("values", EnumValueLabels.all());
        labels.put("byProperty", EnumValueLabels.byProperty());
        labels.put("rights", UiLabels.rights());
        labels.put("rightsByKind", RoleRightsCatalog.rightsByKind());
        labels.put("requiresByKind", RoleRightsCatalog.requiresByKind());
        labels.put("commandGroups", UiLabels.commandGroups());
        labels.put("objectStandardCommands", UiLabels.objectStandardCommands());
        labels.put("objectKinds", UiLabels.objectKinds());
        return gson.toJson(labels);
      }
      case "cf-format-versions": {
        // Форматы и линейки платформы одним списком: своей копии у потребителя нет
        java.util.List<Map<String, String>> formats = new java.util.ArrayList<>();
        SourceFormat scaffold = p.format == null ? null : SourceFormat.fromCliName(p.format);
        for (SchemaVersion version : SchemaVersion.values()) {
          if ((scaffold == SourceFormat.DESIGNER && !GoldenScaffold.canScaffold(version))
            || (scaffold == SourceFormat.EDT && !EdtConfigurationScaffold.canScaffold(version))) {
            continue;
          }
          Map<String, String> format = new java.util.LinkedHashMap<>();
          format.put("version", version.metadataObjectVersionAttribute());
          format.put("platform", version.platformLine());
          formats.add(format);
        }
        return gson.toJson(formats);
      }
      case "cf-md-object-enums": {
        // Без версии формата словарь спрашивают для проекта EDT: у него значения свои
        return gson.toJson(p.schemaVersion == null || p.schemaVersion.isBlank()
          ? EdtPropertyEnums.all(EdtModel.bundled())
          : MdObjectPropertyEnums.forVersion(p.version()));
      }
      case "cf-md-object-structure-get": {
        java.nio.file.Path structureFile = p.reqPath(p.objectXml, "objectXml");
        MdObjectStructureDto dto = EdtLayout.isObjectFile(structureFile)
          ? EdtObjectStructure.read(structureFile, EdtModel.bundled())
          : MdObjectStructureRead.read(structureFile, p.version());
        return gson.toJson(dto);
      }
      case "cf-md-query-tables": {
        java.nio.file.Path objectFile = p.reqPath(p.objectXml, "objectXml");
        // serializeNulls: поле без выводимого типа приходит с type: null, а не без ключа
        Gson withNulls = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
        return withNulls.toJson(MdQueryTables.read(
          objectFile, EdtLayout.isObjectFile(objectFile) ? null : p.version(), p.lang));
      }
      case "cf-md-object-open-get": {
        java.nio.file.Path root = p.reqPath(p.projectRoot, "projectRoot");
        String objectPath = p.req(p.objectXml, "objectXml");
        MdObjectOpen.Target target = EdtLayout.isObjectFile(objectPath)
          ? EdtObjectOpen.resolve(root, p.req(p.type, "type"), root.resolve(objectPath))
          : MdObjectOpen.resolve(p.req(p.type, "type"), root, objectPath);
        if (target == null) {
          throw new IllegalArgumentException("для этого объекта нечего открывать");
        }
        return gson.toJson(target);
      }
      case "external-artifact-properties-get": {
        java.nio.file.Path artifact = p.reqPath(p.objectXml, "objectXml");
        ExternalArtifactPropertiesDto dto = EdtLayout.isObjectFile(artifact)
          ? EdtObjectProperties.readExternalDto(artifact, EdtModel.bundled())
          : ExternalArtifactPropertiesEdit.read(artifact, p.version());
        return gson.toJson(dto);
      }
      case "cf-configuration-properties-get": {
        java.nio.file.Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        ConfigurationPropertiesDto dto = EdtLayout.isObjectFile(configuration)
          ? EdtConfigurationProperties.read(configuration, EdtModel.bundled())
          : ConfigurationPropertiesEdit.read(configuration, p.version());
        return gson.toJson(dto);
      }
      case "cf-catalog-form-get": {
        CatalogFormDto dto = CatalogFormEdit.readDto(p.reqPath(p.objectXml, "objectXml"), p.version());
        return gson.toJson(dto);
      }
      case "cf-form-item-properties": {
        // Без версии формата палитру спрашивают для формы EDT: свойства у неё свои
        return gson.toJson(p.schemaVersion == null || p.schemaVersion.isBlank()
          ? p.formXml == null || p.formXml.isBlank()
            ? EdtFormItemProperties.all(EdtModel.bundled())
            : EdtFormItemProperties.all(EdtModel.bundled(), p.reqPath(p.formXml, "formXml"))
          : FormItemPropertyDictionary.forVersion(p.version()));
      }
      case "cf-form-item-kinds": {
        return gson.toJson(EdtLayout.isFormFile(p.formXml)
          ? EdtFormItemStructureEdit.itemKinds(p.reqPath(p.formXml, "formXml"), EdtModel.bundled())
          : FormItemKind.available(p.version(), null));
      }
      case "cf-form-global-commands": {
        Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        return gson.toJson(FormGlobalCommands.read(configuration, EdtLayout.isObjectFile(configuration) ? null : p.version()));
      }
      case "cf-form-standard-commands": {
        return gson.toJson(StandardCommandLabels.dto());
      }
      case "cf-form-list-schema": {
        var input = gson.fromJson(p.req(p.payloadJson, "payloadJson"), FormListSchema.Input.class);
        return gson.toJson(FormListSchema.create(p.req(p.name, "name"), input, p.version()));
      }
      case "cf-form-list-settings-preview": {
        var edit = gson.fromJson(p.req(p.payloadJson, "payloadJson"), FormListSchema.Edit.class);
        return gson.toJson(FormListSchema.preview(p.req(p.name, "name"), edit));
      }
      case "cf-form-attribute-borrow-files":
        return gson.toJson(BorrowedFormAttribute.relatedFiles(p.reqPath(p.formXml, "formXml"),
          p.reqPath(p.configurationXml, "configurationXml"), p.reqPath(p.mainConfigurationXml, "mainConfigurationXml"),
          p.req(p.name, "name")));
      case "cf-form-content-get": {
        java.nio.file.Path form = p.reqPath(p.formXml, "formXml");
        FormContentDto dto = EdtLayout.isFormFile(p.formXml)
          ? EdtFormContent.read(form, EdtModel.bundled())
          : FormContentRead.read(form, p.version());
        dto.requiredPaths = FormFillChecking.requiredPaths(dto,
            p.configurationXml == null || p.configurationXml.isBlank() ? null : p.path(p.configurationXml),
            EdtLayout.isFormFile(p.formXml) ? null : p.version());
        return gson.toJson(dto);
      }
      case "cf-role-rights-get": {
        var role = p.reqPath(p.objectXml, "objectXml");
        return "attributes".equals(p.tag)
          ? gson.toJson(RoleRightsFile.attributeNames(role))
          : gson.toJson(RoleRightsFile.read(role));
      }
      case "cf-object-rights-get": {
        return gson.toJson(ObjectRights.read(p.reqPath(p.objectXml, "objectXml")));
      }
      case "cf-dcs-info": {
        return gson.toJson(DcsRead.info(p.reqPath(p.objectXml, "objectXml"), p.version()));
      }
      case "cf-dcs-settings-info": {
        return gson.toJson(DcsSettingsRead.info(p.reqPath(p.objectXml, "objectXml"), p.version(), p.variant));
      }
      case "cf-dcs-type-dictionary": {
        return gson.toJson(DcsTypeDictionary.read(p.reqPath(p.objectXml, "objectXml"), p.version()));
      }
      case "cf-job-schedule-get": {
        return gson.toJson(JobSchedule.read(p.reqPath(p.objectXml, "objectXml")));
      }
      case "cf-spreadsheet-get": {
        return gson.toJson(SpreadsheetRead.read(p.reqPath(p.objectXml, "objectXml"), p.version()));
      }
      case "cf-dcs-validate": {
        return gson.toJson(p.strict
          ? DcsXsdValidation.validate(p.reqPath(p.objectXml, "objectXml"), p.version())
          : DcsRead.validate(p.reqPath(p.objectXml, "objectXml"), p.version()));
      }
      case "cf-support-get": {
        java.nio.file.Path root = p.reqPath(p.configurationXml, "configurationXml").toAbsolutePath().getParent();
        SupportRules.Rules rules = SupportRules.read(root);
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("vendor", rules.vendor);
        out.put("version", rules.version);
        out.put("name", rules.name);
        out.put("rulesEnabled", rules.rulesEnabled);
        out.put("vendorPayloadPresent", rules.vendorPayloadPresent);
        // Файл правил есть, но не разобран: условия поставки неизвестны, правка закрыта
        out.put("unreadable", rules.unreadable);
        out.put("editingEnabled", rules.editingEnabled());
        out.put("configurationState", rules.configurationState());
        // правило самого корня: им конфигурация закрыта или открыта для правки
        out.put("rootState", SupportRules.objectState(p.reqPath(p.configurationXml, "configurationXml")));
        out.put("generationId", rules.generationId);
        out.put("objectCount", rules.modeByUuid.size());
        return gson.toJson(out);
      }
      case "cf-support-object-states": {
        // Состояния объекта и его подчинённых одним чтением: дерево красит формы и макеты
        return gson.toJson(SupportRules.statesForObject(p.reqPath(p.objectXml, "objectXml")));
      }
      case "cf-support-object-get": {
        java.nio.file.Path objectXml = p.reqPath(p.objectXml, "objectXml");
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        try {
          SupportRules.ensureEditable(objectXml);
          out.put("editable", true);
        } catch (IllegalStateException e) {
          out.put("editable", false);
          out.put("reason", e.getMessage());
        }
        // Состояние самого объекта: он бывает снят с поддержки в конфигурации на поддержке
        out.put("state", SupportRules.objectState(objectXml));
        SupportRules.Rules rules = SupportRules.rulesFor(objectXml);
        if (rules != null && !rules.isEmpty()) {
          out.put("vendor", rules.vendor);
          out.put("version", rules.version);
          out.put("configurationState", rules.configurationState());
          out.put("generationId", rules.generationId);
        }
        return gson.toJson(out);
      }
      case "cf-md-subsystem-command-interface-get": {
        java.nio.file.Path subsystemXml = p.reqPath(p.objectXml, "objectXml");
        java.util.Map<String, Object> model = SubsystemCommandInterfaceFile.toJsonModel(
          EdtLayout.isObjectFile(subsystemXml)
            ? EdtSubsystemCommandInterface.read(subsystemXml)
            : SubsystemCommandInterfaceFile.read(subsystemXml));
        boolean configuration = subsystemXml.endsWith(CfLayout.CONFIGURATION_XML)
            || subsystemXml.endsWith(EdtLayout.CONFIGURATION_MDO);
        java.util.List<SubsystemCommandInterfaceFile.DefaultCommand> defaults = configuration ? java.util.List.of()
            : SubsystemCommandInterfaceFile.defaultsForContent(subsystemXml,
                EdtLayout.isObjectFile(subsystemXml) ? null : p.version(), readObject(subsystemXml, p).contentRefs);
        model.put("contentCommands", defaults.stream().map(SubsystemCommandInterfaceFile.DefaultCommand::command)
            .filter(command -> !command.endsWith(".StandardCommand.Create")
                && !command.endsWith(".StandardCommand.CreateFolder")).toList());
        model.put("commandDefaults", defaults);
        if (p.roles != null) {
          model.put("allowedCommands", SubsystemCommandInterfaceFile.allowedCommands(subsystemXml, defaults, p.roles));
        }
        return gson.toJson(model);
      }
      case "cf-filter-criterion-fields": {
        Path file = p.reqPath(p.objectXml, "objectXml");
        return gson.toJson(ObjectComposition.criterionFields(file, EdtLayout.isObjectFile(file) ? null : p.version()));
      }
      case "cf-object-composition-get": {
        var object = p.reqPath(p.objectXml, "objectXml");
        return gson.toJson(ObjectComposition.read(object, EdtLayout.isObjectFile(object) ? null : p.version(),
          p.req(p.tag, "tag")));
      }
      case "cf-md-object-inheritance-get": {
        Path file = p.reqPath(p.objectXml, "objectXml");
        return gson.toJson(ObjectPropertyInheritance.read(file, p.reqPath(p.configurationXml, "configurationXml"),
          EdtLayout.isObjectFile(file) ? null : p.version()));
      }
      case "cf-md-child-choice-get": {
        return gson.toJson(ChildChoiceProperties.read(p.reqPath(p.objectXml, "objectXml"),
          p.req(p.kind, "kind"), p.req(p.name, "name"), p.tabularSection));
      }
      case "cf-md-standard-attributes-get": {
        var object = p.reqPath(p.objectXml, "objectXml");
        return gson.toJson(StandardAttributeProperties.read(object, EdtLayout.isObjectFile(object) ? null : p.version()));
      }
      case "cf-md-characteristics-get": {
        var object = p.reqPath(p.objectXml, "objectXml");
        return gson.toJson(ObjectCharacteristics.readForEditor(object,
          EdtLayout.isObjectFile(object) || p.schemaVersion == null || p.schemaVersion.isBlank() ? null : p.version()));
      }
      case "cf-md-characteristics-options": {
        var object = p.reqPath(p.objectXml, "objectXml");
        return gson.toJson(ObjectCharacteristics.options(object, EdtLayout.isObjectFile(object) ? null : p.version(),
          p.name, "fields".equals(p.variant)));
      }
      case "cf-md-additional-indexes-get": {
        var object = p.reqPath(p.objectXml, "objectXml");
        return gson.toJson(AdditionalIndexes.read(object, EdtLayout.isObjectFile(object) ? null : p.version()));
      }
      case "cf-md-predefined-get": {
        return gson.toJson(PredefinedData.read(p.reqPath(p.objectXml, "objectXml")));
      }
      case "cf-md-exchange-plan-content-get": {
        java.nio.file.Path plan = p.reqPath(p.objectXml, "objectXml");
        return gson.toJson(EdtLayout.isObjectFile(plan)
          ? EdtExchangePlanContent.read(plan)
          : ExchangePlanContentFile.read(plan));
      }
      case "cf-list-ref-types": {
        java.nio.file.Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        return gson.toJson(EdtLayout.isObjectFile(configuration)
          ? EdtConfigurationLists.refTypes(configuration, EdtModel.bundled())
          : ConfigurationRefTypeLister.listRefTypes(configuration, p.version()));
      }
      case "cf-list-all-child-objects": {
        java.nio.file.Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        return gson.toJson(EdtLayout.isObjectFile(configuration)
          ? EdtConfigurationLists.all(configuration, EdtModel.bundled())
          : ConfigurationChildObjectLister.listAll(configuration, p.version()));
      }
      case "cf-list-child-objects": {
        java.nio.file.Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        String childTag = p.req(p.tag, "tag");
        var names = EdtLayout.isObjectFile(configuration)
          ? EdtConfigurationLists.names(configuration, EdtModel.bundled(), childTag)
          : ConfigurationChildObjectLister.listNames(configuration, p.version(), childTag);
        return ConfigurationCatalogLister.toJsonArray(names);
      }
      case "cf-validate-dump": {
        var findings = CfDumpValidation.validate(p.reqPath(p.cfRoot, "cfRoot"));
        return gson.toJson(findings);
      }
      case "cf-list-catalogs": {
        java.nio.file.Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        var names = EdtLayout.isObjectFile(configuration)
          ? EdtConfigurationLists.names(configuration, EdtModel.bundled(), "Catalog")
          : ConfigurationCatalogLister.listCatalogNames(configuration, p.version());
        return ConfigurationCatalogLister.toJsonArray(names);
      }
      case "cf-md-subsystem-tree": {
        java.nio.file.Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        var nodes = EdtLayout.isObjectFile(configuration)
          ? EdtConfigurationLists.subsystems(configuration, EdtModel.bundled())
          : SubsystemTreeBuilder.build(configuration, p.version());
        return gson.toJson(nodes);
      }
      case "project-metadata-tree": {
        ProjectMetadataTreeDto dto = ProjectMetadataTreeBuilder.build(
          p.reqPath(p.projectRoot, "projectRoot"),
          ProjectSourceDirs.fromNullable(p.cfDir, p.cfeDir, p.epfDir, p.erfDir, p.cfeDirs, p.epfDirs, p.erfDirs));
        return gson.toJson(dto);
      }
      case "onescript-library": {
        return gson.toJson(OneScriptLibrary.read(p.reqPath(p.projectRoot, "projectRoot"),
          p.oneScriptExcludedDirs == null ? java.util.List.of() : p.oneScriptExcludedDirs));
      }
      case "cf-md-graph": {
        ProjectMetadataGraphDto dto = ProjectMetadataGraphBuilder.build(
          p.reqPath(p.projectRoot, "projectRoot"),
          ProjectSourceDirs.fromNullable(p.cfDir, p.cfeDir, p.epfDir, p.erfDir, p.cfeDirs, p.epfDirs, p.erfDirs));
        return gson.toJson(dto);
      }
      default:
        throw new IllegalArgumentException("неизвестный read op: " + p.op);
    }
  }
}
