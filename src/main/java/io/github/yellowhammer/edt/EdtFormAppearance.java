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

import io.github.yellowhammer.designerxml.SchemaVersion;
import io.github.yellowhammer.designerxml.cf.FormStructuredProperty;
import io.github.yellowhammer.edt.EdtObjectReader.EdtNode;
import io.github.yellowhammer.edt.EdtObjectRegions.Region;
import org.eclipse.emf.ecore.EStructuralFeature;

import javax.xml.stream.XMLStreamException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Картинки, цвета и шрифты формы в XMI-представлении EDT. */
final class EdtFormAppearance {

  private static final String CORE = "http://g5.1c.ru/v8/dt/mcore";
  private static final String XSI = "http://www.w3.org/2001/XMLSchema-instance";

  private EdtFormAppearance() {
  }

  static String kind(EStructuralFeature feature) {
    if (!CORE.equals(feature.getEType().getEPackage().getNsURI())) {
      return null;
    }
    return switch (feature.getEType().getName()) {
      case "Color" -> "color";
      case "Font" -> "font";
      case "Picture" -> "picture";
      default -> null;
    };
  }

  static List<String> variants(String kind, SchemaVersion version) {
    if ("font".equals(kind)) {
      return FormStructuredProperty.FONT_VARIANTS;
    }
    if ("picture".equals(kind)) {
      return FormStructuredProperty.PICTURE_VARIANTS;
    }
    return FormStructuredProperty.COLOR_VARIANTS.stream()
      .filter(variant -> !"palette".equals(variant) || version.compareTo(SchemaVersion.V2_21) >= 0)
      .toList();
  }

  static FormStructuredProperty read(EdtNode node) {
    String xsiType = node.attributes().getOrDefault("xsi:type", "");
    String type = xsiType.substring(xsiType.indexOf(':') + 1);
    try {
      return switch (type) {
        case "AutoColor" -> FormStructuredProperty.color("auto", null, null);
        case "ColorDef" -> colorDef(node);
        case "ColorRef" -> colorRef(node.property("color"));
        case "FontDef", "AutoFont", "FontRef" -> readFont(type, node);
        case "PictureRef" -> FormStructuredProperty.picture(node.property("picture"));
        default -> null;
      };
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static FormStructuredProperty colorDef(EdtNode node) {
    Integer red = channel(node, "red");
    Integer green = channel(node, "green");
    Integer blue = channel(node, "blue");
    if (red == null || green == null || blue == null) {
      return null;
    }
    return FormStructuredProperty.color("rgb", String.format(Locale.ROOT, "#%02X%02X%02X", red, green, blue), null);
  }

  private static FormStructuredProperty readFont(String type, EdtNode node) {
    String ref = node.property("font");
    String variant = switch (type) {
      case "FontDef" -> "absolute";
      case "AutoFont" -> "auto";
      case "FontRef" -> ref.startsWith("System.") ? "system" : ref.startsWith("Style.") ? "style" : null;
      default -> null;
    };
    if (variant == null) {
      return null;
    }
    String reference = ref.isEmpty() ? null : ref.substring(ref.indexOf('.') + 1);
    return new FormStructuredProperty(variant, null, reference, text(node, "faceName"),
      decimal(node, "height"), decimal(node, "scale"), null, flag(node, "bold"), flag(node, "italic"),
      flag(node, "underline"), flag(node, "strikeout"));
  }

  private static FormStructuredProperty colorRef(String text) {
    int separator = text.indexOf('.');
    if (separator <= 0 || separator == text.length() - 1) {
      return null;
    }
    String variant = switch (text.substring(0, separator)) {
      case "Style" -> "style";
      case "System" -> "system";
      case "Web" -> "web";
      case "PaletteColor" -> "palette";
      default -> null;
    };
    return variant == null ? null : FormStructuredProperty.color(variant, null, text.substring(separator + 1));
  }

  private static String text(EdtNode node, String name) {
    return node.list(name).stream().findFirst().map(EdtNode::value).orElse(null);
  }

  private static Integer channel(EdtNode node, String name) {
    String value = text(node, name);
    if (value == null) {
      return 0;
    }
    try {
      int channel = Integer.parseInt(value.trim());
      return channel >= 0 && channel <= 255 ? channel : null;
    } catch (NumberFormatException error) {
      return null;
    }
  }

  private static BigDecimal decimal(EdtNode node, String name) {
    String value = text(node, name);
    return value == null || value.isBlank() ? null : new BigDecimal(value.trim());
  }

  private static Boolean flag(EdtNode node, String name) {
    String value = text(node, name);
    if (value == null) {
      return null;
    }
    return switch (value.trim()) {
      case "true", "1" -> true;
      case "false", "0" -> false;
      default -> null;
    };
  }

  static FormStructuredProperty validated(FormStructuredProperty value, String kind, SchemaVersion version) {
    value.validated(kind, variants(kind, version), FormStructuredProperty.FONT_FIELDS);
    if (value.scale() != null) {
      try {
        value.scale().intValueExact();
      } catch (ArithmeticException e) {
        throw new IllegalArgumentException("Масштаб шрифта в EDT записывается целым числом.", e);
      }
    }
    if (FormStructuredProperty.paletteId(value.reference())) {
      throw new IllegalArgumentException("Для цвета палитры EDT требуется имя цвета, как в конфигурации.");
    }
    return value;
  }

  /** У PictureRef сам контейнер и вложенный узел ссылки носят одинаковое имя. */
  static Region pictureReference(String xml, Region owner, FormStructuredProperty picture) throws XMLStreamException {
    List<Region> refs = EdtObjectRegions.nested(xml, owner, "picture");
    if (picture == null || "unsupported".equals(picture.variant()) || refs.size() != 1) {
      throw new IllegalArgumentException("Свойство содержит картинку без поддерживаемой ссылки.");
    }
    Region ref = refs.getFirst();
    return new Region(xml.indexOf('>', ref.start()) + 1, xml.lastIndexOf("</", ref.end() - 1));
  }

  static String element(String xml, String name, FormStructuredProperty value, String kind, String indent, String eol) {
    List<String> children = new ArrayList<>();
    String type = switch (kind) {
      case "color" -> color(value, children);
      case "picture" -> {
        child(children, "picture", value.pictureReference());
        yield "PictureRef";
      }
      default -> font(value, children);
    };
    String openingTag = "<" + name + namespaces(xml) + " xsi:type=\"core:" + type + "\"";
    if (children.isEmpty()) {
      return openingTag + "/>";
    }
    String childIndent = indent + "  ";
    return openingTag + ">" + eol + childIndent + String.join(eol + childIndent, children)
      + eol + indent + "</" + name + ">";
  }

  private static String color(FormStructuredProperty value, List<String> children) {
    switch (value.variant()) {
      case "auto":
        return "AutoColor";
      case "rgb":
        int rgb = Integer.parseInt(value.color().substring(1), 16);
        colorChannel(children, "red", (rgb >> 16) & 255);
        colorChannel(children, "green", (rgb >> 8) & 255);
        colorChannel(children, "blue", rgb & 255);
        return "ColorDef";
      default:
        String prefix = switch (value.variant()) {
          case "style" -> "Style.";
          case "system" -> "System.";
          case "web" -> "Web.";
          case "palette" -> "PaletteColor.";
          default -> throw new IllegalArgumentException("Неизвестный вариант цвета " + value.variant());
        };
        child(children, "color", prefix + value.reference());
        return "ColorRef";
    }
  }

  private static void colorChannel(List<String> children, String name, int value) {
    if (value != 0) {
      child(children, name, value);
    }
  }

  private static String font(FormStructuredProperty value, List<String> children) {
    String type = switch (value.variant()) {
      case "absolute" -> "FontDef";
      case "auto" -> "AutoFont";
      case "style", "system" -> "FontRef";
      default -> throw new IllegalArgumentException("Неизвестный вариант шрифта " + value.variant());
    };
    if (value.reference() != null) {
      child(children, "font", ("style".equals(value.variant()) ? "Style." : "System.") + value.reference());
    }
    child(children, "faceName", value.faceName());
    if (value.height() != null) {
      BigDecimal height = value.height();
      child(children, "height", height.scale() <= 0 ? height.setScale(1).toPlainString() : height.toPlainString());
    }
    child(children, "bold", value.bold());
    child(children, "italic", value.italic());
    child(children, "underline", value.underline());
    child(children, "strikeout", value.strikeout());
    child(children, "scale", value.scale() == null ? null : value.scale().intValueExact());
    return type;
  }

  private static void child(List<String> children, String name, Object value) {
    if (value != null) {
      children.add("<" + name + ">" + EdtXmlText.escape(value.toString()) + "</" + name + ">");
    }
  }

  private static String namespaces(String xml) {
    int root = xml.indexOf("<form:Form");
    String tag = root < 0 ? "" : xml.substring(root, xml.indexOf('>', root));
    return (tag.contains("xmlns:xsi=") ? "" : " xmlns:xsi=\"" + XSI + "\"")
      + (tag.contains("xmlns:core=") ? "" : " xmlns:core=\"" + CORE + "\"");
  }
}
