package com.aljazeera.debts.customers;

import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.invoices.InvoiceStatus;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentMethod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The account of one customer (FR-09), all of it from one moment. Voided invoices and payments stay
 * in the three lists and count in no amount (BR-05).
 *
 * @param remaining what the customer owes now (BR-01)
 * @param invoiced what was sold, with the old debts. Null if the user may not see invoices
 * @param paid null as invoiced is
 * @param invoices the latest first. Null if the user may not see invoices
 * @param payments the latest first. Null if the user may not see payments
 * @param statement the oldest first. Null if the user may not see both, because without some of the
 *     lines the balance beside the others would make no sense
 */
record CustomerAccount(
    Long id,
    String fullName,
    String phone,
    String address,
    boolean active,
    BigDecimal remaining,
    BigDecimal invoiced,
    BigDecimal paid,
    PageView<InvoiceLine> invoices,
    PageView<PaymentLine> payments,
    PageView<Movement> statement) {

  /**
   * @param remaining null for a voided invoice
   * @param notes of an old debt, which has no items. Null for a sale
   * @param items what was sold, as described at the time of sale
   * @param discounted one of the items was sold below its original price (BR-20)
   * @param voidReason null for an invoice that counts
   * @param replaces the voided invoice that this one corrects, or null
   * @param replacement the invoice that corrected this one, or null
   */
  record InvoiceLine(
      Long id,
      Long invoiceNo,
      InvoiceType type,
      InvoiceStatus status,
      LocalDate invoiceDate,
      BigDecimal totalAmount,
      BigDecimal remaining,
      String notes,
      List<String> items,
      boolean discounted,
      String voidReason,
      Reference replaces,
      Reference replacement) {}

  /**
   * @param first saved together with its invoice (BR-08)
   * @param allocations the oldest invoice first
   * @param voidReason null for a payment that counts
   */
  record PaymentLine(
      Long id,
      Long receiptNo,
      LocalDate paidAt,
      PaymentMethod method,
      BigDecimal amount,
      boolean first,
      List<Allocation> allocations,
      String voidReason,
      Reference replaces,
      Reference replacement) {}

  record Allocation(Long invoiceId, Long invoiceNo, InvoiceType type, BigDecimal amount) {}

  /**
   * One line of the statement.
   *
   * @param id of the invoice or the payment
   * @param number of the invoice or the receipt
   * @param balanceAfter unchanged by a voided line
   */
  record Movement(
      MovementType type,
      Long id,
      Long number,
      LocalDate date,
      BigDecimal amount,
      BigDecimal balanceAfter,
      String voidReason,
      Reference replaces,
      Reference replacement) {}

  /** FIRST_PAYMENT was saved together with its invoice. */
  enum MovementType {
    SALE,
    OPENING_BALANCE,
    PAYMENT,
    FIRST_PAYMENT
  }

  /** The other side of a correction, which is of the same kind. */
  record Reference(Long id, Long number) {}
}
