package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.invoices.Invoice;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentDistribution.Open;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

/**
 * What a payment may contain. Every check returns the Arabic message of the problem, or empty. The
 * page repeats them in frontend/src/payment-rules.ts.
 */
final class PaymentRules {

  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/uuuu");

  /** BR-11. A payment entered exactly this long ago is still a similar one. */
  static final Duration SIMILAR_WITHIN = Duration.ofMinutes(5);

  private PaymentRules() {}

  static Optional<String> checkAmount(String typed) {
    return TypedAmount.parsePositive(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
  }

  /** BR-19 */
  static Optional<String> checkChoice(List<Long> invoiceIds) {
    if (invoiceIds.isEmpty()) {
      return Optional.of("اختر فاتورة واحدة على الأقل");
    }
    return new HashSet<>(invoiceIds).size() < invoiceIds.size()
        ? Optional.of("اختيرت الفاتورة نفسها أكثر من مرة")
        : Optional.empty();
  }

  /** Why a chosen invoice of this customer cannot be paid. */
  static String notOpen(Invoice invoice) {
    boolean isOldDebt = invoice.getType() == InvoiceType.OPENING_BALANCE;
    String state =
        invoice.getVoidedAt() != null
            ? (isOldDebt ? "ملغى" : "ملغاة")
            : (isOldDebt ? "مسدد" : "مسددة");
    return "%s %d %s. راجع اختيارك"
        .formatted(nameOf(invoice.getType()), invoice.getInvoiceNo(), state);
  }

  /**
   * BR-04, and BR-19 for chosen invoices.
   *
   * @param remaining on what may be paid
   */
  static Optional<String> checkRemaining(
      BigDecimal amount, BigDecimal remaining, boolean isChosen) {
    return amount.compareTo(remaining) <= 0
        ? Optional.empty()
        : Optional.of(
            "المبلغ أكبر من المتبقي على %s، وهو %s د.أ"
                .formatted(
                    isChosen ? "الفواتير المختارة" : "الزبون",
                    remaining.setScale(3, RoundingMode.UNNECESSARY).toPlainString()));
  }

  /** BR-15 */
  static Optional<String> checkDate(LocalDate paidAt, LocalDate today) {
    return paidAt.isAfter(today)
        ? Optional.of("تاريخ الدفعة لا يمكن أن يكون في المستقبل")
        : Optional.empty();
  }

  /** BR-16 */
  static Optional<String> checkInvoiceDate(LocalDate paidAt, Open invoice) {
    return paidAt.isBefore(invoice.date())
        ? Optional.of(
            "تاريخ الدفعة قبل تاريخ %s %d، وهو %s"
                .formatted(nameOf(invoice.type()), invoice.invoiceNo(), DAY.format(invoice.date())))
        : Optional.empty();
  }

  static String nameOf(InvoiceType type) {
    return type == InvoiceType.OPENING_BALANCE ? "الدين القديم" : "الفاتورة";
  }
}
