package com.aljazeera.debts.payments;

import com.aljazeera.debts.invoices.InvoiceType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * What the shop received, and which invoices it paid.
 *
 * @param paidAt the day of the payment. The moment of the entry is createdAt (BR-15)
 * @param customerBalance what the customer owes now, not at the moment of the payment. Null for a
 *     user who may not know it
 * @param allocations the oldest invoice first
 * @param voided null for an active payment
 * @param replaces the voided payment that this one corrects, or null
 */
record PaymentReceipt(
    Long id,
    Long receiptNo,
    Long customerId,
    String customerName,
    BigDecimal amount,
    PaymentMethod method,
    LocalDate paidAt,
    Instant createdAt,
    String createdBy,
    BigDecimal customerBalance,
    List<Allocation> allocations,
    Voided voided,
    Reference replaces) {

  record Allocation(Long invoiceId, Long invoiceNo, InvoiceType type, BigDecimal amount) {}

  /**
   * @param replacement null if it was voided without a correction
   */
  record Voided(Instant at, String by, String reason, Reference replacement) {}

  /** Another payment. */
  record Reference(Long id, Long receiptNo) {

    static Reference to(Payment payment) {
      return new Reference(payment.getId(), payment.getReceiptNo());
    }
  }
}
