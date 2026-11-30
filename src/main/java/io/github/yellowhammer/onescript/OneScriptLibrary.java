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
package io.github.yellowhammer.onescript;

import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Чтение состава текущего проекта OneScript.
 * Контроллеры Winow определяются по аннотации в каталоге приложений проекта.
 */
public final class OneScriptLibrary {
  private static final String CLASS = "class";
  private static final String MODULE = "module";
  private static final String CONTROLLER = "controller";
  private static final Pattern IDENTIFIER = Pattern.compile("[\\p{L}_][\\p{L}\\p{Nd}_]*");
  private static final Pattern CONTROLLER_ANNOTATION = Pattern.compile(
    "(?imu)^\\uFEFF?\\h*&Контроллер(?=\\h|\\(|$)");
  private static final Set<String> AUXILIARY = Set.of(
    "test", "tests", "performance_tests", "fixtures", "tasks", "features", "example", "examples");
  private static final List<String> CLASS_DIRS = List.of("Классы", "Classes");
  private static final List<String> MODULE_DIRS = List.of("Модули", "Modules");
  private static final String SRC = "src";
  private static final String PACKAGEDEF = "packagedef";
  private static final String MANIFEST = "lib.config";
  private static final int MAX_DEPTH = 6;
  private static final int IMPLICIT_MAX_DEPTH = 8;

  private final Path root;
  private final List<Path> excludedDirectories;
  private final Map<Path, Listing> listings = new LinkedHashMap<>();
  private final Map<Path, Input> inputs = new LinkedHashMap<>();
  private final Set<Member> members = new LinkedHashSet<>();
  private final Set<Path> registered = new HashSet<>();
  private final Set<Path> controllers = new HashSet<>();

  private OneScriptLibrary(Path root, List<String> excludedDirectories) {
    this.root = root.toAbsolutePath().normalize();
    this.excludedDirectories = excludedDirectories.stream()
      .filter(directory -> !directory.isBlank())
      .map(directory -> this.root.resolve(directory).normalize())
      .filter(directory -> !directory.equals(this.root) && directory.startsWith(this.root))
      .toList();
  }

  /**
   * Исходник проекта OneScript.
   *
   * @param kind класс, модуль или контроллер
   * @param name имя, под которым скрипт доступен в коде
   * @param file путь от корня проекта через {@code /}
   */
  public record Member(String kind, String name, String file) {
  }

  /**
   * Путь, от которого зависит состав, каким его застало чтение.
   *
   * @param file путь от корня проекта через {@code /}
   * @param kind {@code file}, {@code directory}, {@code other} или {@code missing}
   * @param modified время изменения в миллисекундах Unix, когда состав зависит от содержимого файла
   *     или списка каталога; {@code null}, когда важно только, есть ли путь
   */
  public record Input(String file, String kind, Long modified) {
  }

  /**
   * Состав проекта.
   *
   * @param members исходники в порядке индексации
   * @param inputs пути, от которых зависит ответ
   */
  public record Library(List<Member> members, List<Input> inputs) {
  }

  /** Подкаталоги по имени, {@code .os} и {@code lib.config} одного каталога. */
  private record Listing(Map<String, Path> subdirs, List<Path> scripts, Path manifest) {
    static final Listing EMPTY = new Listing(Map.of(), List.of(), null);
  }

  /** Библиотека по соглашению: классы из каталогов классов, модули из каталогов модулей или плоские. */
  private record ConventionalLibrary(Path root, List<Path> classes, List<Path> modules) {
  }

  /**
   * Читает классы и модули проекта.
   *
   * @param projectRoot корень проекта
   * @return классы и модули вместе с путями, от которых они зависят
   * @throws IOException если корня нет
   */
  public static Library read(Path projectRoot) throws IOException {
    return read(projectRoot, List.of());
  }

  /**
   * Читает исходники проекта с учётом каталогов тестов и задач.
   *
   * @param projectRoot корень проекта
   * @param excludedDirectories каталоги, которые не участвуют в поиске по соглашению
   * @return исходники и пути, от которых зависит состав
   * @throws IOException если корень недоступен
   */
  public static Library read(Path projectRoot, List<String> excludedDirectories) throws IOException {
    return new OneScriptLibrary(projectRoot, excludedDirectories).read();
  }

  private Library read() throws IOException {
    if (!Files.isDirectory(root)) {
      throw new IOException("Нет каталога " + root);
    }
    readControllers();
    var manifests = new LinkedHashSet<Path>();
    var conventional = new ArrayList<ConventionalLibrary>();
    walk(root, 0, false, new HashSet<>(), manifests, conventional);
    for (Path manifest : manifests) {
      readManifest(manifest);
    }
    for (ConventionalLibrary library : conventional) {
      library.classes().forEach(file -> addInferred(CLASS, file));
      library.modules().forEach(file -> addInferred(MODULE, file));
      addImplicit(library.root());
    }
    return new Library(List.copyOf(members), List.copyOf(inputs.values()));
  }

  private void readControllers() {
    Path directory = winowDirectory();
    if (directory == null || !canReadDirectory(directory) || !observe(directory, true).equals("directory")) {
      return;
    }
    var pending = new ArrayDeque<Path>();
    pending.add(directory);
    while (!pending.isEmpty()) {
      Listing listing = list(pending.removeFirst());
      pending.addAll(listing.subdirs().values());
      for (Path script : listing.scripts()) {
        observe(script, true);
        try {
          if (CONTROLLER_ANNOTATION.matcher(Files.readString(script)).find()) {
            controllers.add(script);
            add(CONTROLLER, baseName(script), script);
          }
        } catch (IOException unreadable) {
          // Один недоступный скрипт не закрывает остальные контроллеры.
        }
      }
    }
  }

  private Path winowDirectory() {
    Path config = root.resolve("autumn-properties.json");
    if (Files.isSymbolicLink(config) || !observe(config, true).equals("file")) {
      return root.resolve("app");
    }
    try (var reader = Files.newBufferedReader(config)) {
      var settings = JsonParser.parseReader(reader);
      if (!settings.isJsonObject()) {
        return null;
      }
      var winow = settings.getAsJsonObject().get("winow");
      var value = winow != null && winow.isJsonObject()
        ? winow.getAsJsonObject().get("КаталогСПриложениями") : null;
      if (value == null || value.isJsonNull()) {
        return root.resolve("app");
      }
      if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || value.getAsString().isBlank()) {
        return null;
      }
      return root.resolve(value.getAsString()).normalize();
    } catch (IOException | JsonParseException | InvalidPathException error) {
      return null;
    }
  }

  private boolean canReadDirectory(Path directory) {
    if (!directory.startsWith(root) || excludedDirectories.stream().anyMatch(directory::startsWith)) {
      return false;
    }
    if (!directory.equals(root)) {
      String first = root.relativize(directory).getName(0).toString().toLowerCase(Locale.ROOT);
      if (AUXILIARY.contains(first) || first.startsWith("tests-")) {
        return false;
      }
    }
    return isProjectPath(directory, true);
  }

  private boolean isProjectPath(Path file, boolean directory) {
    if (!file.startsWith(root)) {
      return false;
    }
    for (Path entry = file; !entry.equals(root); entry = entry.getParent()) {
      String name = entry.getFileName().toString().toLowerCase(Locale.ROOT);
      if (name.startsWith(".") || name.equals("oscript_modules") || name.equals("node_modules")
        || Files.isSymbolicLink(entry)) {
        return false;
      }
      if ((directory || !entry.equals(file)) && observe(entry.resolve(PACKAGEDEF)).equals("file")) {
        return false;
      }
    }
    return true;
  }

  private void addInferred(String kind, Path file) {
    if (!controllers.contains(file)) {
      add(kind, baseName(file), file);
    }
  }

  /**
   * Поддерево каталога с {@code lib.config} или уже найденной библиотеки по соглашению занято:
   * библиотек по соглашению в нём не ищем, но спускаемся за вложенными {@code lib.config}.
   */
  private void walk(Path directory, int depth, boolean suppressed, Set<Path> visited,
                    Set<Path> manifests, List<ConventionalLibrary> conventional) {
    if (!visited.add(directory)) {
      return;
    }
    Listing listing = list(directory);
    if (listing.manifest() != null && depth < MAX_DEPTH) {
      manifests.add(listing.manifest());
    }
    boolean childSuppressed = suppressed || listing.manifest() != null;
    boolean flatAtRoot = false;
    if (!childSuppressed) {
      Listing src = listing.subdirs().containsKey(SRC) ? list(listing.subdirs().get(SRC)) : Listing.EMPTY;
      List<Path> classes = conventionScripts(listing, src, CLASS_DIRS);
      List<Path> modules = conventionScripts(listing, src, MODULE_DIRS);
      if (!classes.isEmpty() || !modules.isEmpty()) {
        conventional.add(new ConventionalLibrary(directory, classes, modules));
        childSuppressed = true;
      } else {
        var flat = new LinkedHashSet<Path>();
        listing.scripts().stream().filter(OneScriptLibrary::canBeFlatModule).forEach(flat::add);
        src.scripts().stream().filter(OneScriptLibrary::canBeFlatModule).forEach(flat::add);
        if (!flat.isEmpty()) {
          conventional.add(new ConventionalLibrary(directory, List.of(), List.copyOf(flat)));
          // Рядом с плоским корнем лежат библиотеки, которые подключают #Использовать "<каталог>"
          childSuppressed = depth > 0;
          flatAtRoot = depth == 0;
        }
      }
    }
    if (depth >= MAX_DEPTH) {
      return;
    }
    for (var child : listing.subdirs().entrySet()) {
      boolean suppressChild = childSuppressed || (flatAtRoot && child.getKey().equals(SRC));
      walk(child.getValue(), depth + 1, suppressChild, visited, manifests, conventional);
    }
  }

  private List<Path> conventionScripts(Listing listing, Listing src, List<String> names) {
    var scripts = new LinkedHashSet<Path>();
    for (String name : names) {
      if (listing.subdirs().containsKey(name)) {
        scripts.addAll(list(listing.subdirs().get(name)).scripts());
      }
      if (src.subdirs().containsKey(name)) {
        scripts.addAll(list(src.subdirs().get(name)).scripts());
      }
    }
    return List.copyOf(scripts);
  }

  /** Манифест с ошибкой XML не даёт ни одной записи, неявные записи под ним остаются. */
  private void readManifest(Path manifest) {
    var modules = new ArrayList<String[]>();
    var classes = new ArrayList<String[]>();
    XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    try (InputStream stream = Files.newInputStream(manifest)) {
      XMLStreamReader xml = factory.createXMLStreamReader(stream);
      try {
        while (xml.hasNext()) {
          if (xml.next() != XMLStreamConstants.START_ELEMENT) {
            continue;
          }
          String name = xml.getAttributeValue(null, "name");
          String file = xml.getAttributeValue(null, "file");
          if (name == null || file == null) {
            continue;
          }
          if (xml.getLocalName().equals(MODULE)) {
            modules.add(new String[] {name, file});
          } else if (xml.getLocalName().equals(CLASS)) {
            classes.add(new String[] {name, file});
          }
        }
      } finally {
        xml.close();
      }
    } catch (IOException | XMLStreamException error) {
      modules.clear();
      classes.clear();
    }
    Path library = manifest.getParent();
    for (String[] module : modules) {
      addDeclared(MODULE, module[0], library.resolve(module[1]).normalize());
    }
    for (String[] klass : classes) {
      addDeclared(CLASS, klass[0], library.resolve(klass[1]).normalize());
    }
    addImplicit(library);
  }

  /** Строку манифеста без файла открыть нечем: в состав она не входит, но её появление меняет ответ. */
  private void addDeclared(String kind, String name, Path file) {
    if (isProjectPath(file, false) && observe(file).equals("file")) {
      add(kind, name, file);
    }
  }

  /** {@code .os} из каталогов классов и модулей под библиотекой, которых ещё нет в составе. */
  private void addImplicit(Path library) {
    var directories = new ArrayList<Path>(List.of(library));
    var depths = new ArrayList<Integer>(List.of(0));
    for (int index = 0; index < directories.size(); index++) {
      Path directory = directories.get(index);
      int depth = depths.get(index);
      Listing listing = list(directory);
      String name = directory.getFileName() == null ? "" : directory.getFileName().toString();
      String kind = CLASS_DIRS.contains(name) ? CLASS : MODULE_DIRS.contains(name) ? MODULE : null;
      if (kind != null) {
        for (Path script : listing.scripts()) {
          if (!registered.contains(script)) {
            add(kind, baseName(script), script);
          }
        }
      }
      if (depth + 1 >= IMPLICIT_MAX_DEPTH) {
        continue;
      }
      for (Path child : listing.subdirs().values()) {
        directories.add(child);
        depths.add(depth + 1);
      }
    }
  }

  private void add(String kind, String name, Path file) {
    registered.add(file);
    members.add(new Member(kind, Normalizer.normalize(name, Normalizer.Form.NFC), relative(file)));
  }

  private static boolean canBeFlatModule(Path file) {
    return IDENTIFIER.matcher(baseName(file)).matches();
  }

  private static String baseName(Path file) {
    String name = file.getFileName().toString();
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
  }

  /** Каталог читается один раз; от его списка зависит состав. */
  private Listing list(Path directory) {
    Listing known = listings.get(directory);
    if (known != null) {
      return known;
    }
    Map<String, Path> subdirs = new TreeMap<>();
    List<Path> scripts = new ArrayList<>();
    Path manifest = null;
    Listing listing;
    observe(directory, true);
    try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
      for (Path entry : entries) {
        BasicFileAttributes attributes;
        try {
          attributes = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException unreadable) {
          continue;
        }
        String name = entry.getFileName().toString();
        if (attributes.isDirectory()) {
          if (canReadDirectory(entry)) {
            subdirs.put(name, entry);
          }
        } else if (attributes.isRegularFile()) {
          String lower = name.toLowerCase(Locale.ROOT);
          if (manifest == null && lower.equals(MANIFEST)) {
            manifest = entry;
            observe(entry, true);
          } else if (lower.endsWith(".os")) {
            scripts.add(entry);
          }
        }
      }
      scripts.sort(null);
      listing = new Listing(subdirs, List.copyOf(scripts), manifest);
    } catch (IOException unreadable) {
      listing = Listing.EMPTY;
    }
    listings.put(directory, listing);
    return listing;
  }

  private String observe(Path path) {
    return observe(path, false);
  }

  private String observe(Path path, boolean content) {
    Input known = inputs.get(path);
    if (known != null) {
      return known.kind();
    }
    String kind;
    Long modified = null;
    try {
      BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
      kind = attributes.isRegularFile() ? "file" : attributes.isDirectory() ? "directory" : "other";
      if (content) {
        modified = attributes.lastModifiedTime().toMillis();
      }
    } catch (IOException error) {
      kind = "missing";
    }
    inputs.put(path, new Input(relative(path), kind, modified));
    return kind;
  }

  private String relative(Path path) {
    try {
      String relative = root.relativize(path).toString().replace(File.separatorChar, '/');
      return relative.isEmpty() ? "." : relative;
    } catch (IllegalArgumentException otherRoot) {
      return path.toString();
    }
  }
}
