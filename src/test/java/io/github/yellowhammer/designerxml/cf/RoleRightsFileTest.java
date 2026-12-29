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

import io.github.yellowhammer.designerxml.Ssl31SubmodulePaths;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

class RoleRightsFileTest {

  @TempDir Path tempDir;

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
  void правкаШаблонаСохраняетПраваИСоседниеОграничения(boolean edt) throws Exception {
    Path roles = edt ? Path.of(System.getProperty("fixtures.ssl31edt.root"), "ssl31", "src", "Roles")
      : Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Roles");
    String name = "_ДемоДобавлениеИзменениеКассовыхДокументов";
    Path source = edt ? roles.resolve(name).resolve(name + ".mdo") : roles.resolve(name + ".xml");
    Path role = tempDir.resolve(roles.relativize(source));
    Files.createDirectories(role.getParent());
    Files.copy(source, role);
    Path file = RoleRightsFile.rightsPath(role);
    Files.createDirectories(file.getParent());
    Files.copy(RoleRightsFile.rightsPath(source), file);
    var before = RoleRightsFile.read(role);
    var first = before.templates.getFirst();
    var changed = new RoleRightsFile.Template(first.name(), first.condition() + "\n// <проверка> &");
    var templates = new java.util.ArrayList<>(before.templates);
    templates.set(0, changed);
    RoleRightsFile.applyEdits(role, List.of(), java.util.Map.of(), templates);
    var after = RoleRightsFile.read(role);
    assertThat(after.templates).containsExactlyElementsOf(templates);
    assertThat(after.objects).usingRecursiveComparison().isEqualTo(before.objects);
    String written = Files.readString(file);
    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
      RoleRightsFile.applyEdits(role, List.of(), java.util.Map.of(), List.of()))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("используется");
    assertThat(Files.readString(file)).isEqualTo(written);
  }

  private Path copyRole() throws Exception {
    Path roles = Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Roles");
    Path source = Files.list(roles).filter(p -> p.toString().endsWith(".xml")).findFirst().orElseThrow();
    String stem = source.getFileName().toString().replace(".xml", "");
    Path roleXml = tempDir.resolve(source.getFileName());
    Files.copy(source, roleXml);
    Path rights = roles.resolve(stem).resolve("Ext").resolve("Rights.xml");
    Path target = tempDir.resolve(stem).resolve("Ext").resolve("Rights.xml");
    Files.createDirectories(target.getParent());
    Files.copy(rights, target);
    return roleXml;
  }

  /** Копия роли ssl31, у которой включено «Устанавливать права для новых объектов». */
  private Path copyRoleWithRightsForNewObjects() throws Exception {
    Path roles = Ssl31SubmodulePaths.projectRoot().resolve("src/cf/Roles");
    try (java.util.stream.Stream<Path> files = Files.list(roles)) {
      for (Path source : files.filter(p -> p.toString().endsWith(".xml")).sorted().toList()) {
        String stem = source.getFileName().toString().replace(".xml", "");
        Path rights = roles.resolve(stem).resolve("Ext").resolve("Rights.xml");
        if (Files.isRegularFile(rights) && Files.readString(rights).contains("<setForNewObjects>true<")) {
          Path roleXml = tempDir.resolve(source.getFileName());
          Files.copy(source, roleXml);
          Path target = tempDir.resolve(stem).resolve("Ext").resolve("Rights.xml");
          Files.createDirectories(target.getParent());
          Files.copy(rights, target);
          return roleXml;
        }
      }
    }
    throw new AssertionError("в ssl31 нет роли с правами для новых объектов");
  }

  @Test
  void revokeKeepsExplicitFalseWhenRightsGrantedByDefault() throws Exception {
    Path roleXml = copyRoleWithRightsForNewObjects();
    Path rights = RoleRightsFile.rightsPath(roleXml);
    String before = Files.readString(rights);
    String document = RoleRightsFile.read(roleXml).objects.stream()
      .filter(item -> item.name.startsWith("Document.") && item.name.split("\\.").length == 2)
      .filter(item -> item.rights.stream().noneMatch(right -> "InputByString".equals(right.name)))
      .map(item -> item.name)
      .findFirst()
      .orElseThrow();

    RoleRightsFile.Edit revoke = new RoleRightsFile.Edit();
    revoke.object = document;
    revoke.right = "InputByString";
    revoke.value = false;
    RoleRightsFile.applyEdits(roleXml, List.of(revoke));

    assertThat(RoleRightsFile.read(roleXml).objects)
      .filteredOn(item -> document.equals(item.name))
      .singleElement()
      .satisfies(item -> assertThat(item.rights)
        .anySatisfy(right -> {
          assertThat(right.name).isEqualTo("InputByString");
          assertThat(right.value).isFalse();
        }));

    // Возврат к умолчанию убирает запись, и файл становится прежним
    RoleRightsFile.Edit grant = new RoleRightsFile.Edit();
    grant.object = document;
    grant.right = "InputByString";
    grant.value = true;
    RoleRightsFile.applyEdits(roleXml, List.of(grant));
    assertThat(Files.readString(rights)).isEqualTo(before);
  }

  /** Роль с ограничением доступа по условию и с шаблоном ограничений в конце файла. */
  private Path copyRestrictedRole() throws Exception {
    Path fixture = Path.of("src", "test", "resources", "role-rights").toAbsolutePath();
    Path roleXml = tempDir.resolve("РольСОграничением.xml");
    Files.copy(fixture.resolve("РольСОграничением.xml"), roleXml);
    Path rights = tempDir.resolve("РольСОграничением").resolve("Ext").resolve("Rights.xml");
    Files.createDirectories(rights.getParent());
    Files.copy(fixture.resolve("РольСОграничением/Ext/Rights.xml"), rights);
    return roleXml;
  }

  @Test
  void readsRightWithRestriction() throws Exception {
    RoleRightsFile.Dto dto = RoleRightsFile.read(copyRestrictedRole());

    RoleRightsFile.ObjectRights document = dto.objects.stream()
      .filter(item -> "Document.Заказ".equals(item.name))
      .findFirst()
      .orElseThrow();
    assertThat(document.rights).extracting(right -> right.name).containsExactly("Read", "Insert", "Update");
    assertThat(document.rights.get(0).value).isTrue();
    assertThat(document.rights.get(0).restricted).isTrue();
    assertThat(document.rights.get(1).restricted).isFalse();
  }

  @Test
  void keepsRestrictionWhenNeighbourRightChanges() throws Exception {
    Path roleXml = copyRestrictedRole();
    Path rights = RoleRightsFile.rightsPath(roleXml);

    String before = Files.readString(rights).replace("\t", "    ");
    Files.writeString(rights, before);
    RoleRightsFile.Edit grant = new RoleRightsFile.Edit();
    grant.object = RoleRightsFile.read(roleXml).objects.getFirst().name;
    grant.right = "Update";
    grant.value = true;
    RoleRightsFile.applyEdits(roleXml, List.of(grant));

    String text = Files.readString(rights);
    assertThat(text).startsWith(before.substring(0, before.indexOf(grant.right)));
    assertThat(text).contains("#ПоЗначениям(\"Документ.Заказ\"");
    assertThat(text).contains("<restrictionTemplate>");
    RoleRightsFile.Dto after = RoleRightsFile.read(roleXml);
    RoleRightsFile.ObjectRights document = after.objects.stream()
      .filter(item -> "Document.Заказ".equals(item.name))
      .findFirst()
      .orElseThrow();
    assertThat(document.rights).extracting(right -> right.name).containsExactly("Read", "Insert", "Update");
    assertThat(document.rights.get(0).restricted).isTrue();
    assertThat(document.rights.get(2).value).isTrue();
  }

  @Test
  void newObjectGoesBeforeRestrictionTemplates() throws Exception {
    Path roleXml = copyRestrictedRole();

    RoleRightsFile.Edit grant = new RoleRightsFile.Edit();
    grant.object = "Catalog.Склады";
    grant.right = "Read";
    grant.value = true;
    RoleRightsFile.applyEdits(roleXml, List.of(grant));

    String text = Files.readString(RoleRightsFile.rightsPath(roleXml));
    assertThat(text.indexOf("Catalog.Склады")).isLessThan(text.indexOf("<restrictionTemplate>"));
    assertThat(RoleRightsFile.read(roleXml).objects).extracting(item -> item.name)
      .containsExactly("Document.Заказ", "Catalog.Организации", "Catalog.Склады");
  }

  @Test
  void readsFlagsAndObjects() throws Exception {
    Path roleXml = copyRole();
    RoleRightsFile.Dto dto = RoleRightsFile.read(roleXml);
    assertThat(dto.objects).isNotEmpty();
    assertThat(dto.objects.get(0).rights).isNotEmpty();
  }

  @Test
  void grantAndRevokeRoundTrip() throws Exception {
    Path roleXml = copyRole();
    RoleRightsFile.Dto before = RoleRightsFile.read(roleXml);
    String existingObject = before.objects.get(0).name;
    String existingRight = before.objects.get(0).rights.get(0).name;

    RoleRightsFile.Edit grant = new RoleRightsFile.Edit();
    grant.object = "Catalog._ДемоНоменклатура";
    grant.right = "Read";
    grant.value = true;
    RoleRightsFile.Edit revoke = new RoleRightsFile.Edit();
    revoke.object = existingObject;
    revoke.right = existingRight;
    revoke.value = false;
    RoleRightsFile.applyEdits(roleXml, List.of(grant, revoke));

    RoleRightsFile.Dto after = RoleRightsFile.read(roleXml);
    assertThat(after.objects)
      .anyMatch(item -> "Catalog._ДемоНоменклатура".equals(item.name)
        && item.rights.stream().anyMatch(right -> "Read".equals(right.name) && right.value));
    assertThat(after.objects.stream().filter(item -> existingObject.equals(item.name)).findFirst())
      .satisfies(found -> {
        if (found.isPresent()) {
          assertThat(found.get().rights).noneMatch(right -> existingRight.equals(right.name) && right.value);
        }
      });
  }
}
