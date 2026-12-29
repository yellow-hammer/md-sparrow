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
import io.github.yellowhammer.designerxml.reflect.JaxbReflect;

import java.io.IOException;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Представление цветов и шрифтов в XML конфигуратора. */
final class FormAppearance {

  // В XSD это тип ui:Color, но объединение простых типов JAXB отображает обычной строкой.
  private static final Set<String> COLORS = Set.of("BackColor", "BorderColor", "ButtonColor", "FooterBackColor",
    "FooterTextColor", "HiddenStateTitleBackColor", "MultipleValuesBackColor", "MultipleValuesTextColor",
    "PictureColor", "TextColor", "TitleBackColor", "TitleTextColor");
  private static final Map<String, String> NAMESPACES = Map.of(
    "style", "http://v8.1c.ru/8.1/data/ui/style",
    "sys", "http://v8.1c.ru/8.1/data/ui/fonts/system",
    "win", "http://v8.1c.ru/8.1/data/ui/colors/windows",
    "web", "http://v8.1c.ru/8.1/data/ui/colors/web",
    "pal", "http://v8.1c.ru/8.1/data/ui/colors/palette",
    "xr", "http://v8.1c.ru/8.3/xcf/readable");

  private FormAppearance() {
  }

  static String kind(String name, Class<?> type) {
    if ("Font".equals(type.getSimpleName()) && type.getPackageName().endsWith(".v8_1_data_ui")) {
      return "font";
    }
    if ("Picture".equals(type.getSimpleName()) && type.getPackageName().endsWith(".v8_3_xcf_readable")) {
      return "picture";
    }
    return String.class.equals(type) && COLORS.contains(name) ? "color" : null;
  }

  static List<String> fields(SchemaVersion version) {
    List<String> fields = new ArrayList<>(FormStructuredProperty.FONT_FIELDS);
    if (version.compareTo(SchemaVersion.V2_21) >= 0) {
      fields.add("lineHeight");
    }
    return fields;
  }

  static List<String> colorVariants(SchemaVersion version) {
    return FormStructuredProperty.COLOR_VARIANTS.stream()
      .filter(variant -> !"palette".equals(variant) || version.compareTo(SchemaVersion.V2_21) >= 0)
      .toList();
  }

  static FormStructuredProperty read(String kind, Object value) {
    if (value == null || kind == null) {
      return null;
    }
    return switch (kind) {
      case "color" -> readColor((String) value);
      case "picture" -> FormStructuredProperty.picture(JaxbReflect.getStringOptional(value, "getRef"));
      default -> readFont(value);
    };
  }

  static FormStructuredProperty readColor(String text) {
    if (FormStructuredProperty.rgb(text)) {
      return FormStructuredProperty.color("rgb", text.toUpperCase(java.util.Locale.ROOT), null);
    }
    if ("auto".equals(text)) {
      return FormStructuredProperty.color("auto", null, null);
    }
    if (FormStructuredProperty.paletteId(text)) {
      return FormStructuredProperty.color("palette", null, text);
    }
    int separator = text.indexOf(':');
    if (separator <= 0 || separator == text.length() - 1) {
      return null;
    }
    String variant = switch (text.substring(0, separator)) {
      case "style" -> "style";
      case "web" -> "web";
      case "win" -> "system";
      case "pal" -> "palette";
      default -> null;
    };
    return variant == null ? null : FormStructuredProperty.color(variant, null, text.substring(separator + 1));
  }

  private static FormStructuredProperty readFont(Object font) {
    String ref = JaxbReflect.getStringOptional(font, "getRef");
    Enum<?> kind = (Enum<?>) JaxbReflect.getOptional(font, "getKind");
    String variant = switch (kind == null ? "" : FormEnumText.of(kind)) {
      case "Absolute" -> "absolute";
      case "AutoFont" -> "auto";
      case "StyleItem" -> "style";
      case "WindowsFont" -> "system";
      default -> ref == null ? "absolute" : ref.startsWith("sys:") ? "system" : "style";
    };
    String reference = ref == null ? null : ref.substring(ref.indexOf(':') + 1);
    return new FormStructuredProperty(variant, null, reference, JaxbReflect.getStringOptional(font, "getFaceName"),
      (BigDecimal) JaxbReflect.getOptional(font, "getHeight"), (BigDecimal) JaxbReflect.getOptional(font, "getScale"),
      (BigDecimal) JaxbReflect.getOptional(font, "getLineHeight"), fontFlag(font, "bold"), fontFlag(font, "italic"),
      fontFlag(font, "underline"), fontFlag(font, "strikeout"));
  }

  /** Геттер JAXB подставляет false и не отличает явный сброс от наследования настройки. */
  private static Boolean fontFlag(Object font, String name) {
    try {
      Field field = font.getClass().getDeclaredField(name);
      field.setAccessible(true);
      return (Boolean) field.get(font);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Не удалось прочитать признак шрифта " + name, e);
    }
  }

  static FormStructuredProperty withDesignerDefaults(FormStructuredProperty value) {
    if (!"absolute".equals(value.variant())) {
      return value;
    }
    return new FormStructuredProperty(value.variant(), null, null, value.faceName(), value.height(),
      value.scale() == null ? BigDecimal.valueOf(100) : value.scale(), value.lineHeight(),
      Boolean.TRUE.equals(value.bold()), Boolean.TRUE.equals(value.italic()),
      Boolean.TRUE.equals(value.underline()), Boolean.TRUE.equals(value.strikeout()));
  }

  static String element(String xml, String tag, String kind, FormStructuredProperty value) {
    if ("picture".equals(kind)) {
      return "<" + tag + namespace(xml, "xr:Ref") + "><xr:Ref>" + value.pictureReference()
        + "</xr:Ref><xr:LoadTransparent>false</xr:LoadTransparent></" + tag + ">";
    }
    if ("color".equals(kind)) {
      String text = switch (value.variant()) {
        case "rgb" -> value.color();
        case "auto" -> "auto";
        case "style" -> "style:" + value.reference();
        case "system" -> "win:" + value.reference();
        case "web" -> "web:" + value.reference();
        case "palette" -> FormStructuredProperty.paletteId(value.reference()) ? value.reference() : "pal:" + value.reference();
        default -> throw new IllegalArgumentException("Неизвестный вариант цвета " + value.variant());
      };
      return "<" + tag + namespace(xml, text) + ">" + text + "</" + tag + ">";
    }
    value = withDesignerDefaults(value);
    String fontKind = switch (value.variant()) {
      case "absolute" -> "Absolute";
      case "auto" -> "AutoFont";
      case "style" -> "StyleItem";
      case "system" -> "WindowsFont";
      default -> throw new IllegalArgumentException("Неизвестный вариант шрифта " + value.variant());
    };
    StringBuilder out = new StringBuilder("<" + tag);
    if (value.reference() != null) {
      String ref = ("system".equals(value.variant()) ? "sys:" : "style:") + value.reference();
      out.append(namespace(xml, ref));
      attribute(out, "ref", ref);
    }
    attribute(out, "faceName", value.faceName());
    attribute(out, "height", value.height());
    attribute(out, "bold", value.bold());
    attribute(out, "italic", value.italic());
    attribute(out, "underline", value.underline());
    attribute(out, "strikeout", value.strikeout());
    attribute(out, "kind", fontKind);
    attribute(out, "scale", value.scale());
    attribute(out, "lineHeight", value.lineHeight());
    return out.append("/>").toString();
  }

  static XmlGranularPatch.Replacement replacePictureReference(String xml, int start, FormStructuredProperty value)
    throws IOException {
    XmlTextRegions.Element ref = pictureReference(xml, start);
    return new XmlGranularPatch.Replacement(ref.openEnd, ref.closeStart, value.pictureReference());
  }

  static XmlTextRegions.Element pictureReference(String xml, int start) throws IOException {
    XmlTextRegions.Element picture = XmlTextRegions.parse(xml);
    while (picture != null && picture.start < start) {
      picture = picture.children.stream().filter(child -> child.start <= start && start < child.end)
        .findFirst().orElse(null);
    }
    XmlTextRegions.Element ref = picture == null ? null : picture.child("Ref");
    if (ref == null || !NAMESPACES.get("xr").equals(ref.namespace)
        || "unsupported".equals(FormStructuredProperty.picture(ref.value()).variant())) {
      throw new IllegalArgumentException("Свойство содержит картинку без поддерживаемой ссылки.");
    }
    return ref;
  }

  static String namespace(String xml, String reference) {
    int separator = reference.indexOf(':');
    if (separator < 0 || reference.startsWith("#")) {
      return "";
    }
    String prefix = reference.substring(0, separator);
    int root = xml.indexOf("<Form");
    String openingTag = root < 0 ? "" : xml.substring(root, xml.indexOf('>', root));
    return openingTag.contains("xmlns:" + prefix + "=") ? ""
      : " xmlns:" + prefix + "=\"" + NAMESPACES.get(prefix) + "\"";
  }

  private static void attribute(StringBuilder out, String name, Object value) {
    if (value != null) {
      String text = value instanceof BigDecimal decimal ? decimal.toPlainString() : value.toString();
      out.append(' ').append(name).append("=\"").append(ScaffoldPropertyEdit.escape(text).replace("\"", "&quot;"))
        .append('"');
    }
  }
}
