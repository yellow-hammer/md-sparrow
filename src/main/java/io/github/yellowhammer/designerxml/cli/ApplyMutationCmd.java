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
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import io.github.yellowhammer.bsl.BspVersions;
import io.github.yellowhammer.designerxml.Cancellation;
import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.cf.ChildChoiceProperties;
import io.github.yellowhammer.designerxml.cf.ObjectPropertyInheritance;
import io.github.yellowhammer.designerxml.cf.CfLayout;
import io.github.yellowhammer.designerxml.cf.CfMdObjectMutations;
import io.github.yellowhammer.designerxml.cf.ConfigurationLanguage;
import io.github.yellowhammer.designerxml.cf.ConfigurationPropertiesDto;
import io.github.yellowhammer.designerxml.cf.ConfigurationPropertiesEdit;
import io.github.yellowhammer.designerxml.cf.MetaDataObjectHeadReader;
import io.github.yellowhammer.designerxml.cf.EmptyCfScaffold;
import io.github.yellowhammer.designerxml.cf.BorrowedFormAttribute;
import io.github.yellowhammer.designerxml.cf.CfeBorrow;
import io.github.yellowhammer.designerxml.cf.ExchangePlanContentFile;
import io.github.yellowhammer.designerxml.cf.PredefinedData;
import io.github.yellowhammer.designerxml.cf.AdditionalIndexes;
import io.github.yellowhammer.designerxml.cf.ObjectCharacteristics;
import io.github.yellowhammer.designerxml.cf.StandardAttributeProperties;
import io.github.yellowhammer.designerxml.cf.ObjectComposition;
import io.github.yellowhammer.designerxml.cf.FormScaffold;
import io.github.yellowhammer.designerxml.cf.SupportRules;
import io.github.yellowhammer.designerxml.cf.DcsEdit;
import io.github.yellowhammer.designerxml.cf.DcsRead;
import io.github.yellowhammer.designerxml.cf.DcsSettingsEdit;
import io.github.yellowhammer.designerxml.cf.DcsTemplateScaffold;
import io.github.yellowhammer.designerxml.cf.JobSchedule;
import io.github.yellowhammer.designerxml.cf.SpreadsheetRead;
import io.github.yellowhammer.designerxml.cf.RoleRightsFile;
import io.github.yellowhammer.designerxml.cf.SubsystemCommandInterfaceFile;
import io.github.yellowhammer.designerxml.cf.MdContentMemberDto;
import io.github.yellowhammer.designerxml.cf.EmptyCfeScaffold;
import io.github.yellowhammer.designerxml.cf.ExternalArtifactKind;
import io.github.yellowhammer.designerxml.cf.ExternalArtifactMutations;
import io.github.yellowhammer.designerxml.cf.ExternalArtifactPropertiesDto;
import io.github.yellowhammer.designerxml.cf.ExternalArtifactPropertiesEdit;
import io.github.yellowhammer.designerxml.cf.FormCompositionEdit;
import io.github.yellowhammer.designerxml.cf.FormCommandInterface;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyChangeDto;
import io.github.yellowhammer.designerxml.cf.FormItemPropertyEdit;
import io.github.yellowhammer.designerxml.cf.FormItemStructureEdit;
import io.github.yellowhammer.designerxml.cf.MdObjectAdd;
import io.github.yellowhammer.designerxml.cf.MdObjectAddType;
import io.github.yellowhammer.designerxml.cf.MdObjectChildMutations;
import io.github.yellowhammer.designerxml.cf.MdObjectPropertiesDto;
import io.github.yellowhammer.designerxml.cf.MdObjectPropertiesEdit;
import io.github.yellowhammer.designerxml.cf.NewExternalArtifactXml;
import io.github.yellowhammer.designerxml.cf.ObjectRights;
import io.github.yellowhammer.designerxml.staging.WriteSession;
import jakarta.xml.bind.JAXBException;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;

import io.github.yellowhammer.edt.EdtLayout;
import io.github.yellowhammer.edt.EdtConfigurationProperties;
import io.github.yellowhammer.edt.EdtConfigurationScaffold;
import io.github.yellowhammer.edt.EdtExchangePlanContent;
import io.github.yellowhammer.edt.EdtExtensionFeatures;
import io.github.yellowhammer.edt.EdtModel;
import io.github.yellowhammer.edt.EdtMutationRouter;
import io.github.yellowhammer.edt.EdtObjectMutations;
import io.github.yellowhammer.edt.EdtBorrow;
import io.github.yellowhammer.edt.EdtExtensionScaffold;
import io.github.yellowhammer.edt.EdtExternalArtifacts;
import io.github.yellowhammer.edt.EdtFormCompositionEdit;
import io.github.yellowhammer.edt.EdtFormItemPropertyEdit;
import io.github.yellowhammer.edt.EdtFormItemStructureEdit;
import io.github.yellowhammer.edt.EdtDcsTemplates;
import io.github.yellowhammer.edt.EdtObjectScaffold;
import io.github.yellowhammer.edt.EdtSupportRules;
import io.github.yellowhammer.edt.EdtObjectProperties;
import io.github.yellowhammer.edt.EdtSubsystemCommandInterface;
import io.github.yellowhammer.edt.EdtObjectWriter;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Команды-изменения метаданных по параметрам из UTF-8 JSON-файла (мутации, set-операции, scaffold).
 *
 * <p>Назначение и причины — см. {@link CliParams}: канал обходит искажение не-ASCII значений в
 * {@code argv} процесса JVM на Windows, передавая пути и имена через UTF-8 JSON.
 */
@Command(
  name = "apply-mutation",
  description =
    "Выполнить изменение метаданных (мутация/set/scaffold) по параметрам из UTF-8 JSON-файла "
      + "(надёжный обход искажения не-ASCII аргументов в argv JVM на Windows)."
)
final class ApplyMutationCmd implements Callable<Integer> {

  /** Полезная нагрузка cf-role-rights-set: правки прав и флаги по умолчанию. */
  static final class RoleRightsPayload {
    java.util.List<RoleRightsFile.Edit> edits;
    java.util.List<RoleRightsFile.Template> templates;
    java.util.Map<String, Boolean> flags;
  }

  /** Полезная нагрузка cf-object-rights-set: правки прав ролей на объект. */
  static final class ObjectRightsPayload {
    java.util.List<ObjectRights.Edit> edits;
  }

  @Option(
    names = "--params",
    required = true,
    description = "Путь к UTF-8 JSON с параметрами (поле op и поля операции). Сам путь должен быть ASCII."
  )
  Path paramsFile;

  @ParentCommand
  DesignerXmlCli root;

  /** Открывает сеанс записи; тест подменяет его, чтобы сорвать публикацию. */
  java.util.function.Supplier<WriteSession> sessions = WriteSession::open;

  @Override
  public Integer call() {
    // Операция пишет в память сеанса; диск меняет только публикация в конце
    try (WriteSession session = sessions.get()) {
      return call(session);
    }
  }

  private Integer call(WriteSession session) {
    CliParams p;
    try {
      p = CliParams.read(paramsFile, value -> session.path(root.path(value)));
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
      if (p.expectedSha256 != null) {
        session.requireVersion(p.reqPath(p.objectXml, "objectXml"), p.expectedSha256);
      }
      if (CliParams.BATCH.equals(p.op)) {
        return batch(session, p);
      }
      String answer = dispatch(p);
      if (p.dryRun) {
        session.verify();
      } else {
        session.publish();
      }
      System.out.println(answer);
      return 0;
    } catch (IllegalArgumentException | IllegalStateException e) {
      // Отказ записи - это сообщение вызывающей программе, а не сбой: стек ей не нужен.
      System.err.println(e.getMessage());
      return 2;
    } catch (IOException | JAXBException e) {
      System.err.println(e.getMessage());
      return 2;
    }
  }

  /**
   * Пакет операций: все по порядку в одном сеансе записи, затем одна публикация.
   *
   * <p>Каждая операция видит правки предыдущих. Первый отказ отменяет весь пакет:
   * до публикации дело не доходит, и диск не меняется. Ответ - JSON-массив ответов
   * операций в их порядке.
   */
  private static Integer batch(WriteSession session, CliParams p) {
    if (p.operations == null || p.operations.isEmpty()) {
      System.err.println("в пакете нет операций: задайте их в operations");
      return 2;
    }
    java.util.List<String> answers = new java.util.ArrayList<>();
    for (int i = 0; i < p.operations.size(); i++) {
      String title = "Операция " + (i + 1) + p.operationName(i) + ": ";
      // Пакет прерывается только между операциями: до публикации диск не тронут
      Cancellation.checkpoint();
      forgetParsedFiles();
      try {
        answers.add(dispatch(p.operation(i)));
      } catch (JsonSyntaxException e) {
        System.err.println(title + "некорректный JSON параметров: " + e.getMessage());
        return 2;
      } catch (IllegalArgumentException | IllegalStateException | IOException | JAXBException e) {
        System.err.println(title + e.getMessage());
        return 2;
      }
    }
    try {
      if (p.dryRun) {
        session.verify();
      } else {
        session.publish();
      }
    } catch (IllegalStateException | IOException e) {
      System.err.println(e.getMessage());
      return 2;
    }
    System.out.println(new GsonBuilder().disableHtmlEscaping().create().toJson(answers));
    return 0;
  }

  /**
   * Забывает разобранное с диска между операциями пакета.
   *
   * <p>Кэши правил поддержки и языка текстов узнают правку по размеру и времени
   * файла, а язык зависит и от файлов языков, которых в ключе нет. Следующая
   * операция пакета читает их заново: правка предыдущей не останется незамеченной.
   */
  private static void forgetParsedFiles() {
    SupportRules.forget();
    ConfigurationLanguage.forget();
  }

  /** Правки, которые умеем и вне состава объекта. */
  private static final java.util.Set<String> EDT_WRITES = java.util.Set.of(
    "cf-md-object-set",
    "cf-md-object-patch",
    "cf-configuration-properties-set",
    "configuration-version-set",
    "cf-role-rights-set",
    "cf-object-rights-set",
    "cf-job-schedule-set",
    "cf-md-object-rename",
    "cf-md-object-delete",
    "cf-md-object-duplicate",
    "cf-md-exchange-plan-content-set",
    "cf-md-predefined-set",
    "cf-md-child-choice-set",
    "cf-md-object-inheritance-reset",
    "cf-md-additional-indexes-set",
    "cf-md-characteristics-set",
    "cf-md-standard-attributes-set",
    "cf-md-subsystem-command-visibility-set",
    "cf-md-subsystem-command-placement-set",
    "cf-md-subsystem-command-order-set",
    "cf-md-subsystem-subsystems-order-set",
    "cf-md-subsystem-groups-order-set",
    "external-artifact-properties-set",
    "add-md-object",
    "cf-form-add",
    "cf-md-form-delete",
    "cf-md-form-rename",
    "cf-md-template-rename",
    "cf-md-template-delete",
    "cf-form-item-properties-set",
    "cf-form-item-add",
    "cf-form-item-delete",
    "cf-form-item-rename",
    "cf-form-item-move",
    "cf-form-item-bind",
    "cf-form-attribute-borrow",
    "cf-form-attribute-add",
    "cf-form-attribute-delete",
    "cf-form-attribute-rename",
    "cf-form-attribute-set",
    "cf-form-command-add",
    "cf-form-command-delete",
    "cf-form-command-rename",
    "cf-form-command-set",
    "cf-form-parameter-add",
    "cf-form-parameter-delete",
    "cf-form-parameter-rename",
    "cf-form-parameter-set",
    "cf-form-event-set",
    "cf-form-command-interface-edit",
    "cf-dcs-template-add",
    "cf-dcs-template-remove",
    "init-empty-cfe",
    "cfe-borrow-object",
    "external-artifact-add",
    "external-artifact-rename",
    "external-artifact-duplicate",
    "external-artifact-delete",
    "cf-support-object-mode-set",
    "cf-support-element-mode-set",
    "cf-support-remove");

  /**
   * Правит проект 1С:EDT: состав конфигурации, объект, его формы и узлы.
   *
   * @return ответ команды либо {@code null}, если файлы не в формате EDT
   */
  private static String applyEdtMutation(CliParams p) throws IOException {
    if ("add-md-object".equals(p.op) && EdtLayout.isObjectFile(p.configurationXml)) {
      MdObjectAddType kind = MdObjectAddType.fromCliName(p.req(p.type, "type"));
      // Контракт синонима тот же, что у выгрузки конфигуратора
      if (kind != MdObjectAddType.CATALOG && (p.synonymEmpty || p.synonym != null)) {
        throw new IllegalArgumentException("synonym/synonymEmpty поддерживаются только для type CATALOG");
      }
      java.nio.file.Path configuration = p.reqPath(p.configurationXml, "configurationXml");
      if (p.autoName) {
        return EdtObjectScaffold.addWithNextAvailableName(
          configuration, EdtModel.bundled(), kind, p.synonym, p.synonymEmpty);
      }
      String name = p.req(p.name, "name");
      EdtObjectScaffold.add(configuration, EdtModel.bundled(), kind, name, p.synonym, p.synonymEmpty);
      return name;
    }
    if ("cf-form-item-properties-set".equals(p.op) && EdtLayout.isFormFile(p.formXml)) {
      FormItemPropertyChangeDto[] changes = parsePayload(p, FormItemPropertyChangeDto[].class);
      EdtFormItemPropertyEdit.apply(
        p.reqPath(p.formXml, "formXml"), EdtModel.bundled(), java.util.Arrays.asList(changes));
      return "OK";
    }
    if (p.op.startsWith("cf-form-") && EdtLayout.isFormFile(p.formXml)) {
      String structure = applyEdtFormItemStructure(p);
      if (structure != null) {
        return structure;
      }
      String composition = applyEdtFormComposition(p);
      if (composition != null) {
        return composition;
      }
    }
    // Расширение и внешний объект заводятся рядом с проектом расширяемой конфигурации
    if ("init-empty-cfe".equals(p.op) && EdtLayout.isObjectFile(p.mainConfigurationXml)) {
      EmptyCfeScaffold.Purpose purpose = p.purpose == null || p.purpose.isBlank()
        ? EmptyCfeScaffold.Purpose.CUSTOMIZATION
        : EmptyCfeScaffold.Purpose.fromCliName(p.purpose);
      EdtExtensionScaffold.create(
        p.path(p.mainConfigurationXml),
        p.reqPath(p.targetCfeRoot, "targetCfeRoot"),
        p.req(p.name, "name"),
        p.synonym,
        p.namePrefix,
        purpose,
        EdtModel.bundled());
      return "OK";
    }
    if ("external-artifact-add".equals(p.op) && EdtLayout.isObjectFile(p.mainConfigurationXml)) {
      return EdtExternalArtifacts.create(
        p.reqPath(p.artifactsRoot, "artifactsRoot"),
        p.path(p.mainConfigurationXml),
        p.req(p.name, "name"),
        ExternalArtifactKind.fromCli(p.req(p.kind, "kind"))).toString();
    }
    if ("external-artifact-add".equals(p.op) && SourceFormat.fromCliName(p.format) == SourceFormat.EDT) {
      return EdtExternalArtifacts.create(
        p.reqPath(p.artifactsRoot, "artifactsRoot"),
        p.req(p.name, "name"),
        ExternalArtifactKind.fromCli(p.req(p.kind, "kind")),
        p.req(p.runtimeVersion, "runtimeVersion")).toString();
    }
    if ("cf-support-remove".equals(p.op) && EdtLayout.isObjectFile(p.configurationXml)) {
      EdtSupportRules.removeSupport(p.path(p.configurationXml), p.expectedGeneration);
      return "OK";
    }
    // Субъект поддержки бывает и формой, и модулем: формат виден по проекту вокруг файла
    boolean inEdtProject = p.objectXml != null && !p.objectXml.isBlank()
      && EdtSupportRules.sourceRoot(p.path(p.objectXml)) != null;
    if ("cf-support-object-mode-set".equals(p.op) && inEdtProject) {
      EdtSupportRules.setModeForFile(
        p.path(p.objectXml), supportMode(p), "children".equals(p.tag), p.expectedGeneration);
      return "OK";
    }
    if ("cf-support-element-mode-set".equals(p.op) && inEdtProject) {
      EdtSupportRules.setModeForElement(
        p.path(p.objectXml), p.req(p.tag, "tag"), supportMode(p), p.expectedGeneration);
      return "OK";
    }
    if (!EdtLayout.isObjectFile(p.objectXml)) {
      return null;
    }
    // Права лежат в файлах ролей: запрет поставщика проверяется у каждой роли
    if ("cf-object-rights-set".equals(p.op)) {
      return applyObjectRights(p);
    }
    refuseLockedEdt(p);
    switch (p.op) {
      case "cfe-borrow-object" -> {
        return EdtBorrow.borrowObject(
          p.reqPath(p.objectXml, "objectXml"),
          p.reqPath(p.configurationXml, "configurationXml"),
          EdtModel.bundled(), p.name).toString();
      }
      case "external-artifact-rename" -> {
        return EdtExternalArtifacts.rename(p.reqPath(p.objectXml, "objectXml"), p.req(p.newName, "newName")).toString();
      }
      case "external-artifact-duplicate" -> {
        return EdtExternalArtifacts.duplicate(p.reqPath(p.objectXml, "objectXml"), p.req(p.newName, "newName")).toString();
      }
      case "external-artifact-delete" -> {
        EdtExternalArtifacts.delete(p.reqPath(p.objectXml, "objectXml"));
        return "OK";
      }
      default -> {
        // Остальные операции над объектом разбираются ниже
      }
    }
    // Объект в EDT - это каталог целиком, поэтому у операций над ним свой код
    switch (p.op) {
      case "cf-form-add" -> {
        EdtObjectScaffold.addForm(p.reqPath(p.objectXml, "objectXml"), EdtModel.bundled(), p.req(p.name, "name"));
        return "OK";
      }
      case "cf-dcs-template-add" -> {
        EdtDcsTemplates.add(
          p.reqPath(p.objectXml, "objectXml"), EdtModel.bundled(), p.req(p.name, "name"), p.makeMain);
        return "OK";
      }
      case "cf-dcs-template-remove" -> {
        EdtDcsTemplates.remove(p.reqPath(p.objectXml, "objectXml"), EdtModel.bundled(), p.req(p.name, "name"));
        return "OK";
      }
      case "cf-md-form-delete" -> {
        EdtObjectScaffold.deleteForm(p.reqPath(p.objectXml, "objectXml"), p.req(p.name, "name"));
        return "OK";
      }
      case "cf-md-form-rename" -> {
        EdtObjectScaffold.renameForm(
          p.reqPath(p.objectXml, "objectXml"), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      }
      case "cf-md-template-rename" -> {
        EdtDcsTemplates.renameObjectTemplate(
          p.reqPath(p.objectXml, "objectXml"), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      }
      case "cf-md-template-delete" -> {
        EdtDcsTemplates.deleteObjectTemplate(p.reqPath(p.objectXml, "objectXml"), p.req(p.name, "name"));
        return "OK";
      }
      case "cf-md-object-rename" -> {
        EdtObjectMutations.rename(
          p.reqPath(p.configurationXml, "configurationXml"),
          p.reqPath(p.objectXml, "objectXml"),
          p.req(p.tag, "tag"),
          p.req(p.oldName, "oldName"),
          p.req(p.newName, "newName"));
        return "OK";
      }
      case "cf-md-object-delete" -> {
        EdtObjectMutations.delete(
          p.reqPath(p.configurationXml, "configurationXml"),
          p.reqPath(p.objectXml, "objectXml"),
          p.req(p.tag, "tag"),
          p.req(p.name, "name"));
        return "OK";
      }
      case "cf-md-object-duplicate" -> {
        EdtObjectMutations.duplicate(
          p.reqPath(p.configurationXml, "configurationXml"),
          p.reqPath(p.objectXml, "objectXml"),
          p.req(p.tag, "tag"),
          p.req(p.sourceName, "sourceName"),
          p.req(p.newName, "newName"));
        return "OK";
      }
      default -> {
        // Остальное правит общий разбор команд состава
      }
    }
    if (!EdtMutationRouter.handles(p.op)) {
      return null;
    }
    EdtMutationRouter.apply(
      p.op,
      p.reqPath(p.objectXml, "objectXml"),
      EdtModel.bundled(),
      new EdtMutationRouter.Arguments(
        p.name,
        p.oldName,
        p.newName,
        p.sourceName,
        p.tabularSection,
        // Порядок узлов приходит списком имён и нужен только перестановке
        p.op.endsWith("-reorder") ? parseNameList(p) : java.util.List.of()));
    return "OK";
  }

  /**
   * Отказывает в правке объекта или элемента проекта EDT, которые заперты поставщиком.
   *
   * Заимствование читает объект, а не правит его, поэтому запрет его не касается.
   */
  private static void refuseLockedEdt(CliParams p) throws IOException {
    if ("cfe-borrow-object".equals(p.op)) {
      return;
    }
    Path objectMdo = p.path(p.objectXml);
    EdtSupportRules.ensureEditable(objectMdo);
    if (!p.op.startsWith("cf-md-")) {
      return;
    }
    int lastDash = p.op.lastIndexOf('-');
    String field = lastDash < 0 ? null : ELEMENT_TARGET_BY_MODE.get(p.op.substring(lastDash + 1));
    if (field == null) {
      return;
    }
    String name = switch (field) {
      case "oldName" -> p.oldName;
      case "sourceName" -> p.sourceName;
      default -> p.name;
    };
    if (name == null || name.isBlank()) {
      return;
    }
    String path = p.tabularSection == null || p.tabularSection.isBlank() ? name : p.tabularSection + "/" + name;
    EdtSupportRules.ensureElementEditable(objectMdo, "element:" + p.op.substring(0, lastDash) + ":" + path);
  }

  /** Правка состава формы EDT; {@code null}, если операция не из них. */
  private static String applyEdtFormComposition(CliParams p) throws IOException {
    java.nio.file.Path form = p.reqPath(p.formXml, "formXml");
    EdtModel model = EdtModel.bundled();
    switch (p.op) {
      case "cf-form-attribute-add":
        return EdtFormCompositionEdit.addAttribute(form, model, p.req(p.payloadJson, "payloadJson"));
      case "cf-form-attribute-delete":
        EdtFormCompositionEdit.deleteAttribute(form, model, p.req(p.name, "name"));
        return "OK";
      case "cf-form-attribute-rename":
        EdtFormCompositionEdit.renameAttribute(form, model, p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-form-attribute-set":
        EdtFormCompositionEdit.setAttribute(form, model, p.req(p.name, "name"), p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-form-command-add":
        return EdtFormCompositionEdit.addCommand(form, model, p.req(p.payloadJson, "payloadJson"));
      case "cf-form-command-delete":
        EdtFormCompositionEdit.deleteCommand(form, model, p.req(p.name, "name"));
        return "OK";
      case "cf-form-command-rename":
        EdtFormCompositionEdit.renameCommand(form, model, p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-form-command-set":
        EdtFormCompositionEdit.setCommand(form, model, p.req(p.name, "name"), p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-form-parameter-add":
        EdtFormCompositionEdit.addParameter(form, model, p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-form-parameter-delete":
        EdtFormCompositionEdit.deleteParameter(form, model, p.req(p.name, "name"));
        return "OK";
      case "cf-form-parameter-rename":
        EdtFormCompositionEdit.renameParameter(form, model, p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-form-parameter-set":
        EdtFormCompositionEdit.setParameter(form, model, p.req(p.name, "name"), p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-form-event-set":
        EdtFormCompositionEdit.setEvent(form, model, p.itemId, p.req(p.event, "event"), p.handler, p.callType);
        return "OK";
      case "cf-form-command-interface-edit":
        EdtFormCompositionEdit.editCommandInterface(form, model, p.req(p.payloadJson, "payloadJson"));
        return "OK";
      default:
        return null;
    }
  }

  /** Структурная правка элемента формы EDT; {@code null}, если операция не из них. */
  private static String applyEdtFormItemStructure(CliParams p) throws IOException {
    java.nio.file.Path form = p.reqPath(p.formXml, "formXml");
    switch (p.op) {
      case "cf-form-item-add":
        return EdtFormItemStructureEdit.add(
          form, EdtModel.bundled(), p.parentId, p.beforeId, p.req(p.payloadJson, "payloadJson"));
      case "cf-form-item-delete":
        EdtFormItemStructureEdit.delete(form, EdtModel.bundled(), p.req(p.itemId, "itemId"));
        return "OK";
      case "cf-form-item-rename":
        EdtFormItemStructureEdit.rename(form, EdtModel.bundled(), p.req(p.itemId, "itemId"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-form-item-move":
        EdtFormItemStructureEdit.move(form, EdtModel.bundled(), p.req(p.itemId, "itemId"), p.parentId, p.beforeId);
        return "OK";
      case "cf-form-item-bind":
        EdtFormItemStructureEdit.bind(form, EdtModel.bundled(), p.req(p.itemId, "itemId"), p.req(p.dataPath, "dataPath"));
        return "OK";
      default:
        return null;
    }
  }

  /**
   * Отказывает в правках, которых для формата 1С:EDT ещё нет.
   *
   * Без внятного отказа правка ушла бы в разбор выгрузки конфигуратора и упала
   * бы там на первом же теге.
   */
  private static void refuseEdtWrite(CliParams p) {
    boolean edt = EdtLayout.isObjectFile(p.objectXml) || EdtLayout.isObjectFile(p.configurationXml);
    if (edt && !EDT_WRITES.contains(p.op) && !EdtMutationRouter.handles(p.op)) {
      throw new IllegalArgumentException(
        "Правка \"" + p.op + "\" в формате 1С:EDT пока не поддержана.");
    }
  }

  private static void writeObject(CliParams p, MdObjectPropertiesDto dto) throws IOException, JAXBException {
    Path file = p.reqPath(p.objectXml, "objectXml");
    if (EdtLayout.isObjectFile(file)) {
      EdtObjectWriter.writeDto(file, dto, EdtModel.bundled());
    } else {
      MdObjectPropertiesEdit.writeDto(
        file, p.version(), dto, EdtExtensionFeatures.byDesignerContainer(EdtModel.bundled(), dto.kind));
    }
  }

  private record ObjectPatch(JsonObject fields, List<ChildSynonym> synonyms, List<ChildFields> children) {
  }

  private record ChildSynonym(String kind, String name, String synonym) {
  }

  private record ChildFields(String kind, String name, String tabularSection, JsonObject fields) {
  }

  private static final java.util.Set<String> CHILD_PATCH_FIELDS = java.util.Set.of(
    "synonym", "comment", "type", "toolTip", "multiLine", "format", "editFormat", "extendedEdit", "fillChecking", "indexing", "fullTextSearch", "dataHistory", "use",
    "quickChoice", "createOnInput", "choiceHistoryOnInput", "choiceForm");

  /** Поля и синонимы накладываются на состояние файла в сеансе, после правок структуры. */
  private static void applyObjectPatch(CliParams p) throws IOException, JAXBException {
    ObjectPatch patch = parsePayload(p, ObjectPatch.class);
    if (patch == null || patch.fields() == null || patch.synonyms() == null) {
      throw new IllegalArgumentException("Укажите поля и синонимы для изменения свойств.");
    }
    Path file = p.reqPath(p.objectXml, "objectXml");
    var dto = EdtLayout.isObjectFile(file)
      ? EdtObjectProperties.readDto(file, EdtModel.bundled())
      : MdObjectPropertiesEdit.readDto(file, p.version());
    var gson = new Gson();
    JsonObject json = gson.toJsonTree(dto).getAsJsonObject();
    mergeFields(json, patch.fields());
    for (ChildSynonym edit : patch.synonyms()) {
      if (edit == null || edit.kind() == null || edit.name() == null || edit.synonym() == null
        || !java.util.Set.of("attributes", "tabularSections", "enumValues", "dimensions", "resources",
          "commands", "accountingFlags", "extDimensionAccountingFlags")
          .contains(edit.kind())) {
        throw new IllegalArgumentException("Некорректная правка синонима.");
      }
      childByName(json, edit.kind(), edit.name()).addProperty("synonym", edit.synonym());
    }
    if (patch.children() != null) {
      for (ChildFields edit : patch.children()) {
        if (edit == null || edit.kind() == null || edit.name() == null || edit.fields() == null
          || !java.util.Set.of("attributes", "dimensions", "resources", "addressingAttributes").contains(edit.kind())
          || edit.tabularSection() != null && !edit.kind().equals("attributes")
          || !CHILD_PATCH_FIELDS.containsAll(edit.fields().keySet())) {
          throw new IllegalArgumentException("Некорректная правка свойств реквизита.");
        }
        ChildChoiceProperties.ensureEditable(file, edit.kind(), edit.name(), edit.tabularSection());
        JsonObject owner = edit.tabularSection() == null ? json : childByName(json, "tabularSections", edit.tabularSection());
        JsonObject child = childByName(owner, edit.kind(), edit.name());
        edit.fields().entrySet().forEach(entry -> child.add(entry.getKey(), entry.getValue()));
      }
    }
    writeObject(p, gson.fromJson(json, MdObjectPropertiesDto.class));
  }

  private static JsonObject childByName(JsonObject owner, String kind, String name) {
    var children = owner.getAsJsonArray(kind);
    return (children == null ? java.util.stream.Stream.<JsonObject>empty()
      : children.asList().stream().map(JsonElement::getAsJsonObject))
      .filter(child -> name.equals(child.get("name").getAsString())).findFirst()
      .orElseThrow(() -> new IllegalArgumentException("Элемент состава не найден: " + name));
  }

  private static void mergeFields(JsonObject current, JsonObject edits) {
    edits.entrySet().forEach(entry -> {
      JsonElement before = current.get(entry.getKey());
      JsonElement after = entry.getValue();
      if (before != null && before.isJsonObject() && after.isJsonObject()) {
        mergeFields(before.getAsJsonObject(), after.getAsJsonObject());
      } else {
        current.add(entry.getKey(), after);
      }
    });
  }

  /** Правки прав ролей на объект, payload: {"edits":[{role,right,value}...]}. */
  private static String applyObjectRights(CliParams p) throws IOException {
    ObjectRightsPayload payload = new Gson().fromJson(p.req(p.payloadJson, "payloadJson"), ObjectRightsPayload.class);
    ObjectRights.apply(p.reqPath(p.objectXml, "objectXml"), payload == null ? null : payload.edits);
    return "OK";
  }

  /** Режим поддержки из name: 0 запретить, 1 разрешить, 2 снять с поддержки. */
  private static int supportMode(CliParams p) {
    String raw = p.req(p.name, "name");
    try {
      return Integer.parseInt(raw.trim());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Режим поддержки должен быть числом 0, 1 или 2, а не \"" + raw + "\".");
    }
  }

  /** Режимы правки существующего элемента: у цели есть своё правило поддержки. */
  private static final java.util.Map<String, String> ELEMENT_TARGET_BY_MODE = java.util.Map.of(
    "rename", "oldName",
    "delete", "name",
    "duplicate", "sourceName");

  /**
   * Отказывает в правке элемента, которому поставщик запретил изменение.
   *
   * <p>Правило заведено на каждый элемент объекта, поэтому разрешение на объект
   * не открывает его реквизиты: цель правки видна по имени операции.
   */
  private static void refuseLockedElement(CliParams p) throws IOException {
    if (p.op == null || !p.op.startsWith("cf-md-") || p.objectXml == null) {
      return;
    }
    int lastDash = p.op.lastIndexOf('-');
    if (lastDash < 0) {
      return;
    }
    String field = ELEMENT_TARGET_BY_MODE.get(p.op.substring(lastDash + 1));
    if (field == null) {
      return;
    }
    String name = switch (field) {
      case "oldName" -> p.oldName;
      case "sourceName" -> p.sourceName;
      default -> p.name;
    };
    if (name == null || name.isBlank()) {
      return;
    }
    String path = p.tabularSection == null || p.tabularSection.isBlank()
      ? name
      : p.tabularSection + "/" + name;
    SupportRules.ensureElementEditable(
      p.path(p.objectXml), "element:" + p.op.substring(0, lastDash) + ":" + path);
  }

  /**
   * Выполняет операцию из {@code p.op}, переиспользуя сервисы изменения.
   *
   * @return текст для stdout (как у одиночных подкоманд: {@code OK} либо имя созданного объекта)
   */
  private static String dispatch(CliParams p) throws IOException, JAXBException {
    // Правила поддержки учитываются, пока вызывающая программа не сказала иначе
    SupportRules.setEnforced(!p.ignoreSupport);
    // Состав правится в файлах его владельцев, их защиту проверяет ObjectComposition.
    if ("cf-object-composition-set".equals(p.op)) {
      Path object = p.reqPath(p.objectXml, "objectXml");
      var edits = parsePayload(p, ObjectComposition.Edit[].class);
      ObjectComposition.apply(object, EdtLayout.isObjectFile(object) ? null : p.version(),
        p.req(p.tag, "tag"), edits == null ? null : java.util.Arrays.asList(edits));
      return "OK";
    }
    refuseEdtWrite(p);
    if ("cf-form-attribute-borrow".equals(p.op)) {
      return BorrowedFormAttribute.borrow(p.reqPath(p.formXml, "formXml"),
        p.reqPath(p.configurationXml, "configurationXml"), p.reqPath(p.mainConfigurationXml, "mainConfigurationXml"),
        p.req(p.name, "name"), EdtLayout.isFormFile(p.formXml) ? null : p.version());
    }
    String edt = applyEdtMutation(p);
    if (edt != null) {
      return edt;
    }
    refuseLockedElement(p);
    // Остальные правки объекта проекта EDT идут общим разбором: запрет поставщика проверяется здесь
    if (p.objectXml != null && !p.objectXml.isBlank() && EdtSupportRules.sourceRoot(p.path(p.objectXml)) != null) {
      EdtSupportRules.ensureEditable(p.path(p.objectXml));
    }
    switch (p.op) {
      case "cf-md-object-delete":
        CfMdObjectMutations.delete(
          p.reqPath(p.configurationXml, "configurationXml"),
          p.reqPath(p.objectXml, "objectXml"),
          p.req(p.tag, "tag"),
          p.req(p.name, "name"));
        return "OK";
      case "cf-md-object-rename":
        CfMdObjectMutations.rename(
          p.reqPath(p.configurationXml, "configurationXml"),
          p.reqPath(p.objectXml, "objectXml"),
          p.req(p.tag, "tag"),
          p.req(p.oldName, "oldName"),
          p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-object-duplicate":
        CfMdObjectMutations.duplicate(
          p.reqPath(p.configurationXml, "configurationXml"),
          p.reqPath(p.objectXml, "objectXml"),
          p.req(p.tag, "tag"),
          p.req(p.sourceName, "sourceName"),
          p.req(p.newName, "newName"));
        return "OK";

      case "cf-md-attribute-add":
        MdObjectChildMutations.addAttribute(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-command-add":
        MdObjectChildMutations.addCommand(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-command-rename":
        MdObjectChildMutations.renameCommand(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-command-delete":
        MdObjectChildMutations.deleteCommand(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-command-reorder":
        MdObjectChildMutations.reorderCommands(
          p.reqPath(p.objectXml, "objectXml"), p.version(), parseNameList(p));
        return "OK";
      case "cf-md-attribute-rename":
        MdObjectChildMutations.renameAttribute(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-attribute-delete":
        MdObjectChildMutations.deleteAttribute(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-attribute-duplicate":
        MdObjectChildMutations.duplicateAttribute(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.sourceName, "sourceName"), p.req(p.newName, "newName"));
        return "OK";

      case "cf-md-subsystem-command-visibility-set": {
        java.util.List<SubsystemCommandInterfaceFile.CommandEntry> entries = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<
            java.util.List<SubsystemCommandInterfaceFile.CommandEntry>>() { }.getType());
        java.nio.file.Path visibilityOwner = p.reqPath(p.objectXml, "objectXml");
        if (EdtLayout.isObjectFile(visibilityOwner)) {
          SubsystemCommandInterfaceFile.Dto dto = EdtSubsystemCommandInterface.read(visibilityOwner);
          dto.visibility = entries;
          EdtSubsystemCommandInterface.write(visibilityOwner, dto);
        } else {
          SubsystemCommandInterfaceFile.writeVisibility(visibilityOwner, p.version(), entries);
        }
        return "OK";
      }
      case "cf-md-object-inheritance-reset": {
        Path file = p.reqPath(p.objectXml, "objectXml");
        var type = new com.google.gson.reflect.TypeToken<java.util.Map<String, String>>() { }.getType();
        java.util.Map<String, String> resets = new Gson().fromJson(p.req(p.payloadJson, "payloadJson"), type);
        ObjectPropertyInheritance.reset(file, EdtLayout.isObjectFile(file) ? null : p.version(), resets);
        return "OK";
      }
      case "cf-md-child-choice-set": {
        ChildChoiceProperties.write(p.reqPath(p.objectXml, "objectXml"), p.req(p.kind, "kind"),
          p.req(p.name, "name"), p.tabularSection, parsePayload(p, ChildChoiceProperties.Data.class));
        return "OK";
      }
      case "cf-md-standard-attributes-set": {
        var object = p.reqPath(p.objectXml, "objectXml");
        StandardAttributeProperties.write(object, EdtLayout.isObjectFile(object) ? null : p.version(),
          parsePayload(p, StandardAttributeProperties.Change.class));
        return "OK";
      }
      case "cf-md-characteristics-set": {
        ObjectCharacteristics.write(p.reqPath(p.objectXml, "objectXml"),
          parsePayload(p, ObjectCharacteristics.Data.class));
        return "OK";
      }
      case "cf-md-additional-indexes-set": {
        var object = p.reqPath(p.objectXml, "objectXml");
        AdditionalIndexes.write(object, EdtLayout.isObjectFile(object) ? null : p.version(),
          parsePayload(p, AdditionalIndexes.Data.class));
        return "OK";
      }
      case "cf-md-predefined-set": {
        var object = p.reqPath(p.objectXml, "objectXml");
        PredefinedData.write(object, EdtLayout.isObjectFile(object) ? null : p.version(),
          parsePayload(p, PredefinedData.Change.class));
        return "OK";
      }
      case "cf-md-exchange-plan-content-set": {
        java.util.List<MdContentMemberDto> members = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.List<MdContentMemberDto>>() { }.getType());
        java.nio.file.Path plan = p.reqPath(p.objectXml, "objectXml");
        if (EdtLayout.isObjectFile(plan)) {
          EdtExchangePlanContent.write(plan, members);
        } else {
          ExchangePlanContentFile.write(plan, p.version(), members);
        }
        return "OK";
      }
      case "cf-job-schedule-set": {
        JobSchedule.write(p.reqPath(p.objectXml, "objectXml"), parsePayload(p, JsonObject.class));
        return "OK";
      }
      case "cf-spreadsheet-set-cell": {
        SpreadsheetRead.setCell(p.reqPath(p.objectXml, "objectXml"), parsePayload(p, SpreadsheetRead.Change.class));
        return "OK";
      }
      case "cf-dcs-set-query":
        DcsRead.setQuery(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.tag, p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-dcs-add-calculated-field": {
        java.util.Map<String, String> field = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, String>>() { }.getType());
        DcsRead.addCalculatedField(
          p.reqPath(p.objectXml, "objectXml"), p.version(),
          field.get("dataPath"), field.get("expression"), field.get("title"));
        return "OK";
      }
      case "cf-dcs-add-data-set":
        DcsEdit.addDataSet(
          p.reqPath(p.objectXml, "objectXml"), p.version(),
          p.req(p.name, "name"), p.req(p.type, "type"), p.dataSource);
        return "OK";
      case "cf-dcs-remove-data-set":
        DcsEdit.removeDataSet(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-dcs-rename-data-set":
        DcsEdit.renameDataSet(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-dcs-set-data-set-props": {
        java.util.Map<String, Object> props = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.setDataSetProps(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"), props);
        return "OK";
      }
      case "cf-dcs-add-field": {
        java.util.Map<String, Object> field = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.addField(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.dataSet, "dataSet"), field);
        return "OK";
      }
      case "cf-dcs-set-field": {
        java.util.Map<String, Object> changes = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.setField(
          p.reqPath(p.objectXml, "objectXml"), p.version(),
          p.req(p.dataSet, "dataSet"), p.req(p.dataPath, "dataPath"), changes);
        return "OK";
      }
      case "cf-dcs-remove-field":
        DcsEdit.removeField(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.dataSet, "dataSet"), p.req(p.dataPath, "dataPath"));
        return "OK";
      case "cf-dcs-autofill-fields":
        // ответ: JSON со списками added и skipped
        return new GsonBuilder().disableHtmlEscaping().create().toJson(DcsEdit.autofillFields(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.dataSet, "dataSet")));
      case "cf-dcs-add-link": {
        java.util.Map<String, Object> link = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.addLink(p.reqPath(p.objectXml, "objectXml"), p.version(), link);
        return "OK";
      }
      case "cf-dcs-set-link": {
        java.util.Map<String, Object> link = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.setLink(p.reqPath(p.objectXml, "objectXml"), p.version(), p.reqIndex(), link);
        return "OK";
      }
      case "cf-dcs-remove-link":
        DcsEdit.removeLink(p.reqPath(p.objectXml, "objectXml"), p.version(), p.reqIndex());
        return "OK";
      case "cf-dcs-set-calculated-field": {
        java.util.Map<String, Object> field = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.setCalculatedField(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.dataPath, "dataPath"), field);
        return "OK";
      }
      case "cf-dcs-remove-calculated-field":
        DcsEdit.removeCalculatedField(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.dataPath, "dataPath"));
        return "OK";
      case "cf-dcs-add-total-field": {
        java.util.Map<String, Object> total = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.addTotalField(p.reqPath(p.objectXml, "objectXml"), p.version(), total);
        return "OK";
      }
      case "cf-dcs-set-total-field": {
        java.util.Map<String, Object> total = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.setTotalField(p.reqPath(p.objectXml, "objectXml"), p.version(), p.reqIndex(), total);
        return "OK";
      }
      case "cf-dcs-remove-total-field":
        DcsEdit.removeTotalField(p.reqPath(p.objectXml, "objectXml"), p.version(), p.reqIndex());
        return "OK";
      case "cf-dcs-add-parameter": {
        java.util.Map<String, Object> parameter = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.addParameter(p.reqPath(p.objectXml, "objectXml"), p.version(), parameter);
        return "OK";
      }
      case "cf-dcs-set-parameter": {
        java.util.Map<String, Object> parameter = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsEdit.setParameter(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"), parameter);
        return "OK";
      }
      case "cf-dcs-remove-parameter":
        DcsEdit.removeParameter(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-dcs-add-settings-variant": {
        // payload необязателен: без него представление варианта равно имени
        java.util.Map<String, Object> variantPayload = p.payloadJson == null || p.payloadJson.isBlank()
          ? java.util.Map.of()
          : new Gson().fromJson(
            p.payloadJson,
            new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.addSettingsVariant(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"), variantPayload);
        return "OK";
      }
      case "cf-dcs-remove-settings-variant":
        DcsSettingsEdit.removeSettingsVariant(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-dcs-set-settings-variant-props": {
        java.util.Map<String, Object> variantProps = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.setSettingsVariantProps(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"), variantProps);
        return "OK";
      }
      case "cf-dcs-add-structure-item": {
        java.util.Map<String, Object> structureItem = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.addStructureItem(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), structureItem);
        return "OK";
      }
      case "cf-dcs-remove-structure-item": {
        java.util.Map<String, Object> structurePath = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.removeStructureItem(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), structurePath);
        return "OK";
      }
      case "cf-dcs-move-structure-item": {
        java.util.Map<String, Object> structureMove = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.moveStructureItem(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), structureMove);
        return "OK";
      }
      case "cf-dcs-set-user-field":
      case "cf-dcs-set-user-setting": {
        java.util.Map<String, Object> update = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        if ("cf-dcs-set-user-field".equals(p.op)) {
          DcsSettingsEdit.setUserField(
            p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), update);
        } else {
          DcsSettingsEdit.setUserSetting(
            p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), update);
        }
        return "OK";
      }
      case "cf-dcs-set-selection": {
        java.util.Map<String, Object> selectionItems = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.setSelection(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), selectionItems);
        return "OK";
      }
      case "cf-dcs-set-filter": {
        java.util.Map<String, Object> filterItems = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.setFilter(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), filterItems);
        return "OK";
      }
      case "cf-dcs-set-order": {
        java.util.Map<String, Object> orderItems = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.setOrder(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), orderItems);
        return "OK";
      }
      case "cf-dcs-set-group-fields": {
        java.util.Map<String, Object> groupFieldItems = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.setGroupFields(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), groupFieldItems);
        return "OK";
      }
      case "cf-dcs-set-parameter-value": {
        java.util.Map<String, Object> parameterValue = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.setParameterValue(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), parameterValue);
        return "OK";
      }
      case "cf-dcs-add-appearance-item": {
        java.util.Map<String, Object> appearanceAdd = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.addAppearanceItem(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), appearanceAdd);
        return "OK";
      }
      case "cf-dcs-set-appearance-item": {
        java.util.Map<String, Object> appearanceSet = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.setAppearanceItem(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), appearanceSet);
        return "OK";
      }
      case "cf-dcs-remove-appearance-item": {
        java.util.Map<String, Object> appearanceRemove = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.Map<String, Object>>() { }.getType());
        DcsSettingsEdit.removeAppearanceItem(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.variant, "variant"), appearanceRemove);
        return "OK";
      }
      case "cf-dcs-template-add":
        DcsTemplateScaffold.add(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"), p.makeMain);
        return "OK";
      case "cf-dcs-template-remove":
        DcsTemplateScaffold.remove(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-role-rights-set": {
        // payload: {"edits":[{object,right,value}...],"flags":{имяФлага:значение}}
        RoleRightsPayload payload = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"), RoleRightsPayload.class);
        java.nio.file.Path roleXml = p.reqPath(p.objectXml, "objectXml");
        RoleRightsFile.applyEdits(roleXml, payload.edits, payload.flags, payload.templates);
        return "OK";
      }
      case "cf-object-rights-set":
        return applyObjectRights(p);
      case "cf-support-object-mode-set": {
        // Режим в name: "0" запретить, "1" разрешить, "2" снять с поддержки;
        // tag = "children" распространяет режим на подчинённые объекту субъекты
        SupportRules.setModeForFile(
          p.reqPath(p.objectXml, "objectXml"),
          supportMode(p),
          "children".equals(p.tag),
          p.expectedGeneration);
        return "OK";
      }
      case "cf-support-element-mode-set": {
        // Правило есть у каждого элемента объекта: tag несёт ключ элемента из
        // cf-support-object-states, name - режим
        SupportRules.setModeForElement(
          p.reqPath(p.objectXml, "objectXml"),
          p.req(p.tag, "tag"),
          supportMode(p),
          p.expectedGeneration);
        return "OK";
      }
      case "cf-md-subsystem-command-placement-set": {
        java.util.List<SubsystemCommandInterfaceFile.CommandEntry> placement = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<
            java.util.List<SubsystemCommandInterfaceFile.CommandEntry>>() { }.getType());
        java.nio.file.Path placementOwner = p.reqPath(p.objectXml, "objectXml");
        if (EdtLayout.isObjectFile(placementOwner)) {
          SubsystemCommandInterfaceFile.Dto dto = EdtSubsystemCommandInterface.read(placementOwner);
          dto.placement = placement;
          EdtSubsystemCommandInterface.write(placementOwner, dto);
        } else {
          SubsystemCommandInterfaceFile.writePlacement(placementOwner, p.version(), placement);
        }
        return "OK";
      }
      case "cf-md-subsystem-command-order-set": {
        java.util.List<SubsystemCommandInterfaceFile.CommandEntry> order = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<
            java.util.List<SubsystemCommandInterfaceFile.CommandEntry>>() { }.getType());
        java.nio.file.Path orderOwner = p.reqPath(p.objectXml, "objectXml");
        if (EdtLayout.isObjectFile(orderOwner)) {
          SubsystemCommandInterfaceFile.Dto dto = EdtSubsystemCommandInterface.read(orderOwner);
          dto.order = order;
          EdtSubsystemCommandInterface.write(orderOwner, dto);
        } else {
          SubsystemCommandInterfaceFile.writeOrder(orderOwner, p.version(), order);
        }
        return "OK";
      }
      case "cf-md-subsystem-subsystems-order-set": {
        java.util.List<String> refs = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.List<String>>() { }.getType());
        java.nio.file.Path subsystemsOwner = p.reqPath(p.objectXml, "objectXml");
        if (EdtLayout.isObjectFile(subsystemsOwner)) {
          SubsystemCommandInterfaceFile.Dto dto = EdtSubsystemCommandInterface.read(subsystemsOwner);
          dto.subsystemsOrder = refs;
          EdtSubsystemCommandInterface.write(subsystemsOwner, dto);
        } else {
          SubsystemCommandInterfaceFile.writeSubsystemsOrder(subsystemsOwner, p.version(), refs);
        }
        return "OK";
      }
      case "cf-md-subsystem-groups-order-set": {
        java.util.List<String> groups = new Gson().fromJson(
          p.req(p.payloadJson, "payloadJson"),
          new com.google.gson.reflect.TypeToken<java.util.List<String>>() { }.getType());
        java.nio.file.Path groupsOwner = p.reqPath(p.objectXml, "objectXml");
        if (EdtLayout.isObjectFile(groupsOwner)) {
          SubsystemCommandInterfaceFile.Dto dto = EdtSubsystemCommandInterface.read(groupsOwner);
          dto.groupsOrder = groups;
          EdtSubsystemCommandInterface.write(groupsOwner, dto);
        } else {
          SubsystemCommandInterfaceFile.writeGroupsOrder(groupsOwner, p.version(), groups);
        }
        return "OK";
      }
      case "cf-support-remove": {
        java.nio.file.Path root = p.reqPath(p.configurationXml, "configurationXml").toAbsolutePath().getParent();
        SupportRules.removeSupport(root, p.expectedGeneration);
        return "OK";
      }
      case "cfe-borrow-object": {
        java.nio.file.Path created = CfeBorrow.borrowObject(
          p.reqPath(p.objectXml, "objectXml"),
          p.reqPath(p.configurationXml, "configurationXml"),
          p.version(), p.name);
        return created.toString();
      }
      case "cf-form-add":
        FormScaffold.addForm(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-form-compile":
        FormScaffold.compileForm(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"), p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-md-form-delete":
        MdObjectChildMutations.deleteForm(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-form-rename":
        MdObjectChildMutations.renameForm(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-template-rename":
        MdObjectChildMutations.renameTemplate(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-template-delete":
        MdObjectChildMutations.deleteTemplate(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-accounting-flag-reorder":
      case "cf-md-ext-dimension-accounting-flag-reorder":
        MdObjectChildMutations.reorderAccountingFlags(
          p.reqPath(p.objectXml, "objectXml"), p.version(), parseNameList(p), p.op.equals("cf-md-ext-dimension-accounting-flag-reorder"));
        return "OK";
      case "cf-md-accounting-flag-add":
        MdObjectChildMutations.addAccountingFlag(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-accounting-flag-rename":
        MdObjectChildMutations.renameAccountingFlag(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-accounting-flag-delete":
        MdObjectChildMutations.deleteAccountingFlag(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-ext-dimension-accounting-flag-add":
        MdObjectChildMutations.addExtDimensionAccountingFlag(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-ext-dimension-accounting-flag-rename":
        MdObjectChildMutations.renameExtDimensionAccountingFlag(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-ext-dimension-accounting-flag-delete":
        MdObjectChildMutations.deleteExtDimensionAccountingFlag(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-dimension-add":
        MdObjectChildMutations.addDimension(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-dimension-rename":
        MdObjectChildMutations.renameDimension(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-dimension-delete":
        MdObjectChildMutations.deleteDimension(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-dimension-duplicate":
        MdObjectChildMutations.duplicateDimension(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.sourceName, "sourceName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-dimension-reorder":
        MdObjectChildMutations.reorderDimensions(
          p.reqPath(p.objectXml, "objectXml"), p.version(), parseNameList(p));
        return "OK";

      case "cf-md-resource-add":
        MdObjectChildMutations.addResource(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-resource-rename":
        MdObjectChildMutations.renameResource(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-resource-delete":
        MdObjectChildMutations.deleteResource(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-resource-duplicate":
        MdObjectChildMutations.duplicateResource(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.sourceName, "sourceName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-resource-reorder":
        MdObjectChildMutations.reorderResources(
          p.reqPath(p.objectXml, "objectXml"), p.version(), parseNameList(p));
        return "OK";

      case "cf-md-enum-value-add":
        MdObjectChildMutations.addEnumValue(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-enum-value-rename":
        MdObjectChildMutations.renameEnumValue(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-enum-value-delete":
        MdObjectChildMutations.deleteEnumValue(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-enum-value-duplicate":
        MdObjectChildMutations.duplicateEnumValue(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.sourceName, "sourceName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-enum-value-reorder":
        MdObjectChildMutations.reorderEnumValues(
          p.reqPath(p.objectXml, "objectXml"), p.version(), parseNameList(p));
        return "OK";

      case "cf-md-tabular-section-add":
        MdObjectChildMutations.addTabularSection(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-tabular-section-rename":
        MdObjectChildMutations.renameTabularSection(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-tabular-section-delete":
        MdObjectChildMutations.deleteTabularSection(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-md-tabular-section-duplicate":
        MdObjectChildMutations.duplicateTabularSection(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.sourceName, "sourceName"), p.req(p.newName, "newName"));
        return "OK";

      case "cf-md-tabular-attribute-add":
        MdObjectChildMutations.addTabularAttribute(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.tabularSection, "tabularSection"), p.req(p.name, "name"));
        return "OK";
      case "cf-md-tabular-attribute-rename":
        MdObjectChildMutations.renameTabularAttribute(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.tabularSection, "tabularSection"),
          p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-md-tabular-attribute-delete":
        MdObjectChildMutations.deleteTabularAttribute(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.tabularSection, "tabularSection"), p.req(p.name, "name"));
        return "OK";
      case "cf-md-attribute-reorder":
        MdObjectChildMutations.reorderAttributes(
          p.reqPath(p.objectXml, "objectXml"), p.version(), parseNameList(p));
        return "OK";
      case "cf-md-tabular-section-reorder":
        MdObjectChildMutations.reorderTabularSections(
          p.reqPath(p.objectXml, "objectXml"), p.version(), parseNameList(p));
        return "OK";
      case "cf-md-tabular-attribute-reorder":
        MdObjectChildMutations.reorderTabularAttributes(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.tabularSection, "tabularSection"), parseNameList(p));
        return "OK";

      case "cf-md-tabular-attribute-duplicate":
        MdObjectChildMutations.duplicateTabularAttribute(
          p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.tabularSection, "tabularSection"),
          p.req(p.sourceName, "sourceName"), p.req(p.newName, "newName"));
        return "OK";

      case "external-artifact-rename":
        ExternalArtifactMutations.rename(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.newName, "newName"));
        return "OK";
      case "external-artifact-delete":
        ExternalArtifactMutations.delete(p.reqPath(p.objectXml, "objectXml"));
        return "OK";
      case "external-artifact-duplicate":
        ExternalArtifactMutations.duplicate(p.reqPath(p.objectXml, "objectXml"), p.version(), p.req(p.newName, "newName"));
        return "OK";
      case "external-artifact-add":
        NewExternalArtifactXml.create(
          p.reqPath(p.artifactsRoot, "artifactsRoot"),
          p.req(p.name, "name"),
          ExternalArtifactKind.fromCli(p.req(p.kind, "kind")),
          p.version());
        return "OK";

      case "cf-md-object-set": {
        writeObject(p, parsePayload(p, MdObjectPropertiesDto.class));
        return "OK";
      }
      case "cf-md-object-patch": {
        applyObjectPatch(p);
        return "OK";
      }
      case "external-artifact-properties-set": {
        ExternalArtifactPropertiesDto dto = parsePayload(p, ExternalArtifactPropertiesDto.class);
        java.nio.file.Path artifact = p.reqPath(p.objectXml, "objectXml");
        if (EdtLayout.isObjectFile(artifact)) {
          EdtObjectProperties.writeExternalDto(artifact, dto, EdtModel.bundled());
        } else {
          ExternalArtifactPropertiesEdit.write(artifact, p.version(), dto);
        }
        return "OK";
      }
      case "cf-form-item-properties-set": {
        FormItemPropertyChangeDto[] changes = parsePayload(p, FormItemPropertyChangeDto[].class);
        FormItemPropertyEdit.apply(p.reqPath(p.formXml, "formXml"), p.version(), java.util.Arrays.asList(changes));
        return "OK";
      }
      case "cf-form-item-add":
        // Ответ - номер нового элемента: по нему вызывающая программа правит его дальше
        return FormItemStructureEdit.add(
          p.reqPath(p.formXml, "formXml"), p.version(), p.parentId, p.beforeId, p.req(p.payloadJson, "payloadJson"));
      case "cf-form-item-delete":
        FormItemStructureEdit.delete(p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.itemId, "itemId"));
        return "OK";
      case "cf-form-item-rename":
        FormItemStructureEdit.rename(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.itemId, "itemId"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-form-item-move":
        FormItemStructureEdit.move(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.itemId, "itemId"), p.parentId, p.beforeId);
        return "OK";
      case "cf-form-item-bind":
        FormItemStructureEdit.bind(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.itemId, "itemId"), p.req(p.dataPath, "dataPath"));
        return "OK";
      case "cf-form-attribute-add":
        // Ответ - номер нового реквизита или колонки
        return FormCompositionEdit.addAttribute(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.payloadJson, "payloadJson"));
      case "cf-form-attribute-delete":
        FormCompositionEdit.deleteAttribute(p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-form-attribute-rename":
        FormCompositionEdit.renameAttribute(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-form-attribute-set":
        FormCompositionEdit.setAttribute(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.name, "name"), p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-form-command-add":
        return FormCompositionEdit.addCommand(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.payloadJson, "payloadJson"));
      case "cf-form-command-delete":
        FormCompositionEdit.deleteCommand(p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-form-command-rename":
        FormCompositionEdit.renameCommand(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-form-command-set":
        FormCompositionEdit.setCommand(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.name, "name"), p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-form-parameter-add":
        FormCompositionEdit.addParameter(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-form-parameter-delete":
        FormCompositionEdit.deleteParameter(p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.name, "name"));
        return "OK";
      case "cf-form-parameter-rename":
        FormCompositionEdit.renameParameter(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.oldName, "oldName"), p.req(p.newName, "newName"));
        return "OK";
      case "cf-form-parameter-set":
        FormCompositionEdit.setParameter(
          p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.name, "name"), p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "cf-form-event-set":
        FormCompositionEdit.setEvent(
          p.reqPath(p.formXml, "formXml"), p.version(), p.itemId, p.req(p.event, "event"), p.handler, p.callType);
        return "OK";
      case "cf-form-command-interface-edit":
        FormCommandInterface.edit(p.reqPath(p.formXml, "formXml"), p.version(), p.req(p.payloadJson, "payloadJson"));
        return "OK";
      case "bsp-external-version-set":
        BspVersions.setExternalVersion(p.reqPath(p.moduleFile, "moduleFile"), p.req(p.name, "name"));
        return "OK";
      case "bsp-library-version-set":
        BspVersions.setLibraryVersion(p.reqPath(p.moduleFile, "moduleFile"), p.req(p.name, "name"));
        return "OK";
      case "configuration-version-set": {
        Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        String version = p.req(p.name, "name");
        if (EdtLayout.isObjectFile(configuration)) {
          EdtModel model = EdtModel.bundled();
          ConfigurationPropertiesDto properties = EdtConfigurationProperties.read(configuration, model);
          properties.version = version;
          EdtConfigurationProperties.write(configuration, properties, model);
        } else {
          String formatVersion = MetaDataObjectHeadReader.readMetaDataObjectVersion(configuration);
          SchemaVersion schema = SchemaVersion.byVersionAttribute(formatVersion).orElseThrow(() ->
            new IllegalArgumentException("Не поддерживается формат выгрузки " + formatVersion + ": " + configuration));
          ConfigurationPropertiesDto properties = ConfigurationPropertiesEdit.read(configuration, schema);
          properties.version = version;
          ConfigurationPropertiesEdit.write(configuration, schema, properties);
        }
        return "OK";
      }
      case "cf-configuration-properties-set": {
        ConfigurationPropertiesDto dto = parsePayload(p, ConfigurationPropertiesDto.class);
        java.nio.file.Path configuration = p.reqPath(p.configurationXml, "configurationXml");
        if (EdtLayout.isObjectFile(configuration)) {
          EdtConfigurationProperties.write(configuration, dto, EdtModel.bundled());
        } else {
          ConfigurationPropertiesEdit.write(configuration, p.version(), dto);
        }
        return "OK";
      }
      case "init-empty-cf": {
        String cfgName = p.name == null || p.name.isEmpty() ? CfLayout.DEFAULT_CONFIGURATION_NAME : p.name;
        Path target = p.reqPath(p.targetCfRoot, "targetCfRoot");
        if (SourceFormat.fromCliName(p.format) == SourceFormat.EDT) {
          // У проекта EDT целевой каталог - каталог проекта, а не src/cf
          EdtConfigurationScaffold.create(
            target, p.projectName, cfgName, p.synonym, null, null, p.version(), EdtModel.bundled());
          return "OK: " + target.toAbsolutePath();
        }
        if (p.projectName != null && !p.projectName.isBlank()) {
          throw new IllegalArgumentException("projectName задаётся только для format edt");
        }
        EmptyCfScaffold.writeEmptyTree(target, cfgName, p.synonym, null, null, p.version());
        return "OK: " + target.toAbsolutePath();
      }

      case "init-empty-cfe": {
        Path target = p.reqPath(p.targetCfeRoot, "targetCfeRoot");
        EmptyCfeScaffold.Purpose purpose = p.purpose == null || p.purpose.isBlank()
          ? EmptyCfeScaffold.Purpose.CUSTOMIZATION
          : EmptyCfeScaffold.Purpose.fromCliName(p.purpose);
        if (p.mainConfigurationXml != null && !p.mainConfigurationXml.isBlank()) {
          EmptyCfeScaffold.writeEmptyTreeFromConfiguration(
            target,
            p.req(p.name, "name"),
            p.synonym,
            p.namePrefix,
            purpose,
            p.path(p.mainConfigurationXml),
            p.version());
          return "OK: " + target.toAbsolutePath();
        }
        EmptyCfeScaffold.writeEmptyTree(
          target,
          p.req(p.name, "name"),
          p.synonym,
          p.namePrefix,
          purpose,
          p.compatibilityMode,
          p.interfaceCompatibilityMode,
          p.version());
        return "OK: " + target.toAbsolutePath();
      }

      case "add-md-object": {
        MdObjectAddType k = MdObjectAddType.fromCliName(p.req(p.type, "type"));
        if (k != MdObjectAddType.CATALOG && (p.synonymEmpty || p.synonym != null)) {
          throw new IllegalArgumentException("synonym/synonymEmpty поддерживаются только для type CATALOG");
        }
        if (p.autoName) {
          if (p.name != null && !p.name.isBlank()) {
            throw new IllegalArgumentException("укажите name или autoName, не оба");
          }
          return MdObjectAdd.addWithNextAvailableName(
            p.reqPath(p.configurationXml, "configurationXml"), p.version(), k, p.synonym, p.synonymEmpty);
        }
        MdObjectAdd.add(
          p.reqPath(p.configurationXml, "configurationXml"),
          p.req(p.name, "name"),
          p.version(),
          k,
          p.synonym,
          p.synonymEmpty);
        return "OK";
      }

      default:
        throw new IllegalArgumentException("неизвестный op: " + p.op);
    }
  }

  /** Список имён из {@code payloadJson} (JSON-массив строк). */
  private static java.util.List<String> parseNameList(CliParams p) {
    String[] names = parsePayload(p, String[].class);
    return java.util.Arrays.asList(names);
  }

  private static <T> T parsePayload(CliParams p, Class<T> type) {
    String json = p.req(p.payloadJson, "payloadJson");
    T dto;
    try {
      dto = new Gson().fromJson(json, type);
    } catch (JsonSyntaxException e) {
      throw new IllegalArgumentException("некорректный payloadJson: " + e.getMessage());
    }
    if (dto == null) {
      throw new IllegalArgumentException("пустой payloadJson");
    }
    return dto;
  }
}
