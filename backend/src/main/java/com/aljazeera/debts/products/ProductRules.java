package com.aljazeera.debts.products;

import com.aljazeera.debts.common.TypedAmount;
import java.util.Optional;

/**
 * What a product may contain. Every check returns the Arabic message of the problem, or empty. The
 * form repeats them in frontend/src/product-rules.ts.
 */
final class ProductRules {

  private static final int MAX_NAME = 200;
  private static final int MAX_BRAND = 50;
  private static final int MAX_BARCODE = 50;

  private ProductRules() {}

  static Optional<String> checkName(String clean) {
    if (clean.isEmpty()) {
      return Optional.of("اكتب اسم السلعة");
    }
    return clean.length() <= MAX_NAME ? Optional.empty() : Optional.of("الاسم 200 حرف على الأكثر");
  }

  static Optional<String> checkBrand(String clean) {
    return clean.length() <= MAX_BRAND
        ? Optional.empty()
        : Optional.of("اسم الشركة 50 حرفًا على الأكثر");
  }

  static Optional<String> checkBarcode(String clean) {
    return clean.length() <= MAX_BARCODE
        ? Optional.empty()
        : Optional.of("الباركود 50 حرفًا على الأكثر");
  }

  static Optional<String> checkPrice(String typed) {
    return TypedAmount.parsePositive(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
  }

  /** BR-24, only for a product in a card category. */
  static Optional<String> checkFaceValue(String typed) {
    return TypedAmount.parsePositive(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل قيمة رصيد أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
  }
}
