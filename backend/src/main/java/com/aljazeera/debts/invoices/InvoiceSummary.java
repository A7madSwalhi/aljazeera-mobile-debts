package com.aljazeera.debts.invoices;

import com.aljazeera.debts.payments.Payment;
import java.math.BigDecimal;
import java.util.Optional;

/**
 * What the user sees after the save.
 *
 * @param totalAmount computed by the server
 * @param debtAmount what the sale added to the debt: the total without the first payment. A later
 *     payment does not change it, so a repeated request has the same answer
 * @param receiptNo of the first payment, or null without one
 */
record InvoiceSummary(
    Long id, Long invoiceNo, BigDecimal totalAmount, BigDecimal debtAmount, Long receiptNo) {

  static InvoiceSummary of(Invoice invoice, Optional<Payment> firstPayment) {
    BigDecimal total = invoice.getTotalAmount();
    return new InvoiceSummary(
        invoice.getId(),
        invoice.getInvoiceNo(),
        total,
        firstPayment.map(payment -> total.subtract(payment.getAmount())).orElse(total),
        firstPayment.map(Payment::getReceiptNo).orElse(null));
  }
}
