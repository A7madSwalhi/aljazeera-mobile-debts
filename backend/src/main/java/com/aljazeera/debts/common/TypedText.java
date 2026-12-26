package com.aljazeera.debts.common;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Text as people type or paste it. The frontend does the same for digits in
 * frontend/src/components/digits.ts.
 */
public final class TypedText {

  /**
   * What a search takes for the same letter, each one with the letter under it in {@link
   * #SEARCH_TO}. For translate() of PostgreSQL on a saved name, then lower().
   */
  public static final String SEARCH_FROM = "٠١٢٣٤٥٦٧٨٩أإآة";

  public static final String SEARCH_TO = "0123456789اااه";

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

  /** The words of a search, to look for in a name changed the same way in the database. */
  public static String toSearchText(String text) {
    StringBuilder search = new StringBuilder(clean(text));
    for (int i = 0; i < search.length(); i++) {
      int letter = SEARCH_FROM.indexOf(search.charAt(i));
      if (letter >= 0) {
        search.setCharAt(i, SEARCH_TO.charAt(letter));
      }
    }
    return search.toString().toLowerCase(Locale.ROOT);
  }

  /** A phone or another number, whatever its digits and the spaces inside it. */
  public static String toNumberText(String text) {
    return toLatinDigits(clean(text)).replace(" ", "");
  }
}
