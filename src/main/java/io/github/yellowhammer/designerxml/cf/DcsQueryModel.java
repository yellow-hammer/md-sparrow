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
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyExecutable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Модель запроса 1С, общая для CLI и конструктора в редакторе СКД. */
final class DcsQueryModel {

  private DcsQueryModel() {
  }

  record Field(String name, String expression) {
  }

  record Skipped(String expression, String reason) {
  }

  record Selection(List<Field> fields, List<Skipped> skipped) {
  }

  static Selection parseSelection(String query) {
    return parseSelection(query, null, null);
  }

  static synchronized Selection parseSelection(String query, Path templateXml, SchemaVersion version) {
    Map<String, Optional<List<String>>> sections = new HashMap<>();
    ProxyExecutable isSection = args -> sections.computeIfAbsent(args[0].asString(),
        table -> MdQueryTables.tabularSectionNames(templateXml, version, table))
      .map(names -> names.stream().anyMatch(args[1].asString()::equalsIgnoreCase)).orElse(null);
    Value selection = Script.API.invokeMember("autofillSelection", query, templateXml == null ? null : isSection);
    Value error = selection.getMember("error");
    if (error != null) {
      throw new IllegalArgumentException(error.asString());
    }
    List<Field> fields = new ArrayList<>();
    Value selected = selection.getMember("fields");
    for (long i = 0; i < selected.getArraySize(); i++) {
      Value field = selected.getArrayElement(i);
      fields.add(new Field(field.getMember("name").asString(), field.getMember("expression").asString()));
    }
    List<Skipped> skipped = new ArrayList<>();
    Value omitted = selection.getMember("skipped");
    for (long i = 0; i < omitted.getArraySize(); i++) {
      Value entry = omitted.getArrayElement(i);
      skipped.add(new Skipped(entry.getMember("expression").asString(), entry.getMember("reason").asString()));
    }
    return new Selection(List.copyOf(fields), List.copyOf(skipped));
  }

  /** Поля источников запроса списка. Строковые литералы и комментарии не создают зависимостей. */
  static synchronized Map<String, java.util.Set<String>> listSources(String query) {
    Value parsed = Script.API.invokeMember("parse", query);
    Value statements = parsed.getMember("model").getMember("statements");
    Map<String, java.util.Set<String>> result = new java.util.LinkedHashMap<>();
    if (parsed.getMember("diagnostics").getArraySize() != 0 || statements.getArraySize() != 1) {
      throw new IllegalArgumentException("Не удалось определить источники запроса списка. Заимствуйте его в Конфигураторе.");
    }
    Value tokens = Script.API.invokeMember("canonTokens", query);
    Value parts = statements.getArrayElement(0).getMember("parts");
    if (parts == null || parts.getArraySize() != 1) {
      throw new IllegalArgumentException("Заимствуйте список с объединением в Конфигураторе.");
    }
    collectSources(parts.getArrayElement(0).getMember("from"), tokens, result);
    return result;
  }

  private static void collectSources(Value entries, Value tokens, Map<String, java.util.Set<String>> result) {
    if (entries == null || !entries.hasArrayElements()) {
      return;
    }
    for (long i = 0; i < entries.getArraySize(); i++) {
      Value entry = entries.getArrayElement(i);
      Value source = entry.getMember("source");
      if (!"table".equals(source.getMember("kind").asString())) {
        throw new IllegalArgumentException("Заимствуйте список с вложенным запросом в Конфигураторе.");
      }
      String table = source.getMember("table").asString();
      String[] path = table.split("\\.");
      String kind = path.length == 2 ? MdQueryTables.tableKind(path[0]) : null;
      if (kind == null) {
        throw new IllegalArgumentException("Не удалось определить таблицу " + table + ".");
      }
      Value label = source.getMember("alias");
      String alias = label == null || label.isNull() ? path[1] : label.asString();
      var fields = result.computeIfAbsent(kind + "." + path[1], key -> new java.util.LinkedHashSet<>());
      for (long j = 0; j + 2 < tokens.getArraySize(); j++) {
        if (alias.equalsIgnoreCase(tokens.getArrayElement(j).asString())
            && ".".equals(tokens.getArrayElement(j + 1).asString())) {
          fields.add(alias + "." + tokens.getArrayElement(j + 2).asString());
        }
      }
      collectSources(entry.getMember("joins"), tokens, result);
    }
  }

  static synchronized List<String> parametersOf(String query) {
    Value names = Script.API.invokeMember("parametersOf", query);
    List<String> out = new ArrayList<>();
    for (long i = 0; i < names.getArraySize(); i++) {
      out.add(names.getArrayElement(i).asString());
    }
    return List.copyOf(out);
  }

  /** Один контекст на процесс. Входной запрос передаётся строкой в функцию из ресурса JAR. */
  private static final class Script {

    private static final Context CONTEXT = Context.newBuilder("js")
      .option("engine.WarnInterpreterOnly", "false")
      .build();
    private static final Value API = load();

    private static Value load() {
      URL resource = DcsQueryModel.class.getResource("dcs-editor-query-model.js");
      if (resource == null) {
        throw new IllegalStateException("В сборке нет модели запроса СКД.");
      }
      try {
        CONTEXT.eval(Source.newBuilder("js", resource).build());
        return CONTEXT.getBindings("js").getMember("DcsQueryModel");
      } catch (IOException e) {
        throw new UncheckedIOException("Не удалось загрузить модель запроса СКД.", e);
      }
    }
  }
}
