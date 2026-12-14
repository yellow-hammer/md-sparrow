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

import io.github.yellowhammer.designerxml.Cancellation;

import org.w3c.dom.Element;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static io.github.yellowhammer.designerxml.cf.XmlGraphReader.childrenLocal;
import static io.github.yellowhammer.designerxml.cf.XmlGraphReader.firstChildLocal;
import static io.github.yellowhammer.designerxml.cf.XmlGraphReader.text;

/** Документы, их реквизиты в графах журналов и движения по регистрам. */
final class CfDocumentValidation {

  private static final Set<String> TYPES = Set.of("DocumentJournal", "InformationRegister", "AccumulationRegister");

  private final Map<String, Set<String>> attributes = new HashMap<>();
  private final Set<String> commonAttributes = new HashSet<>();
  private final Set<String> registers = new HashSet<>();
  private boolean complete;

  private CfDocumentValidation(boolean complete) {
    this.complete = complete;
  }

  static void check(Path root, List<ChildObjectEntry> declared, boolean extension, List<CfDumpFinding> findings) {
    if (declared.stream().noneMatch(entry -> TYPES.contains(entry.objectType()))) {
      return;
    }
    // В расширении или при потере файла документа отсутствие регистратора недоказуемо.
    boolean complete = !extension && findings.stream().noneMatch(f -> "Document".equals(f.objectType()));
    CfDocumentValidation documents = new CfDocumentValidation(complete);
    for (ChildObjectEntry entry : declared) {
      if ("Document".equals(entry.objectType())) {
        documents.readDocument(entry.name(), readOwn(root, entry, findings));
      } else if ("CommonAttribute".equals(entry.objectType())) {
        documents.commonAttributes.add("CommonAttribute." + entry.name());
      }
    }
    for (ChildObjectEntry entry : declared) {
      if (!TYPES.contains(entry.objectType())) {
        continue;
      }
      Element object = readOwn(root, entry, findings);
      if (object == null) {
        continue;
      }
      Element properties = firstChildLocal(object, "Properties");
      Element children = firstChildLocal(object, "ChildObjects");
      if ("DocumentJournal".equals(entry.objectType())) {
        documents.checkJournal(entry, properties, children, findings);
      } else {
        documents.checkRegister(entry, properties, children, findings);
      }
    }
  }

  private static Element readOwn(Path root, ChildObjectEntry entry, List<CfDumpFinding> findings) {
    Cancellation.checkpoint();
    Path file = root.resolve(path(entry));
    if (!Files.isRegularFile(file)) {
      return null;
    }
    Element object;
    try {
      object = firstChildLocal(XmlGraphReader.parse(file).getDocumentElement(), entry.objectType());
    } catch (IOException e) {
      if (findings.stream().noneMatch(f -> f.path().equals(path(entry)))) {
        findings.add(finding(entry, CfDumpValidation.KIND_INVALID_XML, "не удалось прочитать XML объекта"));
      }
      return null;
    }
    Element properties = firstChildLocal(object, "Properties");
    return AdoptedStates.ADOPTED.equals(text(firstChildLocal(properties, "ObjectBelonging"))) ? null : object;
  }

  private void readDocument(String name, Element document) {
    if (document == null) {
      complete = false;
      return;
    }
    Set<String> fields = new HashSet<>();
    for (Element field : childrenLocal(firstChildLocal(document, "ChildObjects"), "Attribute")) {
      String fieldName = text(firstChildLocal(firstChildLocal(field, "Properties"), "Name"));
      if (fieldName != null) {
        fields.add(fieldName);
      }
    }
    attributes.put("Document." + name, fields);
    registers.addAll(items(firstChildLocal(document, "Properties"), "RegisterRecords"));
  }

  private void checkJournal(ChildObjectEntry entry, Element properties, Element children, List<CfDumpFinding> findings) {
    List<String> documents = items(properties, "RegisteredDocuments");
    if (documents.isEmpty()) {
      findings.add(finding(entry, CfDumpValidation.KIND_EMPTY_JOURNAL, "у журнала не заданы документы"));
    }
    Set<String> referenced = new LinkedHashSet<>(documents);
    for (Element column : childrenLocal(children, "Column")) {
      Element props = firstChildLocal(column, "Properties");
      String name = text(firstChildLocal(props, "Name"));
      List<String> references = items(props, "References");
      if (references.isEmpty()) {
        findings.add(finding(entry, CfDumpValidation.KIND_DANGLING_REFERENCE, "не задано содержимое графы " + name));
      }
      for (String reference : references) {
        if (reference.startsWith("CommonAttribute.") && (!complete || commonAttributes.contains(reference))) {
          continue;
        }
        String[] parts = reference.split("\\.", -1);
        if (parts.length != 4 || !"Document".equals(parts[0]) || parts[1].isEmpty()
            || !"Attribute".equals(parts[2]) || parts[3].isEmpty()) {
          findings.add(finding(entry, CfDumpValidation.KIND_DANGLING_REFERENCE,
            "графа " + name + " содержит неверную ссылку: " + reference));
          continue;
        }
        String document = "Document." + parts[1];
        referenced.add(document);
        Set<String> fields = attributes.get(document);
        if (fields != null && !fields.contains(parts[3])) {
          findings.add(finding(entry, CfDumpValidation.KIND_DANGLING_REFERENCE,
            "графа " + name + " ссылается на отсутствующий реквизит: " + reference));
        }
      }
    }
    if (complete) {
      for (String document : referenced) {
        if (!attributes.containsKey(document)) {
          findings.add(finding(entry, CfDumpValidation.KIND_DANGLING_REFERENCE, "нет документа: " + document));
        }
      }
    }
  }

  private void checkRegister(ChildObjectEntry entry, Element properties, Element children, List<CfDumpFinding> findings) {
    boolean accumulation = "AccumulationRegister".equals(entry.objectType());
    if (firstChildLocal(children, "Resource") == null) {
      if (accumulation) {
        findings.add(finding(entry, CfDumpValidation.KIND_MISSING_RESOURCE, "у регистра накопления нет ресурсов"));
      } else if (firstChildLocal(children, "Dimension") == null && firstChildLocal(children, "Attribute") == null) {
        findings.add(finding(entry, CfDumpValidation.KIND_EMPTY_REGISTER,
          "у регистра сведений нет измерений, ресурсов и реквизитов"));
      }
    }
    boolean needsRecorder = accumulation || "RecorderSubordinate".equals(text(firstChildLocal(properties, "WriteMode")));
    if (complete && needsRecorder && !registers.contains(entry.objectType() + "." + entry.name())) {
      findings.add(finding(entry, CfDumpValidation.KIND_MISSING_RECORDER, "у регистра нет документа-регистратора"));
    }
  }

  private static List<String> items(Element properties, String list) {
    return childrenLocal(firstChildLocal(properties, list), "Item").stream()
      .map(XmlGraphReader::text).filter(Objects::nonNull).toList();
  }

  private static String path(ChildObjectEntry entry) {
    return CfObjectPathResolver.subdirsByType().get(entry.objectType()) + "/" + entry.name() + ".xml";
  }

  private static CfDumpFinding finding(ChildObjectEntry entry, String kind, String message) {
    return CfDumpFinding.ofObject(path(entry), entry.objectType(), entry.name(), kind, message);
  }
}
