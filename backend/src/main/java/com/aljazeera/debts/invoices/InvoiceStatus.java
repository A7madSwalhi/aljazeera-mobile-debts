package com.aljazeera.debts.invoices;

import java.math.BigDecimal;

/**
 * Computed whenever an invoice is shown and never stored, so it always agrees with the payments.
 */
public enum InvoiceStatus {
  UNPAID("b.remaining = b.total_amount"),
  PARTIALLY_PAID("b.remaining > 0 AND b.remaining < b.total_amount"),
  PAID("b.remaining = 0"),
  /** The view leaves out a voided invoice, so nothing is joined to it. */
  VOIDED("b.invoice_id IS NULL");

  /**
   * The same rule as {@link #of} for a query, on {@code invoices LEFT JOIN invoice_balances b}.
   * InvoiceSearchIT compares the two.
   */
  final String condition;

  InvoiceStatus(String condition) {
    this.condition = condition;
  }

  /**
   * @param remaining from the view, or null for a voided invoice
   */
  public static InvoiceStatus of(BigDecimal total, BigDecimal remaining) {
    if (remaining == null) {
      return VOIDED;
    }
    if (remaining.signum() == 0) {
      return PAID;
    }
    return remaining.compareTo(total) == 0 ? UNPAID : PARTIALLY_PAID;
  }
}
