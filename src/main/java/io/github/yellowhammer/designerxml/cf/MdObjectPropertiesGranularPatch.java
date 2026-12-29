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

import jakarta.xml.bind.JAXBException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamException;

/**
 * Точечная замена прямых дочерних элементов {@code Properties} в исходной UTF-8 строке без пересборки всего блока.
 */
public final class MdObjectPropertiesGranularPatch {

  /** Элемент значения заполнения узла. */
  private static final String FILL_VALUE = "FillValue";
  private static final Pattern XSI_NIL = Pattern.compile("\\bxsi:nil\\s*=\\s*\"(?:true|1)\"");
  private static final Pattern XSI_TYPE = Pattern.compile("\\bxsi:type\\s*=\\s*\"([^\"]*)\"");

  private MdObjectPropertiesGranularPatch() {
  }

  /**
   * @param containerLocal без префикса: {@code Catalog}, {@code Document}, {@code ExchangePlan}, {@code Subsystem}
   */
  public static Optional<byte[]> tryApply(
    String xmlUtf8,
    String containerLocal,
    SchemaVersion version,
    MdObjectPropertiesDto baseline,
    MdObjectPropertiesDto incoming) {
    return tryApply(xmlUtf8, containerLocal, version, baseline, incoming, null, ConfigurationLanguage.FALLBACK);
  }

  /**
   * @param extendable правимые свойства заимствованных узлов по элементам выгрузки: объект под
   *     пустым ключом; {@code null}, если проверка не нужна
   */
  public static Optional<byte[]> tryApply(
    String xmlUtf8,
    String containerLocal,
    SchemaVersion version,
    MdObjectPropertiesDto baseline,
    MdObjectPropertiesDto incoming,
    Map<String, List<String>> extendable) {
    return tryApply(xmlUtf8, containerLocal, version, baseline, incoming, extendable,
      ConfigurationLanguage.FALLBACK);
  }

  /**
   * @param languageCode язык текстов конфигурации: строки остальных языков правка не трогает
   */
  public static Optional<byte[]> tryApply(
    String xmlUtf8,
    String containerLocal,
    SchemaVersion version,
    MdObjectPropertiesDto baseline,
    MdObjectPropertiesDto incoming,
    Map<String, List<String>> extendable,
    String languageCode) {
    if (baseline == null || incoming == null || containerLocal == null || containerLocal.isEmpty()) {
      return Optional.empty();
    }
    List<MdObjectPropertiesLeafDiff.GranularPatchChange> changes =
      MdObjectPropertiesLeafDiff.computePropertyChanges(baseline, incoming);
    if (changes.isEmpty()) {
      return Optional.empty();
    }
    List<XmlGranularPatch.Replacement> reps = new ArrayList<>();
    // Изменённые свойства заимствованных узлов: объект под пустым ключом, подчинённые под своим
    Map<MdObjectPropertiesLeafDiff.GranularPatchChange, Set<String>> extended = new LinkedHashMap<>();
    try {
      AdoptedStates.Frame root = AdoptedStates.scan(xmlUtf8.getBytes(StandardCharsets.UTF_8));
      Map<String, MdObjectPropertiesLeafDiff.GranularPatchChange> nodes = new LinkedHashMap<>();
      for (MdObjectPropertiesLeafDiff.GranularPatchChange ch : changes) {
        String childKey = ch.namedChildContainerLocal() + ":" + ch.namedChildObjectInternalName();
        AdoptedStates.Frame parent = ch.tabularSection() == null ? root : root.children.get("TabularSection:" + ch.tabularSection());
        AdoptedStates.Frame frame = ch.isNamedChildObject() && parent != null ? parent.children.get(childKey) : parent;
        if (frame != null && frame.adopted()) {
          if (ch.mdElementLocalName().equals("Type")) {
            throw new IllegalArgumentException(
              "Тип заимствованного реквизита правится в расширяемой конфигурации: " + ch.namedChildObjectInternalName());
          }
          List<String> allowed = extendable == null
            ? null
            : extendable.get(ch.isNamedChildObject() ? ch.namedChildContainerLocal() : "");
          if (allowed != null && AdoptedStates.stateful(ch.mdElementLocalName())
            && !allowed.contains(AdoptedStates.key(ch.mdElementLocalName()))) {
            throw new IllegalArgumentException(
              "Свойство " + ch.mdElementLocalName() + " заимствованного узла принадлежит расширяемой конфигурации.");
          }
          if (AdoptedStates.recorded(ch.mdElementLocalName())) {
            String key = ch.isNamedChildObject() ? ch.tabularSection() + ":" + childKey : "";
            var first = nodes.computeIfAbsent(key, ignored -> ch);
            extended.computeIfAbsent(first, ignored -> new LinkedHashSet<>()).add(ch.mdElementLocalName());
          }
        }
        fillValueReplacement(xmlUtf8, containerLocal, ch).ifPresent(reps::add);
        MdObjectXmlRegions.Region reg = propertyRegion(xmlUtf8, containerLocal, ch, ch.mdElementLocalName());
        if (!reg.isValid()) {
          MdObjectXmlRegions.Region propertiesRegion = propertiesRegion(xmlUtf8, containerLocal, ch);
          if (!propertiesRegion.isValid()) {
            return Optional.empty();
          }
          String owner = ch.isNamedChildObject() ? ch.namedChildContainerLocal() : containerLocal;
          AdoptedStatesPatch.Insertion place = AdoptedStatesPatch.insertionPoint(
            xmlUtf8, propertiesRegion, AdoptedStatesPatch.propertyOrder(version, owner), ch.mdElementLocalName());
          String insertion = XmlGranularPatch.formatInsertion(xmlUtf8, place.indent(), ch.replacementElementXml())
            + XmlGranularPatch.fileEol(xmlUtf8);
          reps.add(new XmlGranularPatch.Replacement(place.at(), place.at(), insertion));
          continue;
        }
        // Пояснение подсистемы уже содержит все переводы. Обычное поле меняет один язык.
        String element = "subsystem".equals(incoming.kind) && "Explanation".equals(ch.mdElementLocalName())
          ? ch.replacementElementXml() : mergedLocalString(
          xmlUtf8.substring(reg.start(), reg.end()), ch.mdElementLocalName(),
          ch.replacementElementXml(), languageCode);
        String replacement = XmlGranularPatch.formatReplacementPreservingIndent(
          xmlUtf8,
          reg.start(),
          XmlGranularPatch.dropRedundantNamespaces(xmlUtf8, element));
        reps.add(new XmlGranularPatch.Replacement(reg.start(), reg.end(), replacement));
      }
      for (var entry : extended.entrySet()) {
        var change = entry.getKey();
        MdObjectXmlRegions.Region node = change.isNamedChildObject()
          ? namedChildRegion(xmlUtf8, containerLocal, change, null)
          : MdObjectXmlRegions.findObjectRegion(xmlUtf8, containerLocal);
        if (!node.isValid()) {
          return Optional.empty();
        }
        String nodeLocal = change.isNamedChildObject() ? change.namedChildContainerLocal() : containerLocal;
        reps.add(AdoptedStatesPatch.extended(xmlUtf8, node, nodeLocal, entry.getValue()));
      }
    } catch (XMLStreamException e) {
      return Optional.empty();
    }
    Optional<List<XmlGranularPatch.Replacement>> safe = XmlGranularPatch.withoutOverlaps(reps);
    if (safe.isEmpty()) {
      return Optional.empty();
    }
    byte[] bytes = XmlGranularPatch.apply(xmlUtf8, safe.get()).getBytes(StandardCharsets.UTF_8);
    try {
      MdObjectPropertiesDto verified = MdObjectPropertiesEdit.readDto(bytes, version);
      if (MdObjectPropertiesDiff.equalsDto(verified, incoming, true)
        || MdObjectPropertiesDiff.equalsDtoLenientJson(verified, incoming)) {
        return Optional.of(bytes);
      }
    } catch (JAXBException e) {
      return Optional.empty();
    }
    return Optional.empty();
  }

  /**
   * Возвращает текст первой причины, почему точечная запись не может быть применена.
   */
  public static Optional<String> describeFirstUnpatchableChange(
    String xmlUtf8,
    String containerLocal,
    MdObjectPropertiesDto baseline,
    MdObjectPropertiesDto incoming) {
    if (baseline == null || incoming == null || containerLocal == null || containerLocal.isEmpty()) {
      return Optional.of("некорректные входные данные для гранулярной записи");
    }
    List<MdObjectPropertiesLeafDiff.GranularPatchChange> changes =
      MdObjectPropertiesLeafDiff.computePropertyChanges(baseline, incoming);
    if (changes.isEmpty()) {
      return Optional.empty();
    }
    try {
      for (MdObjectPropertiesLeafDiff.GranularPatchChange ch : changes) {
        MdObjectXmlRegions.Region reg = propertyRegion(xmlUtf8, containerLocal, ch, ch.mdElementLocalName());
        if (!reg.isValid()) {
          String owner = ch.isNamedChildObject()
            ? ch.namedChildContainerLocal() + " «" + ch.namedChildObjectInternalName() + "»"
            : containerLocal;
          return Optional.of("не найден узел " + owner + "/Properties/" + ch.mdElementLocalName());
        }
      }
    } catch (XMLStreamException e) {
      return Optional.of("ошибка разбора XML: " + e.getMessage());
    }
    return Optional.empty();
  }

  /** Локальное имя корневого элемента объекта по полю {@link MdObjectPropertiesDto#kind}. */
  public static String containerLocalForKind(String kind) {
    if (kind == null) {
      return "";
    }
    return switch (kind) {
      case "catalog" -> "Catalog";
      case "constant" -> "Constant";
      case "enum" -> "Enum";
      case "document" -> "Document";
      case "documentJournal" -> "DocumentJournal";
      case "report" -> "Report";
      case "dataProcessor" -> "DataProcessor";
      case "task" -> "Task";
      case "businessProcess" -> "BusinessProcess";
      case "chartOfAccounts" -> "ChartOfAccounts";
      case "chartOfCharacteristicTypes" -> "ChartOfCharacteristicTypes";
      case "chartOfCalculationTypes" -> "ChartOfCalculationTypes";
      case "commonModule" -> "CommonModule";
      case "informationRegister" -> "InformationRegister";
      case "accumulationRegister" -> "AccumulationRegister";
      case "exchangePlan" -> "ExchangePlan";
      case "subsystem" -> "Subsystem";
      case "sessionParameter" -> "SessionParameter";
      case "commonAttribute" -> "CommonAttribute";
      case "commonPicture" -> "CommonPicture";
      case "documentNumerator" -> "DocumentNumerator";
      case "eventSubscription" -> "EventSubscription";
      case "scheduledJob" -> "ScheduledJob";
      case "queue" -> "Queue";
      case "commonCommand" -> "CommonCommand";
      case "externalDataSource" -> "ExternalDataSource";
      case "role" -> "Role";
      // Контейнер совпадает с именем корневого элемента выгрузки: без него
      // запись отвечала «не удалось применить изменения точечно» у любого
      // вида из общего чтения
      case "externalReport" -> "ExternalReport";
      case "externalDataProcessor" -> "ExternalDataProcessor";
      case "form" -> "Form";
      case "template" -> "Template";
      case "commonForm" -> "CommonForm";
      case "commonTemplate" -> "CommonTemplate";
      case "webService" -> "WebService";
      case "httpService" -> "HTTPService";
      case "integrationService" -> "IntegrationService";
      case "filterCriterion" -> "FilterCriterion";
      case "settingsStorage" -> "SettingsStorage";
      case "functionalOption" -> "FunctionalOption";
      case "functionalOptionsParameter" -> "FunctionalOptionsParameter";
      case "definedType" -> "DefinedType";
      case "commandGroup" -> "CommandGroup";
      case "xdtoPackage" -> "XDTOPackage";
      case "wsReference" -> "WSReference";
      case "style" -> "Style";
      case "styleItem" -> "StyleItem";
      case "language" -> "Language";
      case "interface" -> "Interface";
      case "bot" -> "Bot";
      case "webSocketClient" -> "WebSocketClient";
      case "paletteColor" -> "PaletteColor";
      case "sequence" -> "Sequence";
      case "accountingRegister" -> "AccountingRegister";
      case "calculationRegister" -> "CalculationRegister";
      default -> "";
    };
  }

  /**
   * Значение заполнения узла, тип которого меняет правка.
   *
   * <p>Значение, несовместимое с новым типом, загрузка платформы сбрасывает; запись ставит то,
   * что выгрузит платформа ({@link FillValueCanon}). Совместимое значение и nil остаются байт в байт.
   *
   * @return замена элемента {@code FillValue}; пусто, если менять нечего или у узла его нет
   */
  private static Optional<XmlGranularPatch.Replacement> fillValueReplacement(
    String xmlUtf8,
    String containerLocal,
    MdObjectPropertiesLeafDiff.GranularPatchChange ch) throws XMLStreamException {
    if (ch.type() == null || !ch.isNamedChildObject()) {
      return Optional.empty();
    }
    MdObjectXmlRegions.Region reg = propertyRegion(xmlUtf8, containerLocal, ch, FILL_VALUE);
    if (!reg.isValid()) {
      return Optional.empty();
    }
    String element = switch (FillValueCanon.afterTypeChange(fillValueType(xmlUtf8.substring(reg.start(), reg.end())),
      ch.type())) {
      case KEEP -> null;
      case NIL -> "<" + FILL_VALUE + " xsi:nil=\"true\"/>";
      case EMPTY_STRING -> "<" + FILL_VALUE + " xsi:type=\"xs:string\"/>";
    };
    return element == null
      ? Optional.empty()
      : Optional.of(new XmlGranularPatch.Replacement(reg.start(), reg.end(), element));
  }

  /**
   * Тип значения по открывающему тегу элемента.
   *
   * @param element элемент целиком, как он лежит в файле
   * @return {@code null} у {@code xsi:nil}; пустая строка, если тип не указан
   */
  static String fillValueType(String element) {
    String tag = element.substring(0, element.indexOf('>'));
    if (XSI_NIL.matcher(tag).find()) {
      return null;
    }
    Matcher type = XSI_TYPE.matcher(tag);
    return type.find() ? type.group(1) : "";
  }

  /** Границы {@code Properties} узла, которому принадлежит правка. */
  private static MdObjectXmlRegions.Region propertyRegion(
    String xml, String container, MdObjectPropertiesLeafDiff.GranularPatchChange change, String property
  ) throws XMLStreamException {
    return change.isNamedChildObject() ? namedChildRegion(xml, container, change, property)
      : MdObjectXmlRegions.findDirectChildOfPropertiesRegion(xml, container, property);
  }

  private static MdObjectXmlRegions.Region namedChildRegion(
    String xml, String container, MdObjectPropertiesLeafDiff.GranularPatchChange change, String property
  ) throws XMLStreamException {
    if (change.tabularSection() == null) {
      return property == null
        ? MdObjectXmlRegions.findNamedChildObjectRegion(xml, container, change.namedChildContainerLocal(),
          change.namedChildObjectInternalName())
        : MdObjectXmlRegions.findDirectChildOfNamedChildObjectPropertiesRegion(xml, container,
          change.namedChildContainerLocal(), change.namedChildObjectInternalName(), property);
    }
    try {
      var root = XmlTextRegions.parse(xml);
      var object = root.child(container);
      var section = object == null ? null : namedChild(object, "TabularSection", change.tabularSection());
      var node = section == null ? null : namedChild(section, "Attribute", change.namedChildObjectInternalName());
      var props = node == null ? null : node.child("Properties");
      var element = property == null ? node : props == null ? null : props.child(property);
      return element == null ? new MdObjectXmlRegions.Region(-1, -1)
        : new MdObjectXmlRegions.Region(element.start, element.end);
    } catch (java.io.IOException e) {
      throw new XMLStreamException(e);
    }
  }

  private static XmlTextRegions.Element namedChild(XmlTextRegions.Element node, String tag, String name) {
    var list = node.child("ChildObjects");
    if (list != null) {
      for (var child : list.children(tag)) {
        var properties = child.child("Properties");
        if (properties != null && name.equals(properties.value("Name"))) {
          return child;
        }
      }
    }
    return null;
  }

  private static MdObjectXmlRegions.Region propertiesRegion(
    String xmlUtf8,
    String containerLocal,
    MdObjectPropertiesLeafDiff.GranularPatchChange ch) throws XMLStreamException {
    if (!ch.isNamedChildObject()) {
      return MdObjectXmlRegions.findPropertiesRegion(xmlUtf8, containerLocal);
    }
    MdObjectXmlRegions.Region child = namedChildRegion(xmlUtf8, containerLocal, ch, null);
    if (!child.isValid()) {
      return child;
    }
    for (AdoptedStatesPatch.Element element : AdoptedStatesPatch.children(xmlUtf8, child)) {
      if (element.name().equals("Properties")) {
        return new MdObjectXmlRegions.Region(element.start(), element.end());
      }
    }
    return new MdObjectXmlRegions.Region(-1, -1);
  }

  /**
   * Многоязычное свойство: строки остальных языков остаются на месте.
   *
   * <p>Правка идёт по одному языку, а элемент в файле держит по строке на язык.
   * Замена элемента целиком уносила бы текст, написанный на других языках.
   *
   * @param existing элемент, как он лежит в файле
   * @param localName имя элемента
   * @param replacement элемент, собранный правкой
   * @return элемент со строками всех языков, либо {@code replacement}, если свойство одноязычное
   */
  private static String mergedLocalString(
      String existing, String localName, String replacement, String languageCode) {
    if (!LocalStringElement.hasItems(existing) && !LocalStringElement.hasItems(replacement)) {
      return replacement;
    }
    List<LocalStringElement.Item> incoming = LocalStringElement.items(replacement);
    // Пустой элемент правки снимает строку своего языка, а не весь текст объекта
    String content = incoming.isEmpty() ? "" : incoming.get(0).content();
    return LocalStringElement.merge(localName, existing, languageCode, content);
  }
}
