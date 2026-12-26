package com.aljazeera.debts.invoices;

import java.math.BigDecimal;

/**
 * What the user sees after the save.
 *
 * @param totalAmount computed by the server
 */
record InvoiceSummary(Long id, Long invoiceNo, BigDecimal totalAmount) {

  static InvoiceSummary of(Invoice invoice) {
    return new InvoiceSummary(invoice.getId(), invoice.getInvoiceNo(), invoice.getTotalAmount());
  }
}
