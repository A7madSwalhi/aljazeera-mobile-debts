package com.aljazeera.debts.settings;

import com.aljazeera.debts.common.TypedText;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What the shop settings may contain. Every check returns the Arabic message of the problem, or
 * empty. The page repeats them in frontend/src/settings-rules.ts.
 */
final class SettingsRules {

  /** Also a landline, unlike the phone of a customer. */
  private static final Pattern PHONE = Pattern.compile("0[0-9]{8,9}");

  private static final Pattern WHOLE_NUMBER = Pattern.compile("[0-9]{1,10}");
  private static final int MAX_SHOP_NAME = 100;
  private static final int MAX_SHOP_ADDRESS = 200;

  private SettingsRules() {}

  static Optional<String> checkShopName(String clean) {
    if (clean.isEmpty()) {
      return Optional.of("اكتب اسم المحل");
    }
    return clean.length() <= MAX_SHOP_NAME
        ? Optional.empty()
        : Optional.of("الاسم 100 حرف على الأكثر");
  }

  static Optional<String> checkShopPhone(String clean) {
    return clean.isEmpty() || PHONE.matcher(clean).matches()
        ? Optional.empty()
        : Optional.of("أدخل رقم هاتف صحيح");
  }

  static Optional<String> checkShopAddress(String clean) {
    return clean.length() <= MAX_SHOP_ADDRESS
        ? Optional.empty()
        : Optional.of("العنوان 200 حرف على الأكثر");
  }

  /** Empty if the text is not a whole number from 1 to the largest that the column holds. */
  static Optional<Integer> parseLateDays(String typed) {
    String clean = TypedText.toNumberText(typed);
    return WHOLE_NUMBER.matcher(clean).matches()
        ? Optional.of(Long.parseLong(clean))
            .filter(days -> days > 0 && days <= Integer.MAX_VALUE)
            .map(Long::intValue)
        : Optional.empty();
  }

  static Optional<String> checkLateDays(String typed) {
    return parseLateDays(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل عدد أيام صحيحًا أكبر من صفر");
  }
}
