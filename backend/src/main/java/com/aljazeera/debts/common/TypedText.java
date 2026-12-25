package com.aljazeera.debts.common;

import java.util.regex.Pattern;

/**
 * Text as people type or paste it. The frontend does the same for digits in
 * frontend/src/components/digits.ts.
 */
public final class TypedText {

  /** Invisible direction marks, which come with a number copied from a chat. */
  private static final Pattern BIDI_MARKS =
      Pattern.compile("[\\u061c\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]");

  /** Also control characters, which PostgreSQL may refuse. */
  private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}\\p{Cc}]+");

  private TypedText() {}

  /** One space between the words and none around them. Null becomes empty. */
  public static String clean(String text) {
    return text == null
        ? ""
        : SPACES.matcher(BIDI_MARKS.matcher(text).replaceAll("")).replaceAll(" ").strip();
  }

  /** The digits ٠-٩ become 0-9. */
  public static String toLatinDigits(String text) {
    StringBuilder latin = new StringBuilder(text);
    for (int i = 0; i < latin.length(); i++) {
      char digit = latin.charAt(i);
      if (digit >= '٠' && digit <= '٩') {
        latin.setCharAt(i, (char) (digit - '٠' + '0'));
      }
    }
    return latin.toString();
  }

  /** A phone or another number, whatever its digits and the spaces inside it. */
  public static String toNumberText(String text) {
    return toLatinDigits(clean(text)).replace(" ", "");
  }
}
