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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

public final class MdObjectAddNextName {

  private static final int MAX_SUFFIX = 999_999;

  private MdObjectAddNextName() {
  }

  public static String nextFreeName(
    Path configurationXml, SchemaVersion version, MdObjectAddType type, Path cfRoot) throws IOException, JAXBException {
    Set<String> taken = mergeTakenNames(configurationXml, version, type, cfRoot);
    String prefix = ScaffoldPropertyEdit.leaf(Files.readString(configurationXml), "NamePrefix")
      .orElse("") + type.namePrefix();
    for (int n = 1; n <= MAX_SUFFIX; n++) {
      String candidate = prefix + n;
      if (!taken.contains(candidate) && !Files.isDirectory(cfRoot.resolve(type.cfSubdir()).resolve(candidate))) {
        return candidate;
      }
    }
    throw new IllegalStateException("no free name for " + type);
  }

  static Set<String> mergeTakenNames(
    Path configurationXml, SchemaVersion version, MdObjectAddType type, Path cfRoot)
    throws IOException, JAXBException {
    List<String> fromCfg = ConfigurationChildObjectLister.listNames(configurationXml, version, type.configurationXmlTag());
    Set<String> taken = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    taken.addAll(fromCfg);
    Path subdir = cfRoot.resolve(type.cfSubdir());
    if (Files.isDirectory(subdir)) {
      try (Stream<Path> stream = Files.list(subdir)) {
        stream
          .filter(Files::isRegularFile)
          .map(p -> p.getFileName().toString())
          .filter(fn -> fn.endsWith(".xml"))
          .map(MdObjectAddNextName::stripXmlExtension)
          .forEach(taken::add);
      }
    }
    return taken;
  }

  private static String stripXmlExtension(String fileName) {
    if (fileName.endsWith(".xml")) {
      return fileName.substring(0, fileName.length() - ".xml".length());
    }
    return fileName;
  }
}
