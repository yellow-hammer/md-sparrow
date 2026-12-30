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

import javax.xml.stream.XMLStreamException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;

import io.github.yellowhammer.designerxml.cf.BorrowDependencies;
import io.github.yellowhammer.designerxml.cf.BorrowedForm;
import io.github.yellowhammer.designerxml.cf.CatalogNameConstraints;
import io.github.yellowhammer.designerxml.staging.WriteSession;

/**
 * Заимствование объекта в расширение проекта 1С:EDT.
 *
 * Заимствованный объект 1С:EDT записывает коротко: имя, принадлежность «Adopted»,
 * пустое описание расширения его вида и порождаемые типы в том же составе, что у
 * оригинала, но со своими идентификаторами. Свои у него и идентификаторы корня, у
 * плана обмена вместе с {@code thisNode}. Так же записано и здесь; ссылка в
 * составе расширения встаёт на место по порядку схемы.
 */
public final class EdtBorrow {

  private static final String EXTENSION_NAMESPACE = "http://g5.1c.ru/v8/dt/metadata/mdclass/extension";
  private static final Pattern ROOT = Pattern.compile("<mdclass:([A-Za-z]+)\\b([^>]*)>");
  private static final Pattern ATTRIBUTE = Pattern.compile("\\s([A-Za-z]+)=\"([^\"]*)\"");
  private static final String UUID = "uuid";
  /** Тип идентификатора в метамодели EDT. */
  private static final String UUID_TYPE = "Uuid";
  private static final Pattern PRODUCED_TYPES = Pattern.compile("[ \\t]*<producedTypes>.*?</producedTypes>\\r?\\n", Pattern.DOTALL);
  private static final Pattern NAME = Pattern.compile("<name>([^<]+)</name>");
  private static final String INDENT = "  ";

  private EdtBorrow() {
  }

  /**
   * Заимствует объект в расширение и вписывает его в состав.
   *
   * @param objectMdo описание объекта расширяемой конфигурации
   * @param extensionConfigurationMdo описание расширения
   * @param model метамодель EDT
   * @return описание заимствованного объекта
   * @throws IOException если файлы не читаются или не пишутся
   */
  public static Path borrowObject(Path objectMdo, Path extensionConfigurationMdo, EdtModel model) throws IOException {
    return borrowObject(objectMdo, extensionConfigurationMdo, model, null);
  }

  /**
   * Заимствует объект или его форму вместе с владельцем в расширение.
   *
   * @param objectMdo описание объекта основной конфигурации
   * @param extensionConfigurationMdo описание расширения
   * @param model метамодель EDT
   * @param formName имя подчинённой формы либо null для самого объекта
   * @return путь к описанию владельца в расширении
   * @throws IOException если файлы не читаются или не пишутся
   */
  public static Path borrowObject(Path objectMdo, Path extensionConfigurationMdo, EdtModel model, String formName)
      throws IOException {
    // Отказ при заимствовании зависимостей не должен оставлять сам объект в составе.
    if (extensionConfigurationMdo.getFileSystem() == FileSystems.getDefault()) {
      try (var session = WriteSession.open()) {
        Path result = borrowObject(session.path(objectMdo), session.path(extensionConfigurationMdo),
          model, formName);
        session.publish();
        return Path.of(result.toString());
      }
    }
    String original = Files.readString(objectMdo, StandardCharsets.UTF_8);
    Matcher root = ROOT.matcher(original);
    Map<String, String> attributes = new HashMap<>();
    if (root.find()) {
      Matcher attribute = ATTRIBUTE.matcher(root.group(2));
      while (attribute.find()) {
        attributes.put(attribute.group(1), attribute.group(2));
      }
    }
    if (!attributes.containsKey(UUID)) {
      throw new IllegalArgumentException("Не найден корневой узел объекта в " + objectMdo);
    }
    String kind = root.group(1);
    Matcher name = NAME.matcher(original);
    if (!name.find(root.end())) {
      throw new IllegalArgumentException("У объекта нет имени: " + objectMdo);
    }
    String objectName = name.group(1);
    CatalogNameConstraints.check(objectName);
    var configuration = EdtObjectReader.read(extensionConfigurationMdo);
    if (!"Configuration".equals(configuration.kind()) || configuration.list("extension").isEmpty()) {
      throw new IllegalArgumentException("Для заимствования укажите конфигурацию расширения.");
    }
    EPackage extensions = model.packageOf(EXTENSION_NAMESPACE);
    String extensionClass = kind + "Extension";
    if (extensions == null || extensions.getEClassifier(extensionClass) == null) {
      throw new IllegalArgumentException("Объекты вида " + kind + " в расширение не заимствуются.");
    }

    Path subdir = objectMdo.toAbsolutePath().normalize().getParent().getParent();
    Path target = EdtObjectScaffold.sourceRoot(extensionConfigurationMdo)
        .resolve(subdir.getFileName().toString())
        .resolve(objectName)
        .resolve(objectName + ".mdo");
    boolean existing = Files.exists(target);
    boolean listed = EdtConfigurationLists.names(extensionConfigurationMdo, model, kind)
        .stream().anyMatch(objectName::equalsIgnoreCase);
    if ((existing || listed) && (formName == null || !existing || !listed)) {
      throw new IllegalArgumentException("Объект уже заимствован: " + objectName);
    }

    String eol = original.contains("\r\n") ? "\r\n" : "\n";
    Matcher produced = PRODUCED_TYPES.matcher(original);
    String producedTypes = produced.find() ? produced.group() : "";
    // Собственные UUID меняем до добавления ссылки на объект основной конфигурации.
    String seed = EdtObjectScaffold.seed("borrow|" + kind + "|" + objectName,
        Files.readString(extensionConfigurationMdo, StandardCharsets.UTF_8));
    boolean keepMapping = Boolean.parseBoolean(configuration.property("keepMappingToExtendedConfigurationObjectsByIDs"))
        && model.classOf(kind).getEStructuralFeature("extendedConfigurationObject") != null;
    String link = keepMapping ? " extendedConfigurationObject=\"" + attributes.get(UUID) + "\"" : "";
    String ids = identifiers(model.classOf(kind), attributes, objectMdo, seed, link);
    boolean commonForm = "CommonForm".equals(kind);
    String state = extensionState(keepMapping, kind, INDENT, eol);
    String adopted = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + eol
        + "<mdclass:" + kind + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
        + " xmlns:mdclass=\"http://g5.1c.ru/v8/dt/metadata/mdclass\""
        + " xmlns:mdclassExtension=\"" + EXTENSION_NAMESPACE + "\""
        + ids + ">" + eol
        + EdtObjectScaffold.freshUuids(producedTypes, seed)
        + INDENT + "<name>" + objectName + "</name>" + eol
        + INDENT + "<objectBelonging>Adopted</objectBelonging>" + eol
        + INDENT + "<extension xsi:type=\"mdclassExtension:" + extensionClass + "\"" + state + eol
        + "</mdclass:" + kind + ">" + eol;

    if (existing) {
      adopted = Files.readString(target);
      var owner = EdtObjectReader.parse(adopted);
      String sourceId = owner.attributes().get("extendedConfigurationObject");
      if (!"Adopted".equals(owner.property("objectBelonging"))
          || sourceId != null && !sourceId.equalsIgnoreCase(attributes.get(UUID))) {
        throw new IllegalArgumentException("В расширении уже есть другой объект с именем " + objectName + ".");
      }
    }
    if (commonForm || formName != null) {
      Path source = objectMdo.getParent();
      Path directory = target.getParent();
      if (formName != null) {
        CatalogNameConstraints.check(formName);
        var form = EdtObjectReader.parse(original).list("forms").stream()
            .filter(node -> formName.equals(node.name()) && !node.uuid().isEmpty()).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("У объекта нет формы " + formName + "."));
        adopted = insertForm(adopted, model, kind, form, keepMapping);
        source = source.resolve("Forms").resolve(formName);
        directory = directory.resolve("Forms").resolve(formName);
      }
      if (Files.exists(directory)) {
        throw new IllegalArgumentException("Каталог формы уже есть в расширении: " + directory);
      }
      String body = BorrowedForm.edt(Files.readString(source.resolve("Form.form")));
      Files.createDirectories(directory.resolve("BaseForm"));
      Files.writeString(directory.resolve("BaseForm/Form.form"), body);
      Files.writeString(directory.resolve("Form.form"), body);
      BorrowedForm.copyItemPictures(source, directory);
    }
    Files.createDirectories(target.getParent());
    Files.writeString(target, adopted, StandardCharsets.UTF_8);
    if (!existing) {
      EdtObjectScaffold.appendReference(extensionConfigurationMdo, model, kind, objectName);
      BorrowDependencies.afterEdtBorrow(kind, objectMdo.toAbsolutePath(), target, extensionConfigurationMdo.toAbsolutePath());
    }
    return target;
  }

  private static String extensionState(boolean mapping, String kind, String indent, String eol) {
    String property = switch (kind) {
      case "CommonForm", "BasicForm" -> "<form>Extended</form>";
      case "ChartOfCharacteristicTypes" -> "<typeExtension/>";
      default -> "";
    };
    if (!mapping && property.isEmpty()) {
      return "/>";
    }
    String pad = eol + indent + INDENT;
    return ">" + (mapping ? pad + "<extendedConfigurationObject>Checked</extendedConfigurationObject>" : "")
        + (property.isEmpty() ? "" : pad + property) + eol + indent + "</extension>";
  }

  private static String insertForm(String xml, EdtModel model, String kind, EdtObjectReader.EdtNode form,
      boolean mapping) throws IOException {
    String eol = xml.contains("\r\n") ? "\r\n" : "\n";
    try {
      var forms = EdtObjectRegions.properties(xml, "forms");
      if (EdtObjectRegions.names(xml, forms).stream().anyMatch(form.name()::equalsIgnoreCase)) {
        throw new IllegalArgumentException("Форма уже есть в расширении: " + form.name());
      }
      int at = forms.isEmpty()
          ? EdtObjectRegions.insertionPoint(xml, EdtObjectScaffold.order(model, kind), "forms")
          : EdtObjectScaffold.lineEnd(xml, forms.getLast().end());
      String id = EdtObjectScaffold.freshUuids(form.uuid(), EdtObjectScaffold.seed("borrow|form|" + form.name(), xml));
      String link = mapping ? " extendedConfigurationObject=\"" + form.uuid() + "\"" : "";
      String node = "  <forms uuid=\"" + id + "\"" + link + ">" + eol
          + "    <name>" + form.name() + "</name>" + eol
          + "    <objectBelonging>Adopted</objectBelonging>" + eol
          + "    <extension xsi:type=\"mdclassExtension:BasicFormExtension\""
          + extensionState(mapping, "BasicForm", INDENT + INDENT, eol) + eol + "  </forms>" + eol;
      String result = xml.substring(0, at) + node + xml.substring(at);
      EdtObjectReader.parse(result);
      return result;
    } catch (XMLStreamException error) {
      throw new IOException("Не удалось разобрать состав форм объекта.", error);
    }
  }

  /**
   * Идентификаторы корня: {@code uuid} и остальные обязательные идентификаторы класса, у плана
   * обмена - {@code thisNode}. Значения - оригинала, свои они получают вместе с остальными.
   */
  private static String identifiers(EClass eClass, Map<String, String> original, Path objectMdo,
      String seed, String link) {
    StringBuilder out = new StringBuilder(" " + UUID + "=\"")
        .append(EdtObjectScaffold.freshUuids(original.get(UUID), seed)).append('"').append(link);
    for (EAttribute attribute : eClass.getEAllAttributes()) {
      String name = attribute.getName();
      if (!attribute.isRequired() || UUID.equals(name) || !UUID_TYPE.equals(attribute.getEAttributeType().getName())) {
        continue;
      }
      String value = original.get(name);
      if (value == null) {
        throw new IllegalArgumentException("У объекта нет идентификатора " + name + ": " + objectMdo);
      }
      out.append(' ').append(name).append("=\"").append(EdtObjectScaffold.freshUuids(value, seed)).append('"');
    }
    return out.toString();
  }
}
