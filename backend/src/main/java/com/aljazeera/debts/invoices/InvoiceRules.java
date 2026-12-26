package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.TypedText;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What an invoice may contain. Every check returns the Arabic message of the problem, or empty. The
 * page repeats them in frontend/src/invoice-rules.ts.
 */
final class InvoiceRules {

  private static final Pattern WHOLE_NUMBER = Pattern.compile("[0-9]{1,10}");

  /** What fits in numeric(12,3). */
  private static final BigDecimal MAX_TOTAL = new BigDecimal("999999999.999");

  /** Not a rule of the shop: 26 typed as the year of a date field arrives as the year 0026. */
  private static final int FIRST_YEAR = 1900;

  /** The owner, beside BR-09: a stopped customer gets a debt only if it is from before today. */
  static final String STOPPED_CUSTOMER_TODAY =
      "هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا";

  private InvoiceRules() {}

  /** Empty if the text is not a whole number from 1 to the largest that the column holds. */
  static Optional<Integer> parseQuantity(String typed) {
    String latin = TypedText.toLatinDigits(TypedText.clean(typed));
    return WHOLE_NUMBER.matcher(latin).matches()
        ? Optional.of(Long.parseLong(latin))
            .filter(quantity -> quantity > 0 && quantity <= Integer.MAX_VALUE)
            .map(Long::intValue)
        : Optional.empty();
  }

  static Optional<String> checkQuantity(String typed) {
    return parseQuantity(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل كمية صحيحة أكبر من صفر");
  }

  static Optional<String> checkUnitPrice(String typed) {
    return TypedAmount.parsePositive(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
  }

  static Optional<String> checkTotal(BigDecimal total) {
    return total.compareTo(MAX_TOTAL) <= 0
        ? Optional.empty()
        : Optional.of("مجموع الفاتورة أكبر من 999999999.999 د.أ. راجع الكميات والأسعار");
  }

  static Optional<String> checkFirstPayment(String typed) {
    return TypedAmount.parsePositive(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل دفعة أولى صحيحة، أو اترك الحقل فارغًا");
  }

  /** BR-08: a sale that is paid in full is not a debt. */
  static Optional<String> checkFirstPayment(BigDecimal amount, BigDecimal total) {
    return amount.compareTo(total) < 0
        ? Optional.empty()
        : Optional.of("الدفعة الأولى يجب أن تكون أقل من مجموع الفاتورة");
  }

  static Optional<String> checkInvoiceDate(LocalDate date, LocalDate today) {
    return checkDate("تاريخ الفاتورة", date, today);
  }

  /**
   * BR-15, for an invoice and for an old debt.
   *
   * @param name of the date, for the message
   */
  static Optional<String> checkDate(String name, LocalDate date, LocalDate today) {
    if (date.isAfter(today)) {
      return Optional.of(name + " لا يمكن أن يكون في المستقبل");
    }
    return date.getYear() < FIRST_YEAR
        ? Optional.of("اكتب سنة التاريخ بأربعة أرقام، مثل 2026")
        : Optional.empty();
  }

  static Optional<String> checkDueDate(LocalDate dueDate, LocalDate invoiceDate) {
    return dueDate == null || !dueDate.isBefore(invoiceDate)
        ? Optional.empty()
        : Optional.of("تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة");
  }
}
