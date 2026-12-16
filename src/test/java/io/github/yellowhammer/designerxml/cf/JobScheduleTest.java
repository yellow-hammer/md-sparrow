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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonObject;
import io.github.yellowhammer.designerxml.Ssl31SubmodulePaths;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

class JobScheduleTest {

  private static final Path DESIGNER = Ssl31SubmodulePaths.configurationXml().getParent();
  private static final Path EDT = Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src");

  @Test
  void readsMatchingDesignerAndEdtSchedules() throws Exception {
    try (var jobs = Files.list(DESIGNER.resolve("ScheduledJobs"))) {
      var names = jobs.filter(job -> Files.isRegularFile(job.resolve("Ext/Schedule.xml")))
        .map(job -> job.getFileName().toString()).toList();
      assertThat(names).contains("ЗагрузкаКурсовВалют", "ОбновлениеАгрегатов");
      for (String name : names) {
        assertThat(JobSchedule.read(schedule(true, name))).as(name).isEqualTo(JobSchedule.read(schedule(false, name)));
      }
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void changesOnlyTheSelectedInterval(boolean edt, @TempDir Path temp) throws Exception {
    Path file = copy(schedule(edt, "ОбновлениеАгрегатов"), temp);
    String before = Files.readString(file);
    var intervals = JobSchedule.read(file).getAsJsonArray("dailySchedules");
    assertThat(intervals.size()).isEqualTo(2);
    var changes = new JsonObject();
    intervals.get(1).getAsJsonObject().addProperty("beginTime", "14:30:00");
    changes.add("dailySchedules", intervals);

    JobSchedule.write(file, changes);

    assertThat(Files.readString(file)).isEqualTo(before.replace("14:00:00", "14:30:00"));
    assertThat(JobSchedule.read(file).get("dailySchedules")).isEqualTo(intervals);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void addsAndClearsCalendarAndIntervals(boolean edt, @TempDir Path temp) throws Exception {
    Path file = copy(schedule(edt, "РегламентнаяОбработкаОчередиЗадач"), temp);
    var empty = JobSchedule.read(file);
    var full = JobSchedule.read(schedule(edt, "ОбновлениеАгрегатов"));

    JobSchedule.write(file, full);
    assertThat(JobSchedule.read(file)).isEqualTo(full);
    JobSchedule.write(file, empty);
    assertThat(JobSchedule.read(file)).isEqualTo(empty);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void respectsSupportOfScheduledJob(boolean edt, @TempDir Path temp) throws Exception {
    String job = "ЗагрузкаКурсовВалют";
    if (edt) {
      copy(EDT.resolve("Configuration/Configuration.mdo"), temp);
      copy(EDT.resolve("Configuration/Configuration.distr"), temp);
      copy(EDT.resolve("ScheduledJobs/" + job + "/" + job + ".mdo"), temp);
    } else {
      copy(DESIGNER.resolve("Configuration.xml"), temp);
      copy(DESIGNER.resolve("Ext/ParentConfigurations.bin"), temp);
      copy(DESIGNER.resolve("ScheduledJobs/" + job + ".xml"), temp);
    }
    Path file = copy(schedule(edt, job), temp);
    String before = Files.readString(file);
    var changes = new JsonObject();
    changes.addProperty("beginTime", "08:30:00");

    assertThatThrownBy(() -> JobSchedule.write(file, changes))
      .isInstanceOf(IllegalStateException.class).hasMessageContaining("на поддержке поставщика");
    assertThat(Files.readString(file)).isEqualTo(before);
  }

  private static Path schedule(boolean edt, String job) {
    String dir = "ScheduledJobs/" + job;
    return edt ? EDT.resolve(dir + "/Schedule.schedule") : DESIGNER.resolve(dir + "/Ext/Schedule.xml");
  }

  private static Path copy(Path source, Path temp) throws IOException {
    Path root = source.startsWith(DESIGNER) ? DESIGNER : EDT;
    Path file = temp.resolve(root.relativize(source));
    Files.createDirectories(file.getParent());
    return Files.copy(source, file);
  }
}
