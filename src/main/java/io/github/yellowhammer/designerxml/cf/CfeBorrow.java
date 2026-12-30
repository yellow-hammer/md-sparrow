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
import io.github.yellowhammer.designerxml.staging.WriteSession;

import jakarta.xml.bind.JAXBException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Заимствование объекта конфигурации в расширение.
 *
 * <p>У заимствованного объекта собственные идентификаторы. При хранении соответствий
 * UUID оригинала записывается отдельно. Шапка берётся из расширения, список порождаемых типов -
 * из оригинала. Идентификаторы заменяются детерминированными новыми, к типам
 * добавляются состояния, которые платформа ставит при заимствовании, а без них
 * {@code InternalInfo} пишется пустым. Свойства сводятся к принадлежности, имени,
 * комментарию и свойствам, которые платформа пишет у заимствованного объекта
 * этого вида в этом формате ({@link #KIND_PROPERTIES}). Пустой
 * {@code ChildObjects} пишется только у видов, в схеме которых он есть.
 */
public final class CfeBorrow {

  private static final Pattern ROOT_NODE = Pattern.compile("<([A-Za-z]+) uuid=\"([0-9a-fA-F-]+)\">");
  private static final Pattern ANY_UUID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

  /** Виды, у которых в MDClasses есть элемент {@code ChildObjects}. */
  private static final Set<String> CHILD_OBJECT_TYPES = Set.of(
    "AccountingRegister",
    "AccumulationRegister",
    "BusinessProcess",
    "CalculationRegister",
    "Catalog",
    "ChartOfAccounts",
    "ChartOfCalculationTypes",
    "ChartOfCharacteristicTypes",
    "Configuration",
    "Cube",
    "DataProcessor",
    "DimensionTable",
    "Document",
    "DocumentJournal",
    "Enum",
    "ExchangePlan",
    "ExternalDataProcessor",
    "ExternalDataSource",
    "ExternalReport",
    "FilterCriterion",
    "HTTPService",
    "InformationRegister",
    "IntegrationService",
    "Operation",
    "Queue",
    "Recalculation",
    "Report",
    "Sequence",
    "SettingsStorage",
    "Subsystem",
    "Table",
    "TabularSection",
    "Task",
    "URLTemplate",
    "WebService");

  /**
   * Свойства, которые платформа пишет у заимствованного объекта вида сверх принадлежности, имени и
   * комментария, в конце {@code Properties}: движения документа и состав подсистемы - пустыми, в них
   * попадает только добавленное расширением; тип определяемого типа - пустым, пока его не контролируют
   * и не дополняют; остальное - как у оригинала. Набор зависит от формата: так выгружает расширение
   * ibcmd всех линеек (tools/golden-snapshots/roundtrip.py; 2.13 выведен из 2.12 и 2.14, ibcmd 8.3.20
   * расширение с ролью не загружает).
   */
  private static final List<KindProperty> KIND_PROPERTIES = List.of(
    new KindProperty("Document", "RegisterRecords", false, SchemaVersion.V2_10, SchemaVersion.V2_22),
    new KindProperty("Subsystem", "Content", false, SchemaVersion.V2_10, SchemaVersion.V2_22),
    new KindProperty("DefinedType", "Type", false, SchemaVersion.V2_10, SchemaVersion.V2_22),
    new KindProperty("Form", "FormType", true, SchemaVersion.V2_10, SchemaVersion.V2_21),
    new KindProperty("CommonForm", "FormType", true, SchemaVersion.V2_10, SchemaVersion.V2_21),
    new KindProperty("CommonTemplate", "TemplateType", true, SchemaVersion.V2_15, SchemaVersion.V2_22),
    new KindProperty("CommonPicture", "AvailabilityForChoice", true, SchemaVersion.V2_10, SchemaVersion.V2_14),
    new KindProperty("CommonPicture", "AvailabilityForAppearance", true, SchemaVersion.V2_10, SchemaVersion.V2_14),
    new KindProperty("XDTOPackage", "Namespace", true, SchemaVersion.V2_10, SchemaVersion.V2_18));

  /**
   * Свойство, которое платформа при заимствовании объекта вида сразу отмечает изменённым расширением,
   * хотя самого содержимого у расширения ещё нет: права роли, форма общей формы, командный интерфейс
   * подсистемы. Так с {@link #EXTENDED_ON_BORROW_SINCE}; раньше платформа такое состояние без
   * содержимого не хранит и выгружает пустой {@code InternalInfo}.
   */
  private static final Map<String, String> EXTENDED_ON_BORROW = Map.of(
    "Role", "Rights",
    "CommonForm", "Form",
    "Form", "Form",
    "Subsystem", "CommandInterface");
  private static final SchemaVersion EXTENDED_ON_BORROW_SINCE = SchemaVersion.V2_19;

  /** Свойство вида, берётся ли его значение у оригинала и в каких форматах платформа его пишет. */
  private record KindProperty(String kind, String name, boolean fromOriginal, SchemaVersion since, SchemaVersion until) {

    boolean writtenIn(String containerLocal, SchemaVersion version) {
      return kind.equals(containerLocal) && version.compareTo(since) >= 0 && version.compareTo(until) <= 0;
    }
  }

  private CfeBorrow() {
  }

  /**
   * Создаёт заимствованный объект в расширении и регистрирует его в составе.
   *
   * @param objectXml XML объекта основной конфигурации
   * @param extensionConfigurationXml Configuration.xml расширения
   * @param sourceVersion формат основной конфигурации
   * @return путь к созданному XML заимствованного объекта
   */
  public static Path borrowObject(Path objectXml, Path extensionConfigurationXml, SchemaVersion sourceVersion)
    throws IOException, JAXBException {
    return borrowObject(objectXml, extensionConfigurationXml, sourceVersion, null);
  }

  /**
   * Заимствует объект или выбранную форму объекта вместе с её владельцем.
   *
   * @param objectXml описание объекта основной конфигурации
   * @param extensionConfigurationXml описание расширения
   * @param sourceVersion формат основной конфигурации
   * @param formName имя подчинённой формы либо null для самого объекта
   * @return путь к описанию владельца в расширении
   * @throws IOException при ошибке чтения или записи
   * @throws JAXBException при ошибке проверки метаданных
   */
  public static Path borrowObject(Path objectXml, Path extensionConfigurationXml, SchemaVersion sourceVersion,
      String formName) throws IOException, JAXBException {
    // Отказ при заимствовании зависимостей не должен оставлять сам объект в составе.
    if (extensionConfigurationXml.getFileSystem() == FileSystems.getDefault()) {
      try (var session = WriteSession.open()) {
        Path result = borrowObject(session.path(objectXml), session.path(extensionConfigurationXml),
          sourceVersion, formName);
        session.publish();
        return Path.of(result.toString());
      }
    }
    String original = Files.readString(objectXml, StandardCharsets.UTF_8);
    Matcher root = ROOT_NODE.matcher(original);
    if (!root.find()) {
      throw new IllegalArgumentException("Не найден корневой узел объекта в " + objectXml);
    }
    String containerLocal = root.group(1);
    String name = objectName(original);
    CatalogNameConstraints.check(name);
    if (!AdoptedStates.ADOPTED.equals(ObjectBelongingReader.read(extensionConfigurationXml))) {
      throw new IllegalArgumentException("Для заимствования укажите конфигурацию расширения.");
    }
    String subdir = objectXml.toAbsolutePath().normalize().getParent().getFileName().toString();

    Path extensionRoot = extensionConfigurationXml.toAbsolutePath().normalize().getParent();
    Path target = extensionRoot.resolve(subdir).resolve(name + ".xml");
    boolean existing = Files.exists(target);
    if (existing && formName == null) {
      throw new IllegalArgumentException("Объект уже заимствован: " + name);
    }

    SchemaVersion version = SchemaVersion.valueOf(MetaDataObjectHeadReader.readFileSchemaFlag(extensionConfigurationXml));
    if (version != sourceVersion && !FormatProjection.hasObjectKind(containerLocal, version)) {
      throw new IllegalArgumentException("В формате расширения " + version.metadataObjectVersionAttribute()
        + " нет вида " + containerLocal + ".");
    }
    String configuration = Files.readString(extensionConfigurationXml, StandardCharsets.UTF_8);
    String adopted = existing ? Files.readString(target)
      : buildAdoptedXml(original, configuration, containerLocal, root.group(2), name, version);
    String updated = existing ? configuration : insertChildEntry(configuration, containerLocal, name);
    io.github.yellowhammer.designerxml.DesignerXml.unmarshal(
      version, new java.io.ByteArrayInputStream(updated.getBytes(StandardCharsets.UTF_8)));

    Path descriptor = null;
    String form = null;
    Path content = null;
    Path sourceContent = null;
    if (formName != null) {
      CatalogNameConstraints.check(formName);
      ChildObjectKinds.ensureAllowed(version, containerLocal, "Form");
      if (existing) {
        String link = ScaffoldPropertyEdit.leaf(adopted, "ExtendedConfigurationObject").orElse("");
        if (!AdoptedStates.ADOPTED.equals(ObjectBelongingReader.read(target))
            || !link.isEmpty() && !link.equalsIgnoreCase(root.group(2))) {
          throw new IllegalArgumentException("В расширении уже есть другой объект с именем " + name + ".");
        }
      }
      ChildNodeNames.ensureFree(adopted, containerLocal, "Form", formName, null, "Форма");
      String sourceForm = Files.readString(FormScaffold.formDescriptorPath(objectXml, formName));
      Matcher node = ROOT_NODE.matcher(sourceForm);
      if (!node.find() || !"Form".equals(node.group(1)) || !objectName(sourceForm).equals(formName)) {
        throw new IllegalArgumentException("Не найдено описание формы " + formName + ".");
      }
      descriptor = FormScaffold.formDescriptorPath(target, formName);
      if (Files.exists(descriptor)) {
        throw new IllegalArgumentException("Форма уже есть в расширении: " + formName);
      }
      form = buildAdoptedXml(sourceForm, configuration, "Form", node.group(2), formName, version);
      io.github.yellowhammer.designerxml.DesignerXml.unmarshal(
        version, new java.io.ByteArrayInputStream(form.getBytes(StandardCharsets.UTF_8)));
      sourceContent = FormScaffold.formContentPath(objectXml, formName);
      content = FormScaffold.formContentPath(target, formName);
      adopted = FormScaffold.insertFormEntry(adopted, containerLocal, formName, version);
    } else if ("CommonForm".equals(containerLocal)) {
      sourceContent = objectXml.resolveSibling(name).resolve("Ext/Form.xml");
      content = target.resolveSibling(name).resolve("Ext/Form.xml");
    }
    MdObjectStructureRead.read(adopted.getBytes(StandardCharsets.UTF_8), version);
    if (content != null) {
      if (Files.exists(content.getParent().getParent())) {
        throw new IllegalArgumentException("Каталог формы уже есть в расширении: " + content.getParent().getParent());
      }
      String body = BorrowedForm.designer(Files.readString(sourceContent));
      Files.createDirectories(content.getParent());
      Files.writeString(content, body);
      BorrowedForm.copyItemPictures(sourceContent.resolveSibling("Form"), content.resolveSibling("Form"));
      if (descriptor != null) {
        Files.writeString(descriptor, form);
      }
    }
    Files.createDirectories(target.getParent());
    Files.writeString(target, adopted, StandardCharsets.UTF_8);
    if (!existing) {
      ConfigurationChildObjectAppender.replace(extensionConfigurationXml, updated);
      BorrowDependencies.afterBorrow(containerLocal, objectXml.toAbsolutePath(), target,
        extensionConfigurationXml.toAbsolutePath(), version, false);
    }
    return target;
  }

  private static String objectName(String xml) {
    Matcher matcher = Pattern.compile("<Name>([^<]+)</Name>").matcher(xml);
    if (!matcher.find()) {
      throw new IllegalArgumentException("У объекта нет имени.");
    }
    return matcher.group(1).trim();
  }

  private static String buildAdoptedXml(
    String original, String configuration, String containerLocal, String originalUuid, String name, SchemaVersion version) {
    Matcher root = ROOT_NODE.matcher(configuration);
    if (!root.find() || !"Configuration".equals(root.group(1))) {
      throw new IllegalArgumentException("Не найдено описание конфигурации расширения.");
    }
    String header = configuration.substring(0, root.start());
    String eol = header.contains("\r\n") ? "\r\n" : "\n";
    StringBuilder out = new StringBuilder(header);
    out.append('<').append(containerLocal).append(" uuid=\"")
      .append(seededUuid("borrow|" + containerLocal + '|'
        + ("Form".equals(containerLocal) ? originalUuid : name) + "|root")).append("\">").append(eol);
    out.append(internalInfo(original, containerLocal, name, version, eol));
    // до 2.14 включительно платформа пишет принадлежность после комментария, с 2.15 - первой
    String belonging = "\t\t\t<ObjectBelonging>Adopted</ObjectBelonging>" + eol;
    boolean belongingFirst = ConfigurationFormatRules.belongingFirst(version);
    out.append("\t\t<Properties>").append(eol);
    if (belongingFirst) {
      out.append(belonging);
    }
    out.append("\t\t\t<Name>").append(name).append("</Name>").append(eol);
    out.append("\t\t\t<Comment/>").append(eol);
    if (!belongingFirst) {
      out.append(belonging);
    }
    boolean missingAction = FormatProjection.hasElement(version,
      List.of(containerLocal, "Properties", "ActionOnConfigurationObjectMissing"));
    boolean keepMapping = ScaffoldPropertyEdit.leaf(configuration, "KeepMappingToExtendedConfigurationObjectsByIDs")
      .map(Boolean::parseBoolean).orElse(false);
    if ((keepMapping || missingAction) && FormatProjection.hasElement(version,
      List.of(containerLocal, "Properties", "ExtendedConfigurationObject"))) {
      out.append("\t\t\t<ExtendedConfigurationObject>").append(originalUuid)
        .append("</ExtendedConfigurationObject>").append(eol);
    }
    if (missingAction) {
      out.append("\t\t\t<ActionOnConfigurationObjectMissing>Auto</ActionOnConfigurationObjectMissing>").append(eol);
    }
    out.append(kindProperties(original, containerLocal, version, eol));
    if (FormatProjection.hasElement(version,
      List.of(containerLocal, "Properties", "ActionOnConfigurationExtensionChangeError"))) {
      out.append("\t\t\t<ActionOnConfigurationExtensionChangeError>Warning</ActionOnConfigurationExtensionChangeError>")
        .append(eol);
    }
    out.append("\t\t</Properties>").append(eol);
    if (CHILD_OBJECT_TYPES.contains(containerLocal)) {
      out.append("\t\t<ChildObjects/>").append(eol);
    }
    out.append("\t</").append(containerLocal).append('>').append(eol);
    out.append("</MetaDataObject>");
    return out.toString();
  }

  /**
   * Строки {@code Properties} со свойствами вида из {@link #KIND_PROPERTIES}, которые платформа пишет в
   * этом формате. Свойства, которого у оригинала нет, не будет и у заимствованного.
   */
  private static String kindProperties(String original, String containerLocal, SchemaVersion version, String eol) {
    StringBuilder out = new StringBuilder();
    List<XmlLines.Node> originalProperties = null;
    for (KindProperty property : KIND_PROPERTIES) {
      if (!property.writtenIn(containerLocal, version)) {
        continue;
      }
      if (!property.fromOriginal()) {
        out.append("\t\t\t<").append(property.name()).append("/>").append(eol);
        continue;
      }
      if (originalProperties == null) {
        originalProperties = XmlLines.children(original, List.of("MetaDataObject", containerLocal, "Properties"));
      }
      originalProperties.stream()
        .filter(node -> node.name().equals(property.name()))
        .findFirst()
        .ifPresent(node -> out.append("\t\t\t").append(original, node.start(), node.end()).append(eol));
    }
    return out.toString();
  }

  /**
   * {@code InternalInfo} заимствованного объекта: порождаемые типы оригинала с новыми
   * детерминированными идентификаторами, за ними состояние из {@link #EXTENDED_ON_BORROW}. Если нет ни
   * того, ни другого, платформа всё равно пишет элемент, пустым.
   */
  private static String internalInfo(
    String original, String containerLocal, String name, SchemaVersion version, String eol) {
    StringBuilder content = new StringBuilder(generatedTypesWithNewIds(original, containerLocal, name));
    String extended = EXTENDED_ON_BORROW.get(containerLocal);
    if (extended != null && version.compareTo(EXTENDED_ON_BORROW_SINCE) >= 0) {
      content.append("\t\t\t<xr:PropertyState>").append(eol)
        .append("\t\t\t\t<xr:Property>").append(extended).append("</xr:Property>").append(eol)
        .append("\t\t\t\t<xr:State>").append(AdoptedStates.EXTENDED).append("</xr:State>").append(eol)
        .append("\t\t\t</xr:PropertyState>").append(eol);
    }
    if (content.isEmpty()) {
      return "\t\t<InternalInfo/>" + eol;
    }
    return "\t\t<InternalInfo>" + eol + content + "\t\t</InternalInfo>" + eol;
  }

  /** Строки {@code InternalInfo} оригинала (порождаемые типы) с новыми детерминированными идентификаторами. */
  private static String generatedTypesWithNewIds(String original, String containerLocal, String name) {
    int open = original.indexOf("<InternalInfo>");
    if (open < 0 || open > original.indexOf("<Properties>")) {
      return "";
    }
    int from = original.indexOf('\n', open) + 1;
    int to = original.lastIndexOf('\n', original.indexOf("</InternalInfo>", open)) + 1;
    Matcher matcher = ANY_UUID.matcher(original.substring(from, to));
    StringBuilder out = new StringBuilder();
    int index = 0;
    while (matcher.find()) {
      index += 1;
      matcher.appendReplacement(out, seededUuid("borrow|" + containerLocal + '|' + name + '|' + index));
    }
    matcher.appendTail(out);
    return out.toString();
  }

  /**
   * Запись в состав расширения там же, где её пишет платформа: в блоке своего вида в порядке видов
   * ({@link ConfigurationChildObjectAppender}), как у своего объекта расширения.
   */
  private static String insertChildEntry(String configurationXml, String containerLocal, String name) {
    String entry = "<" + containerLocal + ">" + name + "</" + containerLocal + ">";
    if (configurationXml.contains(entry)) {
      throw new IllegalArgumentException("Объект уже в составе расширения: " + name);
    }
    return ConfigurationChildObjectAppender.appended(configurationXml, containerLocal, name);
  }

  private static String seededUuid(String seed) {
    return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
  }
}
