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

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Значение цвета, шрифта или картинки формы, общее для конфигуратора и EDT. */
public record FormStructuredProperty(
  String variant, String color, String reference, String faceName, BigDecimal height, BigDecimal scale,
  BigDecimal lineHeight, Boolean bold, Boolean italic, Boolean underline, Boolean strikeout) {

  public static final List<String> FONT_VARIANTS = List.of("absolute", "style", "system", "auto");
  public static final List<String> COLOR_VARIANTS = List.of("rgb", "style", "system", "web", "auto", "palette");
  public static final List<String> PICTURE_VARIANTS = List.of("standard", "common");
  public static final List<String> FONT_FIELDS = List.of("reference", "faceName", "height", "scale",
    "bold", "italic", "underline", "strikeout");

  private static final Pattern RGB = Pattern.compile("#[0-9a-fA-F]{6}");
  private static final Pattern REFERENCE = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_]*");
  private static final Pattern PALETTE_ID = Pattern.compile("#@(?:[0-9]+|-?[0-9]+:[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})");

  public FormStructuredProperty {
    color = rgb(color) ? color.toUpperCase(Locale.ROOT) : color;
    height = normalized(height);
    scale = normalized(scale);
    lineHeight = normalized(lineHeight);
  }

  public static FormStructuredProperty color(String variant, String color, String reference) {
    return new FormStructuredProperty(variant, color, reference, null, null, null, null, null, null, null, null);
  }

  public static FormStructuredProperty picture(String reference) {
    if (reference != null) {
      int dot = reference.indexOf('.');
      if (dot > 0 && REFERENCE.matcher(reference.substring(dot + 1)).matches()) {
        String variant = switch (reference.substring(0, dot)) {
          case "StdPicture" -> "standard";
          case "CommonPicture" -> "common";
          default -> null;
        };
        if (variant != null) {
          return new FormStructuredProperty(variant, null, reference.substring(dot + 1), null, null, null, null,
            null, null, null, null);
        }
      }
    }
    return new FormStructuredProperty("unsupported", null, null, null, null, null, null, null, null, null, null);
  }

  public String pictureReference() {
    return ("standard".equals(variant) ? "StdPicture." : "CommonPicture.") + reference;
  }

  public static boolean supportedKind(String kind) {
    return "font".equals(kind) || "color".equals(kind) || "picture".equals(kind);
  }

  private static BigDecimal normalized(BigDecimal number) {
    return number == null ? null : number.stripTrailingZeros();
  }

  public static boolean rgb(String color) {
    return color != null && RGB.matcher(color).matches();
  }

  public static boolean paletteId(String value) {
    return value != null && PALETTE_ID.matcher(value).matches();
  }

  /** Проверяет вариант и поля до того, как из них будет собран XML. */
  public FormStructuredProperty validated(String kind, List<String> variants, List<String> fields) {
    if (variant == null || !variants.contains(variant)) {
      throw new IllegalArgumentException("Вариант " + variant + " не поддерживается для свойства " + kind + ".");
    }
    if ("color".equals(kind) || "picture".equals(kind)) {
      if (faceName != null || height != null || scale != null || lineHeight != null
          || bold != null || italic != null || underline != null || strikeout != null) {
        throw new IllegalArgumentException("Поле шрифта недопустимо для свойства " + kind + ".");
      }
      if ("rgb".equals(variant)) {
        if (!rgb(color) || reference != null) {
          throw new IllegalArgumentException("Цвет RGB записывается как #RRGGBB.");
        }
        return this;
      }
      if (color != null) {
        throw new IllegalArgumentException("Цвет RGB допустим только с вариантом rgb.");
      }
    } else {
      if (color != null) {
        throw new IllegalArgumentException("Шрифт не содержит цвет.");
      }
      positive("height", height);
      positive("scale", scale);
      if (lineHeight != null) {
        if (!fields.contains("lineHeight")) {
          throw new IllegalArgumentException("Высота строки шрифта не поддерживается форматом формы.");
        }
        positive("lineHeight", lineHeight);
      }
    }
    boolean named = !"absolute".equals(variant) && !"auto".equals(variant);
    if (named && (reference == null || !(REFERENCE.matcher(reference).matches()
        || "palette".equals(variant) && paletteId(reference)))) {
      throw new IllegalArgumentException("Для варианта " + variant + " нужна ссылка на штатный ресурс.");
    }
    if (!named && reference != null) {
      throw new IllegalArgumentException("Вариант " + variant + " не принимает ссылку.");
    }
    return this;
  }

  private static void positive(String field, BigDecimal number) {
    if (number != null && (number.signum() <= 0 || number.precision() > 15 || Math.abs((long) number.scale()) > 10)) {
      throw new IllegalArgumentException("Недопустимое значение шрифта " + field + ".");
    }
  }
}
