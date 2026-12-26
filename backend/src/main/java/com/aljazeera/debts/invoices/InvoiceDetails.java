package com.aljazeera.debts.invoices;

import com.aljazeera.debts.payments.PaymentMethod;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One invoice with everything its page shows.
 *
 * @param paid from the payments that are not voided. Null for a voided invoice, as remaining is
 * @param discountTotal of all the pieces sold below their original price. Null without any
 * @param items empty for an opening balance (BR-25)
 * @param payments oldest first, without the voided ones. Null if the user may not see payments
 * @param voidedPayments they do not count, and stay visible (BR-05). Null as payments is
 * @param voided null for an invoice that counts
 * @param replaces the voided invoice that this one corrects, or null
 */
record InvoiceDetails(
    Long id,
    Long invoiceNo,
    InvoiceType type,
    InvoiceStatus status,
    Long customerId,
    String customerName,
    LocalDate invoiceDate,
    LocalDate dueDate,
    String notes,
    BigDecimal totalAmount,
    BigDecimal paid,
    BigDecimal remaining,
    BigDecimal discountTotal,
    List<Item> items,
    List<Receipt> payments,
    List<VoidedReceipt> voidedPayments,
    Voided voided,
    Reference replaces) {

  /**
   * @param productId for the form of a correction
   * @param category of the product now. Null if the user may not see products
   * @param listPrice the original price at the time of sale. Null for an invoice of a past date
   * @param discount for one piece (BR-20). Null if it was not sold below the original price
   */
  record Item(
      Long id,
      Long productId,
      String description,
      String category,
      int quantity,
      BigDecimal unitPrice,
      BigDecimal listPrice,
      BigDecimal discount,
      BigDecimal lineTotal) {}

  /**
   * @param amount what went to this invoice, which may be a part of the payment
   * @param remainingAfter on this invoice
   * @param first saved together with the invoice (BR-08)
   * @param replacesNo the receipt of the voided payment that this one corrects, or null
   */
  record Receipt(
      Long id,
      Long receiptNo,
      LocalDate paidAt,
      PaymentMethod method,
      BigDecimal amount,
      BigDecimal remainingAfter,
      boolean first,
      Long replacesNo) {}

  /**
   * @param amount what had gone to this invoice
   * @param replacementNo the receipt that corrected it, or null
   */
  record VoidedReceipt(
      Long id,
      Long receiptNo,
      LocalDate paidAt,
      PaymentMethod method,
      BigDecimal amount,
      String reason,
      Long replacementNo) {}

  /**
   * @param by the full name of the user
   * @param replacement null if it was voided without a correction
   */
  record Voided(Instant at, String by, String reason, Reference replacement) {}

  /** Another invoice, to open it. */
  record Reference(Long id, Long invoiceNo) {

    static Reference to(Invoice invoice) {
      return new Reference(invoice.getId(), invoice.getInvoiceNo());
    }
  }
}
