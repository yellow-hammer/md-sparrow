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

import java.util.ArrayList;
import java.util.List;

/**
 * Заполняет в DTO из JSON ({@code cf-md-object-set}) поля {@code null} значениями из baseline (снимок с диска),
 * чтобы Gson не ломал сравнение с результатом {@link MdObjectPropertiesEdit#readDto} после точечной записи.
 */
public final class MdObjectPropertiesJsonCoalesce {

  private MdObjectPropertiesJsonCoalesce() {
  }

  /**
   * Дополняет частичное изменение подсистемы. Пропущенный перевод сохраняется.
   *
   * @param incoming правки из редактора
   * @param baseline свойства из файла
   */
  public static void mergeSubsystem(MdObjectPropertiesDto incoming, MdObjectPropertiesDto baseline) {
    if (!"subsystem".equals(baseline.kind)) {
      return;
    }
    if (incoming.picture == null) {
      incoming.picture = baseline.picture;
    } else if (!incoming.picture.isEmpty() && !incoming.picture.equals(baseline.picture)
        && "unsupported".equals(FormStructuredProperty.picture(incoming.picture).variant())) {
      throw new IllegalArgumentException("Выберите общую или стандартную картинку.");
    }
    var translations = new java.util.LinkedHashMap<String, String>();
    if (baseline.explanations != null) {
      translations.putAll(baseline.explanations);
    }
    if (incoming.explanations != null) {
      incoming.explanations.forEach((code, text) -> {
        if (code == null || !code.matches("[a-zA-Z0-9_-]+") || text == null) {
          throw new IllegalArgumentException("Укажите код языка и текст пояснения.");
        }
        if (text.isEmpty()) {
          translations.remove(code);
        } else {
          translations.put(code, text);
        }
      });
    }
    incoming.explanations = translations;
  }

  /**
   * Мутирует {@code incoming}: null-поля и пустые списки, которые Gson не заполнил, подставляются из {@code baseline}.
   */
  public static void coalesceFromBaseline(MdObjectPropertiesDto incoming, MdObjectPropertiesDto baseline) {
    if (incoming == null || baseline == null) {
      return;
    }
    mergeSubsystem(incoming, baseline);
    if (incoming.synonym == null) {
      incoming.synonym = baseline.synonym;
    }
    if (incoming.comment == null) {
      incoming.comment = baseline.comment;
    }
    if (incoming.scalars == null || incoming.scalars.isEmpty()) {
      incoming.scalars = baseline.scalars == null ? null : new java.util.LinkedHashMap<>(baseline.scalars);
    }
    // Описание скаляров панель не редактирует: источник правды всегда файл
    incoming.scalarMeta = baseline.scalarMeta;
    if (incoming.documents == null && baseline.documents != null) {
      incoming.documents = new java.util.ArrayList<>(baseline.documents);
    }
    if (incoming.registerRecords == null && baseline.registerRecords != null) {
      incoming.registerRecords = new java.util.ArrayList<>(baseline.registerRecords);
    }
    if (incoming.contentMembers == null && baseline.contentMembers != null) {
      incoming.contentMembers = new java.util.ArrayList<>(baseline.contentMembers);
    }
    if (incoming.contentMembers != null) {
      // Пустое условное разделение и режим приходят по-разному: к одному виду
      for (MdContentMemberDto member : incoming.contentMembers) {
        if (member.mode == null) {
          member.mode = "";
        }
        if (member.conditionalSeparation == null) {
          member.conditionalSeparation = "";
        }
      }
    }
    if (incoming.attributes == null || incoming.attributes.isEmpty()) {
      incoming.attributes = copyNamedList(baseline.attributes);
    }
    if (incoming.tabularSections == null || incoming.tabularSections.isEmpty()) {
      incoming.tabularSections = copyNamedList(baseline.tabularSections);
    }
    if (incoming.enumValues == null || incoming.enumValues.isEmpty()) {
      incoming.enumValues = copyNamedList(baseline.enumValues);
    }
    if (incoming.dimensions == null || incoming.dimensions.isEmpty()) {
      incoming.dimensions = copyNamedList(baseline.dimensions);
    }
    if (incoming.resources == null || incoming.resources.isEmpty()) {
      incoming.resources = copyNamedList(baseline.resources);
    }
    // Прочие узлы состава: список, которого нет в JSON, берётся из файла со всеми свойствами узлов
    for (MdObjectPropertiesEdit.NamedChildDef def : MdObjectPropertiesEdit.NAMED_CHILDREN) {
      List<MdNamedPropertyDto> sent = def.target().apply(incoming);
      List<MdNamedPropertyDto> stored = def.target().apply(baseline);
      if ((sent == null || sent.isEmpty()) && stored != null) {
        def.replace().accept(incoming, new ArrayList<>(stored));
      }
    }
    if (incoming.nestedSubsystems == null) {
      incoming.nestedSubsystems = baseline.nestedSubsystems == null
        ? new ArrayList<>()
        : new ArrayList<>(baseline.nestedSubsystems);
    }
    if (incoming.valueType == null) {
      incoming.valueType = baseline.valueType;
    }
    if (incoming.contentRefs == null) {
      incoming.contentRefs = baseline.contentRefs == null
        ? new ArrayList<>()
        : new ArrayList<>(baseline.contentRefs);
    }
    if ("catalog".equals(incoming.kind) && baseline.catalog != null) {
      if (incoming.catalog == null) {
        incoming.catalog = copyCatalogFull(baseline.catalog);
      } else {
        coalesceCatalog(incoming.catalog, baseline.catalog);
      }
    }
    if ("document".equals(incoming.kind) && baseline.document != null) {
      if (incoming.document == null) {
        incoming.document = copyDocumentFull(baseline.document);
      } else {
        coalesceDocument(incoming.document, baseline.document);
      }
    }
    if ("enum".equals(incoming.kind) && baseline.enumeration != null) {
      incoming.enumeration = coalesceFlat(incoming.enumeration, baseline.enumeration);
      canonicalizeEnumXmlBlobsFromBaselineIfLooseEqual(incoming.enumeration, baseline.enumeration);
    }
    if ("constant".equals(incoming.kind) && baseline.constant != null) {
      incoming.constant = coalesceFlat(incoming.constant, baseline.constant);
    }
    if ("commonModule".equals(incoming.kind) && baseline.commonModule != null) {
      incoming.commonModule = coalesceFlat(incoming.commonModule, baseline.commonModule);
    }
    if (MdObjectPropertiesEdit.isReportKind(incoming.kind) && baseline.report != null) {
      incoming.report = coalesceFlat(incoming.report, baseline.report);
    }
    if ("documentJournal".equals(incoming.kind) && baseline.documentJournal != null) {
      incoming.documentJournal = coalesceFlat(incoming.documentJournal, baseline.documentJournal);
    }
    if ("exchangePlan".equals(incoming.kind) && baseline.exchangePlan != null) {
      incoming.exchangePlan = coalesceFlat(incoming.exchangePlan, baseline.exchangePlan);
    }
    if ("chartOfCalculationTypes".equals(incoming.kind) && baseline.chartOfCalculationTypes != null) {
      incoming.chartOfCalculationTypes =
        coalesceFlat(incoming.chartOfCalculationTypes, baseline.chartOfCalculationTypes);
    }
    if ("sessionParameter".equals(incoming.kind) && baseline.sessionParameter != null) {
      incoming.sessionParameter = coalesceFlat(incoming.sessionParameter, baseline.sessionParameter);
    }
    if ("documentNumerator".equals(incoming.kind) && baseline.documentNumerator != null) {
      incoming.documentNumerator = coalesceFlat(incoming.documentNumerator, baseline.documentNumerator);
    }
    if ("eventSubscription".equals(incoming.kind) && baseline.eventSubscription != null) {
      incoming.eventSubscription = coalesceFlat(incoming.eventSubscription, baseline.eventSubscription);
    }
    if ("scheduledJob".equals(incoming.kind) && baseline.scheduledJob != null) {
      incoming.scheduledJob = coalesceFlat(incoming.scheduledJob, baseline.scheduledJob);
    }
    if ("commonCommand".equals(incoming.kind) && baseline.commonCommand != null) {
      incoming.commonCommand = coalesceFlat(incoming.commonCommand, baseline.commonCommand);
    }
    if ("commonAttribute".equals(incoming.kind) && baseline.commonAttribute != null) {
      incoming.commonAttribute = coalesceFlat(incoming.commonAttribute, baseline.commonAttribute);
    }
    if ("commonPicture".equals(incoming.kind) && baseline.commonPicture != null) {
      incoming.commonPicture = coalesceFlat(incoming.commonPicture, baseline.commonPicture);
    }
    if ("role".equals(incoming.kind) && baseline.role != null) {
      incoming.role = coalesceFlat(incoming.role, baseline.role);
    }
    if ("externalDataSource".equals(incoming.kind) && baseline.externalDataSource != null) {
      incoming.externalDataSource = coalesceFlat(incoming.externalDataSource, baseline.externalDataSource);
    }
    if ("chartOfAccounts".equals(incoming.kind) && baseline.chartOfAccounts != null) {
      incoming.chartOfAccounts = coalesceFlat(incoming.chartOfAccounts, baseline.chartOfAccounts);
    }
    if ("businessProcess".equals(incoming.kind) && baseline.businessProcess != null) {
      incoming.businessProcess = coalesceFlat(incoming.businessProcess, baseline.businessProcess);
    }
    if ("task".equals(incoming.kind) && baseline.task != null) {
      incoming.task = coalesceFlat(incoming.task, baseline.task);
    }
    if ("chartOfCharacteristicTypes".equals(incoming.kind) && baseline.chartOfCharacteristicTypes != null) {
      incoming.chartOfCharacteristicTypes =
        coalesceFlat(incoming.chartOfCharacteristicTypes, baseline.chartOfCharacteristicTypes);
    }
    if (isRegisterKind(incoming.kind) && baseline.register != null) {
      incoming.register = coalesceFlat(incoming.register, baseline.register);
      canonicalizeRegisterXmlBlobsFromBaselineIfLooseEqual(incoming.register, baseline.register);
    }
  }

  static boolean isRegisterKind(String kind) {
    return "informationRegister".equals(kind) || "accumulationRegister".equals(kind);
  }

  private static void canonicalizeRegisterXmlBlobsFromBaselineIfLooseEqual(
    MdRegisterPropertiesDto d,
    MdRegisterPropertiesDto b) {
    if (MdObjectPropertiesDiff.looseXmlBlobEquals(d.standardAttributesXml, b.standardAttributesXml)) {
      d.standardAttributesXml = b.standardAttributesXml;
    }
  }

  private static <T> T coalesceFlat(T incoming, T baseline) {
    if (incoming == null) {
      return MdFlatDtoSupport.copy(baseline);
    }
    MdFlatDtoSupport.coalesce(incoming, baseline);
    return incoming;
  }

  /**
   * Блобы, отличающиеся только префиксами пространств имён, берём из базовой версии: иначе точечная
   * запись сочла бы их изменёнными.
   */
  private static void canonicalizeEnumXmlBlobsFromBaselineIfLooseEqual(
    MdEnumPropertiesDto d,
    MdEnumPropertiesDto b) {
    if (MdObjectPropertiesDiff.looseXmlBlobEquals(d.standardAttributesXml, b.standardAttributesXml)) {
      d.standardAttributesXml = b.standardAttributesXml;
    }
    if (MdObjectPropertiesDiff.looseXmlBlobEquals(d.characteristicsXml, b.characteristicsXml)) {
      d.characteristicsXml = b.characteristicsXml;
    }
  }

  private static MdDocumentPropertiesDto copyDocumentFull(MdDocumentPropertiesDto s) {
    MdDocumentPropertiesDto d = new MdDocumentPropertiesDto();
    d.objectBelonging = s.objectBelonging;
    d.extendedConfigurationObject = s.extendedConfigurationObject;
    d.useStandardCommands = s.useStandardCommands;
    d.numerator = s.numerator;
    d.numberType = s.numberType;
    d.numberLength = s.numberLength;
    d.numberAllowedLength = s.numberAllowedLength;
    d.numberPeriodicity = s.numberPeriodicity;
    d.checkUnique = s.checkUnique;
    d.autonumbering = s.autonumbering;
    d.standardAttributesXml = s.standardAttributesXml;
    d.characteristicsXml = s.characteristicsXml;
    d.basedOn = s.basedOn == null ? new ArrayList<>() : new ArrayList<>(s.basedOn);
    d.inputByString = s.inputByString == null ? new ArrayList<>() : new ArrayList<>(s.inputByString);
    d.createOnInput = s.createOnInput;
    d.searchStringModeOnInputByString = s.searchStringModeOnInputByString;
    d.fullTextSearchOnInputByString = s.fullTextSearchOnInputByString;
    d.choiceDataGetModeOnInputByString = s.choiceDataGetModeOnInputByString;
    d.choiceHistoryOnInput = s.choiceHistoryOnInput;
    d.defaultObjectForm = s.defaultObjectForm;
    d.defaultListForm = s.defaultListForm;
    d.defaultChoiceForm = s.defaultChoiceForm;
    d.auxiliaryObjectForm = s.auxiliaryObjectForm;
    d.auxiliaryListForm = s.auxiliaryListForm;
    d.auxiliaryChoiceForm = s.auxiliaryChoiceForm;
    d.objectModule = s.objectModule;
    d.managerModule = s.managerModule;
    d.posting = s.posting;
    d.realTimePosting = s.realTimePosting;
    d.registerRecordsDeletion = s.registerRecordsDeletion;
    d.registerRecordsWritingOnPost = s.registerRecordsWritingOnPost;
    d.sequenceFilling = s.sequenceFilling;
    d.registerRecords = s.registerRecords == null ? new ArrayList<>() : new ArrayList<>(s.registerRecords);
    d.postInPrivilegedMode = s.postInPrivilegedMode;
    d.unpostInPrivilegedMode = s.unpostInPrivilegedMode;
    d.includeHelpInContents = s.includeHelpInContents;
    d.help = s.help;
    d.dataLockFields = s.dataLockFields == null ? new ArrayList<>() : new ArrayList<>(s.dataLockFields);
    d.dataLockControlMode = s.dataLockControlMode;
    d.fullTextSearch = s.fullTextSearch;
    d.objectPresentation = s.objectPresentation;
    d.extendedObjectPresentation = s.extendedObjectPresentation;
    d.listPresentation = s.listPresentation;
    d.extendedListPresentation = s.extendedListPresentation;
    d.explanation = s.explanation;
    d.dataHistory = s.dataHistory;
    d.updateDataHistoryImmediatelyAfterWrite = s.updateDataHistoryImmediatelyAfterWrite;
    d.executeAfterWriteDataHistoryVersionProcessing = s.executeAfterWriteDataHistoryVersionProcessing;
    d.additionalIndexes = s.additionalIndexes;
    return d;
  }

  private static void coalesceDocument(MdDocumentPropertiesDto d, MdDocumentPropertiesDto b) {
    if (d.objectBelonging == null) {
      d.objectBelonging = b.objectBelonging;
    }
    if (d.extendedConfigurationObject == null) {
      d.extendedConfigurationObject = b.extendedConfigurationObject;
    }
    if (d.numerator == null) {
      d.numerator = b.numerator;
    }
    if (d.numberType == null) {
      d.numberType = b.numberType;
    }
    if (d.numberLength == null) {
      d.numberLength = b.numberLength;
    }
    if (d.numberAllowedLength == null) {
      d.numberAllowedLength = b.numberAllowedLength;
    }
    if (d.numberPeriodicity == null) {
      d.numberPeriodicity = b.numberPeriodicity;
    }
    if (d.standardAttributesXml == null) {
      d.standardAttributesXml = b.standardAttributesXml;
    }
    if (d.characteristicsXml == null) {
      d.characteristicsXml = b.characteristicsXml;
    }
    if (d.basedOn == null) {
      d.basedOn = b.basedOn == null ? new ArrayList<>() : new ArrayList<>(b.basedOn);
    }
    if (d.inputByString == null) {
      d.inputByString = b.inputByString == null ? new ArrayList<>() : new ArrayList<>(b.inputByString);
    }
    if (d.createOnInput == null) {
      d.createOnInput = b.createOnInput;
    }
    if (d.searchStringModeOnInputByString == null) {
      d.searchStringModeOnInputByString = b.searchStringModeOnInputByString;
    }
    if (d.fullTextSearchOnInputByString == null) {
      d.fullTextSearchOnInputByString = b.fullTextSearchOnInputByString;
    }
    if (d.choiceDataGetModeOnInputByString == null) {
      d.choiceDataGetModeOnInputByString = b.choiceDataGetModeOnInputByString;
    }
    if (d.choiceHistoryOnInput == null) {
      d.choiceHistoryOnInput = b.choiceHistoryOnInput;
    }
    if (d.defaultObjectForm == null) {
      d.defaultObjectForm = b.defaultObjectForm;
    }
    if (d.defaultListForm == null) {
      d.defaultListForm = b.defaultListForm;
    }
    if (d.defaultChoiceForm == null) {
      d.defaultChoiceForm = b.defaultChoiceForm;
    }
    if (d.auxiliaryObjectForm == null) {
      d.auxiliaryObjectForm = b.auxiliaryObjectForm;
    }
    if (d.auxiliaryListForm == null) {
      d.auxiliaryListForm = b.auxiliaryListForm;
    }
    if (d.auxiliaryChoiceForm == null) {
      d.auxiliaryChoiceForm = b.auxiliaryChoiceForm;
    }
    if (d.objectModule == null) {
      d.objectModule = b.objectModule;
    }
    if (d.managerModule == null) {
      d.managerModule = b.managerModule;
    }
    if (d.posting == null) {
      d.posting = b.posting;
    }
    if (d.realTimePosting == null) {
      d.realTimePosting = b.realTimePosting;
    }
    if (d.registerRecordsDeletion == null) {
      d.registerRecordsDeletion = b.registerRecordsDeletion;
    }
    if (d.registerRecordsWritingOnPost == null) {
      d.registerRecordsWritingOnPost = b.registerRecordsWritingOnPost;
    }
    if (d.sequenceFilling == null) {
      d.sequenceFilling = b.sequenceFilling;
    }
    if (d.registerRecords == null) {
      d.registerRecords = b.registerRecords == null ? new ArrayList<>() : new ArrayList<>(b.registerRecords);
    }
    if (d.help == null) {
      d.help = b.help;
    }
    if (d.dataLockFields == null) {
      d.dataLockFields = b.dataLockFields == null ? new ArrayList<>() : new ArrayList<>(b.dataLockFields);
    }
    if (d.dataLockControlMode == null) {
      d.dataLockControlMode = b.dataLockControlMode;
    }
    if (d.fullTextSearch == null) {
      d.fullTextSearch = b.fullTextSearch;
    }
    if (d.objectPresentation == null) {
      d.objectPresentation = b.objectPresentation;
    }
    if (d.extendedObjectPresentation == null) {
      d.extendedObjectPresentation = b.extendedObjectPresentation;
    }
    if (d.listPresentation == null) {
      d.listPresentation = b.listPresentation;
    }
    if (d.extendedListPresentation == null) {
      d.extendedListPresentation = b.extendedListPresentation;
    }
    if (d.explanation == null) {
      d.explanation = b.explanation;
    }
    if (d.dataHistory == null) {
      d.dataHistory = b.dataHistory;
    }
    if (d.additionalIndexes == null) {
      d.additionalIndexes = b.additionalIndexes;
    }
    canonicalizeDocumentXmlBlobsFromBaselineIfLooseEqual(d, b);
  }

  private static void canonicalizeDocumentXmlBlobsFromBaselineIfLooseEqual(
    MdDocumentPropertiesDto d,
    MdDocumentPropertiesDto b) {
    if (d.standardAttributesXml != null && b.standardAttributesXml != null
      && MdObjectPropertiesDiff.looseXmlBlobEquals(d.standardAttributesXml, b.standardAttributesXml)) {
      d.standardAttributesXml = b.standardAttributesXml;
    }
    if (d.characteristicsXml != null && b.characteristicsXml != null
      && MdObjectPropertiesDiff.looseXmlBlobEquals(d.characteristicsXml, b.characteristicsXml)) {
      d.characteristicsXml = b.characteristicsXml;
    }
  }

  private static MdCatalogPropertiesDto copyCatalogFull(MdCatalogPropertiesDto s) {
    MdCatalogPropertiesDto d = new MdCatalogPropertiesDto();
    d.objectBelonging = s.objectBelonging;
    d.extendedConfigurationObject = s.extendedConfigurationObject;
    d.hierarchical = s.hierarchical;
    d.hierarchyType = s.hierarchyType;
    d.limitLevelCount = s.limitLevelCount;
    d.levelCount = s.levelCount;
    d.foldersOnTop = s.foldersOnTop;
    d.useStandardCommands = s.useStandardCommands;
    d.owners = s.owners == null ? new ArrayList<>() : new ArrayList<>(s.owners);
    d.subordinationUse = s.subordinationUse;
    d.codeLength = s.codeLength;
    d.descriptionLength = s.descriptionLength;
    d.codeType = s.codeType;
    d.codeAllowedLength = s.codeAllowedLength;
    d.codeSeries = s.codeSeries;
    d.checkUnique = s.checkUnique;
    d.autonumbering = s.autonumbering;
    d.defaultPresentation = s.defaultPresentation;
    d.standardAttributesXml = s.standardAttributesXml;
    d.characteristicsXml = s.characteristicsXml;
    d.predefined = s.predefined;
    d.predefinedDataUpdate = s.predefinedDataUpdate;
    d.editType = s.editType;
    d.quickChoice = s.quickChoice;
    d.choiceMode = s.choiceMode;
    d.inputByString = s.inputByString == null ? new ArrayList<>() : new ArrayList<>(s.inputByString);
    d.searchStringModeOnInputByString = s.searchStringModeOnInputByString;
    d.fullTextSearchOnInputByString = s.fullTextSearchOnInputByString;
    d.choiceDataGetModeOnInputByString = s.choiceDataGetModeOnInputByString;
    d.defaultObjectForm = s.defaultObjectForm;
    d.defaultFolderForm = s.defaultFolderForm;
    d.defaultListForm = s.defaultListForm;
    d.defaultChoiceForm = s.defaultChoiceForm;
    d.defaultFolderChoiceForm = s.defaultFolderChoiceForm;
    d.auxiliaryObjectForm = s.auxiliaryObjectForm;
    d.auxiliaryFolderForm = s.auxiliaryFolderForm;
    d.auxiliaryListForm = s.auxiliaryListForm;
    d.auxiliaryChoiceForm = s.auxiliaryChoiceForm;
    d.auxiliaryFolderChoiceForm = s.auxiliaryFolderChoiceForm;
    d.objectModule = s.objectModule;
    d.managerModule = s.managerModule;
    d.includeHelpInContents = s.includeHelpInContents;
    d.help = s.help;
    d.basedOn = s.basedOn == null ? new ArrayList<>() : new ArrayList<>(s.basedOn);
    d.dataLockFields = s.dataLockFields == null ? new ArrayList<>() : new ArrayList<>(s.dataLockFields);
    d.dataLockControlMode = s.dataLockControlMode;
    d.fullTextSearch = s.fullTextSearch;
    d.objectPresentation = s.objectPresentation;
    d.extendedObjectPresentation = s.extendedObjectPresentation;
    d.listPresentation = s.listPresentation;
    d.extendedListPresentation = s.extendedListPresentation;
    d.explanation = s.explanation;
    d.createOnInput = s.createOnInput;
    d.choiceHistoryOnInput = s.choiceHistoryOnInput;
    d.dataHistory = s.dataHistory;
    d.updateDataHistoryImmediatelyAfterWrite = s.updateDataHistoryImmediatelyAfterWrite;
    d.executeAfterWriteDataHistoryVersionProcessing = s.executeAfterWriteDataHistoryVersionProcessing;
    d.additionalIndexes = s.additionalIndexes;
    return d;
  }

  private static List<MdNamedPropertyDto> copyNamedList(List<MdNamedPropertyDto> src) {
    if (src == null) {
      return new ArrayList<>();
    }
    List<MdNamedPropertyDto> out = new ArrayList<>();
    for (MdNamedPropertyDto x : src) {
      if (x == null) {
        continue;
      }
      MdNamedPropertyDto c = new MdNamedPropertyDto(x.name, x.synonym, x.comment);
      out.add(c);
    }
    return out;
  }

  private static void coalesceCatalog(MdCatalogPropertiesDto d, MdCatalogPropertiesDto b) {
    if (d.objectBelonging == null) {
      d.objectBelonging = b.objectBelonging;
    }
    if (d.extendedConfigurationObject == null) {
      d.extendedConfigurationObject = b.extendedConfigurationObject;
    }
    if (d.hierarchyType == null) {
      d.hierarchyType = b.hierarchyType;
    }
    if (d.levelCount == null) {
      d.levelCount = b.levelCount;
    }
    if (d.subordinationUse == null) {
      d.subordinationUse = b.subordinationUse;
    }
    if (d.codeLength == null) {
      d.codeLength = b.codeLength;
    }
    if (d.descriptionLength == null) {
      d.descriptionLength = b.descriptionLength;
    }
    if (d.codeType == null) {
      d.codeType = b.codeType;
    }
    if (d.codeAllowedLength == null) {
      d.codeAllowedLength = b.codeAllowedLength;
    }
    if (d.codeSeries == null) {
      d.codeSeries = b.codeSeries;
    }
    if (d.defaultPresentation == null) {
      d.defaultPresentation = b.defaultPresentation;
    }
    if (d.standardAttributesXml == null) {
      d.standardAttributesXml = b.standardAttributesXml;
    }
    if (d.characteristicsXml == null) {
      d.characteristicsXml = b.characteristicsXml;
    }
    if (d.predefined == null) {
      d.predefined = b.predefined;
    }
    if (d.predefinedDataUpdate == null) {
      d.predefinedDataUpdate = b.predefinedDataUpdate;
    }
    if (d.editType == null) {
      d.editType = b.editType;
    }
    if (d.choiceMode == null) {
      d.choiceMode = b.choiceMode;
    }
    if (d.searchStringModeOnInputByString == null) {
      d.searchStringModeOnInputByString = b.searchStringModeOnInputByString;
    }
    if (d.fullTextSearchOnInputByString == null) {
      d.fullTextSearchOnInputByString = b.fullTextSearchOnInputByString;
    }
    if (d.choiceDataGetModeOnInputByString == null) {
      d.choiceDataGetModeOnInputByString = b.choiceDataGetModeOnInputByString;
    }
    if (d.defaultObjectForm == null) {
      d.defaultObjectForm = b.defaultObjectForm;
    }
    if (d.defaultFolderForm == null) {
      d.defaultFolderForm = b.defaultFolderForm;
    }
    if (d.defaultListForm == null) {
      d.defaultListForm = b.defaultListForm;
    }
    if (d.defaultChoiceForm == null) {
      d.defaultChoiceForm = b.defaultChoiceForm;
    }
    if (d.defaultFolderChoiceForm == null) {
      d.defaultFolderChoiceForm = b.defaultFolderChoiceForm;
    }
    if (d.auxiliaryObjectForm == null) {
      d.auxiliaryObjectForm = b.auxiliaryObjectForm;
    }
    if (d.auxiliaryFolderForm == null) {
      d.auxiliaryFolderForm = b.auxiliaryFolderForm;
    }
    if (d.auxiliaryListForm == null) {
      d.auxiliaryListForm = b.auxiliaryListForm;
    }
    if (d.auxiliaryChoiceForm == null) {
      d.auxiliaryChoiceForm = b.auxiliaryChoiceForm;
    }
    if (d.auxiliaryFolderChoiceForm == null) {
      d.auxiliaryFolderChoiceForm = b.auxiliaryFolderChoiceForm;
    }
    if (d.objectModule == null) {
      d.objectModule = b.objectModule;
    }
    if (d.managerModule == null) {
      d.managerModule = b.managerModule;
    }
    if (d.help == null) {
      d.help = b.help;
    }
    if (d.dataLockControlMode == null) {
      d.dataLockControlMode = b.dataLockControlMode;
    }
    if (d.fullTextSearch == null) {
      d.fullTextSearch = b.fullTextSearch;
    }
    if (d.objectPresentation == null) {
      d.objectPresentation = b.objectPresentation;
    }
    if (d.extendedObjectPresentation == null) {
      d.extendedObjectPresentation = b.extendedObjectPresentation;
    }
    if (d.listPresentation == null) {
      d.listPresentation = b.listPresentation;
    }
    if (d.extendedListPresentation == null) {
      d.extendedListPresentation = b.extendedListPresentation;
    }
    if (d.explanation == null) {
      d.explanation = b.explanation;
    }
    if (d.createOnInput == null) {
      d.createOnInput = b.createOnInput;
    }
    if (d.choiceHistoryOnInput == null) {
      d.choiceHistoryOnInput = b.choiceHistoryOnInput;
    }
    if (d.dataHistory == null) {
      d.dataHistory = b.dataHistory;
    }
    if (d.additionalIndexes == null) {
      d.additionalIndexes = b.additionalIndexes;
    }
    if (d.owners == null) {
      d.owners = b.owners == null ? new ArrayList<>() : new ArrayList<>(b.owners);
    }
    if (d.basedOn == null) {
      d.basedOn = b.basedOn == null ? new ArrayList<>() : new ArrayList<>(b.basedOn);
    }
    if (d.inputByString == null) {
      d.inputByString = b.inputByString == null ? new ArrayList<>() : new ArrayList<>(b.inputByString);
    }
    if (d.dataLockFields == null) {
      d.dataLockFields = b.dataLockFields == null ? new ArrayList<>() : new ArrayList<>(b.dataLockFields);
    }
    canonicalizeCatalogXmlBlobsFromBaselineIfLooseEqual(d, b);
  }

  /**
   * Если из JSON пришёл тот же смысл blob, что и в baseline с диска, подставляем строку с диска — иначе
   * {@link MdCatalogPropertiesGranularSerial#appendCatalogScalarChanges} добавляет лишние замены в
   * {@code Catalog/Properties} и мешает гранулярной записи только реквизитов.
   */
  private static void canonicalizeCatalogXmlBlobsFromBaselineIfLooseEqual(
    MdCatalogPropertiesDto d,
    MdCatalogPropertiesDto b) {
    if (d.standardAttributesXml != null && b.standardAttributesXml != null
      && MdObjectPropertiesDiff.looseXmlBlobEquals(d.standardAttributesXml, b.standardAttributesXml)) {
      d.standardAttributesXml = b.standardAttributesXml;
    }
    if (d.characteristicsXml != null && b.characteristicsXml != null
      && MdObjectPropertiesDiff.looseXmlBlobEquals(d.characteristicsXml, b.characteristicsXml)) {
      d.characteristicsXml = b.characteristicsXml;
    }
  }
}
