package com.aljazeera.debts.customers;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What a customer may contain. Every check returns the Arabic message of the problem, or empty. The
 * form repeats them in frontend/src/customer-rules.ts.
 */
final class CustomerRules {

  private static final Pattern PHONE = Pattern.compile("07[789][0-9]{7}");
  private static final int MAX_FULL_NAME = 100;
  private static final int MAX_ADDRESS = 200;

  private CustomerRules() {}

  static Optional<String> checkFullName(String clean) {
    if (clean.isEmpty()) {
      return Optional.of("اكتب اسم الزبون");
    }
    return clean.length() <= MAX_FULL_NAME
        ? Optional.empty()
        : Optional.of("الاسم 100 حرف على الأكثر");
  }

  static Optional<String> checkPhone(String clean) {
    return PHONE.matcher(clean).matches()
        ? Optional.empty()
        : Optional.of("أدخل رقم هاتف من 10 أرقام يبدأ بـ 077 أو 078 أو 079");
  }

  static Optional<String> checkAddress(String clean) {
    return clean.length() <= MAX_ADDRESS
        ? Optional.empty()
        : Optional.of("العنوان 200 حرف على الأكثر");
  }
}
