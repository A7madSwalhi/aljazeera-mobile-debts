package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentDistribution.Open;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * What a payment may contain. Every check returns the Arabic message of the problem, or empty. The
 * page repeats them in frontend/src/payment-rules.ts.
 */
final class PaymentRules {

  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/uuuu");

  private PaymentRules() {}

  static Optional<String> checkAmount(String typed) {
    return TypedAmount.parsePositive(typed).isPresent()
        ? Optional.empty()
        : Optional.of("أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
  }

  /** BR-04 */
  static Optional<String> checkRemaining(BigDecimal amount, BigDecimal remaining) {
    return amount.compareTo(remaining) <= 0
        ? Optional.empty()
        : Optional.of(
            "المبلغ أكبر من المتبقي على الزبون، وهو %s د.أ"
                .formatted(remaining.setScale(3, RoundingMode.UNNECESSARY).toPlainString()));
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
