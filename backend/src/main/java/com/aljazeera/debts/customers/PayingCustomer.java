package com.aljazeera.debts.customers;

import com.aljazeera.debts.invoices.InvoiceBalance;
import com.aljazeera.debts.invoices.InvoiceType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The customer of a new payment.
 *
 * @param remaining what the customer owes now, which is the most that may be paid (BR-04)
 * @param invoices what may be chosen (BR-19), the oldest first. Null for a user who may not see
 *     invoices
 */
record PayingCustomer(Long id, String fullName, BigDecimal remaining, List<OpenInvoice> invoices) {

  /** An invoice or an old debt that is not paid yet. */
  record OpenInvoice(
      Long id, Long invoiceNo, InvoiceType type, LocalDate invoiceDate, BigDecimal remaining) {

    static OpenInvoice of(InvoiceBalance balance) {
      return new OpenInvoice(
          balance.getInvoiceId(),
          balance.getInvoiceNo(),
          balance.getType(),
          balance.getInvoiceDate(),
          balance.getRemaining());
    }
  }
}
