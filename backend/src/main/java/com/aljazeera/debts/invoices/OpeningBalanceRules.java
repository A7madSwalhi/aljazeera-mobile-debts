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

  private OpeningBalanceRules() {}

  static Optional<String> checkAmount(String typed) {
    return TypedAmount.parsePositive(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
  }

  static Optional<String> checkDate(LocalDate date, LocalDate today) {
    return date == null
        ? Optional.of("اختر تاريخ الدين")
        : InvoiceRules.checkDate("تاريخ الدين", date, today);
  }

  /** Only for a stopped customer. */
  static Optional<String> checkDateOfInactive(LocalDate date, LocalDate today) {
    return date.isBefore(today)
        ? Optional.empty()
        : Optional.of(InvoiceRules.STOPPED_CUSTOMER_TODAY);
  }

  static Optional<String> checkNotes(String clean) {
    return clean.length() <= MAX_NOTES
        ? Optional.empty()
        : Optional.of("الملاحظة 500 حرف على الأكثر");
  }
}
