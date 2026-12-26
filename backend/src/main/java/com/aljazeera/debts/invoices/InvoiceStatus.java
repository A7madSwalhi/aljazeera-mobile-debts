package com.aljazeera.debts.invoices;

import java.math.BigDecimal;

/**
 * Computed whenever an invoice is shown and never stored, so it always agrees with the payments.
 */
enum InvoiceStatus {
  UNPAID,
  PARTIALLY_PAID,
  PAID,
  VOIDED;

  /** Of an invoice that is not voided. */
  static InvoiceStatus of(BigDecimal total, BigDecimal remaining) {
    if (remaining.signum() == 0) {
      return PAID;
    }
    return remaining.compareTo(total) == 0 ? UNPAID : PARTIALLY_PAID;
  }
}
