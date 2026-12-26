package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.TypedAmount;
import java.time.LocalDate;
import java.util.Optional;

/**
 * What an old debt may contain. Every check returns the Arabic message of the problem, or empty.
 * The forms repeat them in frontend/src/old-debt-rules.ts.
 */
final class OpeningBalanceRules {

  private static final int MAX_NOTES = 500;

  /** Not a rule of the shop: 26 typed as the year of a date field arrives as the year 0026. */
  private static final int FIRST_YEAR = 1900;

  private OpeningBalanceRules() {}

  static Optional<String> checkAmount(String typed) {
    return TypedAmount.parsePositive(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
  }

  /** BR-15 */
  static Optional<String> checkDate(LocalDate date, LocalDate today) {
    if (date == null) {
      return Optional.of("اختر تاريخ الدين");
    }
    if (date.isAfter(today)) {
      return Optional.of("تاريخ الدين لا يمكن أن يكون في المستقبل");
    }
    return date.getYear() < FIRST_YEAR
        ? Optional.of("اكتب سنة التاريخ بأربعة أرقام، مثل 2026")
        : Optional.empty();
  }

  /**
   * The owner, beside BR-09: a stopped customer gets no new debt, but one from before today may
   * still be written.
   */
  static Optional<String> checkDateOfInactive(LocalDate date, LocalDate today) {
    return date.isBefore(today)
        ? Optional.empty()
        : Optional.of("هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا");
  }

  static Optional<String> checkNotes(String clean) {
    return clean.length() <= MAX_NOTES
        ? Optional.empty()
        : Optional.of("الملاحظة 500 حرف على الأكثر");
  }
}
