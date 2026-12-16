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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.yellowhammer.designerxml.cf.XmlGranularPatch.Replacement;
import io.github.yellowhammer.designerxml.cf.XmlTextRegions.Element;
import io.github.yellowhammer.edt.EdtSupportRules;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Расписание регламентного задания в Schedule.xml и Schedule.schedule. */
public final class JobSchedule {
  private static final List<String> LISTS = List.of("weekDays", "months", "dailySchedules");
  private static final List<String> WEEK = List.of("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun");
  private static final List<String> MONTHS = List.of("Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec");
  private static final List<String> DAILY = List.of("beginTime", "endTime", "completionTime",
    "completionInterval", "repeatPeriodInDay", "repeatPause");
  private static final List<String> CALENDAR = List.of("beginDate", "endDate", "daysRepeatPeriod",
    "weeksPeriod", "weekDayInMonth", "dayInMonth");

  private final String xml;
  private final boolean edt;
  private final Element schedule;
  private final String separator;

  private JobSchedule(Path file) throws IOException {
    xml = Files.readString(file);
    Element root = XmlTextRegions.parse(xml);
    edt = "Schedule".equals(root.local) && "http://g5.1c.ru/v8/dt/schedule".equals(root.namespace);
    if (edt) {
      schedule = root;
    } else if ("JobSchedule".equals(root.local) && "http://v8.1c.ru/8.3/xcf/extrnprops".equals(root.namespace)) {
      schedule = root.child("Schedule");
    } else {
      throw new IllegalArgumentException("Неизвестный формат расписания.");
    }
    if (schedule == null || !edt && (schedule.child("WeekDays") == null || schedule.child("Months") == null)) {
      throw new IllegalArgumentException("В файле нет расписания регламентного задания.");
    }
    separator = XmlGranularPatch.fileEol(xml) + (schedule.children.isEmpty() ? "  "
      : XmlGranularPatch.currentLineIndent(xml, schedule.children.getFirst().start));
  }

  /**
   * Читает расписание. Дни недели нумеруются с понедельника, месяцы с января.
   *
   * @param file файл расписания
   * @return поля расписания и список интервалов дня
   * @throws IOException при ошибке чтения
   */
  public static JsonObject read(Path file) throws IOException {
    return new JobSchedule(file).data();
  }

  /**
   * Меняет переданные поля, списки передаются целиком.
   *
   * @param file файл расписания
   * @param changes изменённые поля
   * @throws IOException при ошибке чтения или записи
   */
  public static void write(Path file, JsonObject changes) throws IOException {
    JobSchedule source = new JobSchedule(file);
    if (source.edt) {
      EdtSupportRules.ensureEditable(file);
    } else {
      SupportRules.ensureEditable(file);
    }
    String updated = source.apply(changes);
    if (!source.xml.equals(updated)) {
      XmlTextRegions.parse(updated);
      Files.writeString(file, updated);
    }
  }

  private String tag(String field) {
    if (edt) {
      return field;
    }
    return field.equals("dailySchedules") ? "DetailedDailySchedules"
      : Character.toUpperCase(field.charAt(0)) + field.substring(1);
  }

  private JsonObject data() {
    var result = attributes(schedule);
    result.add("weekDays", calendar("weekDays", WEEK));
    result.add("months", calendar("months", MONTHS));
    var daily = new JsonArray();
    for (Element item : schedule.children(tag("dailySchedules"))) {
      daily.add(attributes(item));
    }
    result.add("dailySchedules", daily);
    return result;
  }

  private JsonObject attributes(Element node) {
    var data = new JsonObject();
    if (node == schedule) {
      readFields(data, node, CALENDAR);
    }
    readFields(data, node, DAILY);
    return data;
  }

  private void readFields(JsonObject data, Element node, List<String> fields) {
    for (String field : fields) {
      String value = node.attributes.get(tag(field));
      if (field.endsWith("Date")) {
        data.addProperty(field, value == null ? "0001-01-01" : value);
      } else if (field.endsWith("Time")) {
        data.addProperty(field, value == null ? "00:00:00" : value);
      } else {
        data.addProperty(field, value == null ? 0 : integer(field, value));
      }
    }
  }

  private static int integer(String field, String value) {
    try {
      return Integer.parseInt(value);
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Ожидается целое число в поле расписания: " + field, e);
    }
  }

  private JsonArray calendar(String field, List<String> names) {
    var result = new JsonArray();
    for (Element item : schedule.children(tag(field))) {
      if (!item.value().isBlank()) {
        for (String word : item.value().trim().split("\\s+")) {
          result.add(edt ? names.indexOf(word) + 1 : integer(field, word));
        }
      }
    }
    return result;
  }

  private String apply(JsonObject changes) {
    var patches = new ArrayList<Replacement>();
    JsonObject original = data();
    String opening = changeAttributes(schedule, changes, original);
    int after = schedule.openEnd;
    for (String name : LISTS) {
      List<Element> old = schedule.children(tag(name));
      if (!old.isEmpty()) {
        after = old.getLast().end;
      }
      if (!changes.has(name) || changes.get(name).equals(original.get(name))) {
        continue;
      }
      if (!changes.get(name).isJsonArray()) {
        throw new IllegalArgumentException("Ожидается список: " + name);
      }
      var list = changes.getAsJsonArray(name);
      var items = name.equals("dailySchedules") ? intervals(list, old) : calendarItems(name, list);
      for (int i = 0; i < old.size(); i++) {
        Element node = old.get(i);
        if (i < items.size()) {
          patches.add(new Replacement(node.start, node.end, items.get(i)));
        } else {
          int from = node.start - separator.length();
          patches.add(new Replacement(xml.startsWith(separator, from) ? from : node.start, node.end, ""));
        }
      }
      for (int i = old.size(); i < items.size(); i++) {
        patches.add(new Replacement(after, after, separator + items.get(i)));
      }
    }
    if (schedule.empty() && !patches.isEmpty()) {
      opening = opening.substring(0, opening.length() - 2) + ">";
      patches.add(new Replacement(after, after, XmlGranularPatch.fileEol(xml) + "</" + schedule.name + ">"));
    }
    patches.add(new Replacement(schedule.start, schedule.openEnd, opening));
    return XmlGranularPatch.apply(xml, patches);
  }

  private List<String> calendarItems(String name, JsonArray list) {
    List<String> names = name.equals("weekDays") ? WEEK : MONTHS;
    List<String> values = new ArrayList<>();
    for (JsonElement item : list) {
      int index = integer(name, item.getAsString()) - 1;
      if (index < 0 || index >= names.size()) {
        throw new IllegalArgumentException("Неверный номер дня недели или месяца.");
      }
      String value = edt ? "<" + name + ">" + names.get(index) + "</" + name + ">" : Integer.toString(index + 1);
      if (values.contains(value)) {
        throw new IllegalArgumentException("День недели или месяц указан дважды.");
      }
      values.add(value);
    }
    if (edt) {
      return values;
    }
    String tag = schedule.child(tag(name)).name;
    return List.of(values.isEmpty() ? "<" + tag + "/>" : "<" + tag + ">" + String.join(" ", values) + "</" + tag + ">");
  }

  private List<String> intervals(JsonArray list, List<Element> old) {
    List<String> items = new ArrayList<>();
    for (int i = 0; i < list.size(); i++) {
      if (!list.get(i).isJsonObject()) {
        throw new IllegalArgumentException("Ожидается интервал дня.");
      }
      JsonObject day = list.get(i).getAsJsonObject();
      if (day.size() != DAILY.size() || !day.keySet().containsAll(DAILY)) {
        throw new IllegalArgumentException("Не заполнены поля интервала дня.");
      }
      if (i < old.size()) {
        Element node = old.get(i);
        items.add(changeAttributes(node, day, attributes(node)) + xml.substring(node.openEnd, node.end));
      } else {
        items.add(newInterval(day));
      }
    }
    return items;
  }

  private String newInterval(JsonObject day) {
    var attrs = new StringBuilder();
    for (String field : DAILY) {
      String value = checked(field, day.get(field));
      if (!edt || !"0".equals(value)) {
        attrs.append(" ").append(tag(field)).append("=\"").append(value).append("\"");
      }
    }
    if (edt) {
      return "<dailySchedules" + attrs + "/>";
    }
    // В выгрузке интервал дня сам имеет тип JobSchedule с обязательными WeekDays и Months.
    String week = schedule.child("WeekDays").name;
    String tag = week.substring(0, week.length() - "WeekDays".length()) + tag("dailySchedules");
    return "<" + tag + " BeginDate=\"0001-01-01\" EndDate=\"0001-01-01\"" + attrs
      + " WeekDayInMonth=\"0\" DayInMonth=\"0\" WeeksPeriod=\"1\" DaysRepeatPeriod=\"0\">"
      + separator + "\t<" + week + "/>" + separator + "\t<" + schedule.child("Months").name + "/>"
      + separator + "</" + tag + ">";
  }

  private String changeAttributes(Element node, JsonObject changes, JsonObject original) {
    String head = xml.substring(node.start, node.openEnd);
    for (String field : changes.keySet()) {
      if (LISTS.contains(field)) {
        continue;
      }
      if (!original.has(field)) {
        throw new IllegalArgumentException("Неизвестное поле расписания: " + field);
      }
      if (original.get(field).equals(changes.get(field))) {
        continue;
      }
      String key = tag(field);
      String value = checked(field, changes.get(field));
      var match = Pattern.compile("\\s" + key + "\\s*=\\s*([\"'])(.*?)\\1").matcher(head);
      if (match.find()) {
        head = edt && value.equals("0") ? head.substring(0, match.start()) + head.substring(match.end())
          : head.substring(0, match.start(2)) + value + head.substring(match.end(2));
      } else {
        int at = head.length() - (node.empty() ? 2 : 1);
        head = head.substring(0, at) + " " + key + "=\"" + value + "\"" + head.substring(at);
      }
    }
    return head;
  }

  private static String checked(String field, JsonElement input) {
    String value = input.isJsonPrimitive() ? input.getAsString() : "";
    boolean valid;
    try {
      if (field.endsWith("Date")) {
        valid = value.length() == 10 && LocalDate.parse(value).getYear() > 0;
      } else if (field.endsWith("Time")) {
        LocalTime.parse(value);
        valid = value.length() == 8;
      } else {
        int number = integer(field, value);
        valid = switch (field) {
          case "weekDayInMonth" -> number >= -5 && number <= 5;
          case "dayInMonth" -> number >= -31 && number <= 31;
          default -> number >= 0;
        };
        value = Integer.toString(number);
      }
    } catch (DateTimeException e) {
      valid = false;
    }
    if (!valid) {
      throw new IllegalArgumentException("Неверное значение поля расписания: " + field);
    }
    return value;
  }
}
