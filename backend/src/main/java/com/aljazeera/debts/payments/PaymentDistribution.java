package com.aljazeera.debts.payments;

import com.aljazeera.debts.invoices.InvoiceBalance;
import com.aljazeera.debts.invoices.InvoiceType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Which invoices a payment pays, and how much of each: the oldest first, and only then the next one
 * (BR-03). Pure arithmetic, without the database or the clock.
 */
final class PaymentDistribution {

  /**
   * What may be paid. An old debt is one of them, in the place of its date (BR-25).
   *
   * @param remaining zero for an invoice that is paid already
   */
  record Open(Long id, Long invoiceNo, InvoiceType type, LocalDate date, BigDecimal remaining) {

    static Open of(InvoiceBalance balance) {
      return new Open(
          balance.getInvoiceId(),
          balance.getInvoiceNo(),
          balance.getType(),
          balance.getInvoiceDate(),
          balance.getRemaining());
    }

    /** With this much of it unpaid again. */
    Open plus(BigDecimal amount) {
      return new Open(id, invoiceNo, type, date, remaining.add(amount));
    }
  }

  /** What one invoice gets. Never zero, and never more than what remains on it (BR-04). */
  record Part(Open invoice, BigDecimal amount) {}

  private static final Comparator<Open> OLDEST_FIRST =
      Comparator.comparing(Open::date).thenComparing(Open::invoiceNo);

  private PaymentDistribution() {}

  static BigDecimal total(List<Open> invoices) {
    return invoices.stream().map(Open::remaining).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /**
   * The parts add up to the amount exactly.
   *
   * @param amount more than zero, and not more than {@link #total}
   * @param invoices in any order
   */
  static List<Part> oldestFirst(BigDecimal amount, List<Open> invoices) {
    if (amount.signum() <= 0 || amount.compareTo(total(invoices)) > 0) {
      throw new IllegalArgumentException("Not an amount that these invoices can take");
    }
    List<Part> parts = new ArrayList<>();
    BigDecimal left = amount;
    for (Open invoice : invoices.stream().sorted(OLDEST_FIRST).toList()) {
      BigDecimal part = left.min(invoice.remaining());
      if (part.signum() > 0) {
        parts.add(new Part(invoice, part));
        left = left.subtract(part);
      }
    }
    return parts;
  }
}
