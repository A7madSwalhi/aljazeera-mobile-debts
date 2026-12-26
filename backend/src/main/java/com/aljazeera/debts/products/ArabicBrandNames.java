package com.aljazeera.debts.products;

import com.aljazeera.debts.common.TypedText;
import java.util.List;
import java.util.Map;

/**
 * The Arabic names people type for a brand that is saved in English. A brand that is not here is
 * found only by its name as it was saved.
 */
final class ArabicBrandNames {

  /** The brand in small letters, and its names in any spelling that a search takes for the same. */
  private static final Map<String, List<String>> NAMES =
      Map.ofEntries(
          names("apple", "ابل ايفون"),
          names("samsung", "سامسونج جالكسي"),
          names("xiaomi", "شاومي ريدمي"),
          names("honor", "هونر"),
          names("oppo", "اوبو"),
          names("realme", "ريلمي"),
          names("tecno", "تكنو"),
          names("infinix", "انفنكس"),
          names("zain", "زين"),
          names("orange", "اورنج أورانج"),
          names("umniah", "امنية"));

  private ArabicBrandNames() {}

  /**
   * The brands, in small letters, with an Arabic name that starts with this word. Only the start,
   * or a common word such as "من" would find every product of "امنية".
   *
   * @param word one word from {@link TypedText#toSearchText}
   */
  static List<String> brandsOf(String word) {
    return NAMES.entrySet().stream()
        .filter(brand -> brand.getValue().stream().anyMatch(name -> name.startsWith(word)))
        .map(Map.Entry::getKey)
        .sorted()
        .toList();
  }

  private static Map.Entry<String, List<String>> names(String brand, String names) {
    return Map.entry(brand, List.of(TypedText.toSearchText(names).split(" ")));
  }
}
