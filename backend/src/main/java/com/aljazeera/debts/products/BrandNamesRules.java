package com.aljazeera.debts.products;

import com.aljazeera.debts.common.TypedText;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The names of a brand, typed in one field with a comma between them. The page repeats the checks
 * in frontend/src/brand-names.ts.
 */
final class BrandNamesRules {

  private static final int MAX_NAMES = 10;
  private static final int MAX_LENGTH = 50;
  private static final Pattern SEPARATOR = Pattern.compile("[،,؛;\\r\\n]");

  private BrandNamesRules() {}

  /** Without the empty ones, and without those that a search takes for the same. */
  static List<String> parse(String typed) {
    Map<String, String> names = new LinkedHashMap<>();
    for (String part : SEPARATOR.split(typed == null ? "" : typed)) {
      String name = TypedText.clean(part);
      if (!name.isEmpty()) {
        names.putIfAbsent(TypedText.toSearchText(name), name);
      }
    }
    return List.copyOf(names.values());
  }

  /** As they are saved and shown. The search counts on the space before each name. */
  static String join(List<String> names) {
    return String.join("، ", names);
  }

  /** The Arabic message of the problem, or empty. */
  static Optional<String> check(List<String> names) {
    if (names.size() > MAX_NAMES) {
      return Optional.of("10 أسماء على الأكثر لكل شركة");
    }
    return names.stream().allMatch(name -> name.length() <= MAX_LENGTH)
        ? Optional.empty()
        : Optional.of("كل اسم 50 حرفًا على الأكثر. افصل بين الأسماء بفاصلة");
  }
}
