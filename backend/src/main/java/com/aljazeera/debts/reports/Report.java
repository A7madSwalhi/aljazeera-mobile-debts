package com.aljazeera.debts.reports;

import com.aljazeera.debts.customers.CustomerChoice;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentMethod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * One page of a report, as in {@link com.aljazeera.debts.common.PageView}.
 *
 * @param filters the filters in use, in words, the time first
 * @param customer the one that the report is filtered by, or null
 * @param totals of the whole report and not of this page
 */
record Report<T, L>(
    List<String> filters,
    CustomerChoice customer,
    T totals,
    List<L> items,
    int page,
    int size,
    long total) {

  /** The same page with other lines, such as with what belongs to each of them. */
  <M> Report<T, M> withItems(List<M> lines) {
    return new Report<>(filters, customer, totals, lines, page, size, total);
  }

  /**
   * Of the invoices and the old debts in the period, with what is paid and remains until now.
   *
   * @param invoiceCount without the old debts (BR-25), which are in the amounts
   */
  record CustomerTotals(
      long invoiceCount, BigDecimal totalAmount, BigDecimal paid, BigDecimal remaining) {}

  /**
   * @param invoiceCount without the old debts (BR-25), which are in the amounts
   * @param lastPayment whatever the period. Null for who never paid, and for a reader who may not
   *     see payments
   * @param late by BR-21, whatever the period
   */
  record CustomerLine(
      Long id,
      String fullName,
      String phone,
      long invoiceCount,
      BigDecimal totalAmount,
      BigDecimal paid,
      BigDecimal remaining,
      LocalDate lastPayment,
      boolean late) {}

  /**
   * @param invoiceCount without the old debts (BR-25), which are in the amounts
   */
  record InvoiceTotals(
      long invoiceCount,
      BigDecimal totalAmount,
      BigDecimal discount,
      BigDecimal paid,
      BigDecimal remaining) {}

  record InvoiceLine(
      Long id,
      Long invoiceNo,
      InvoiceType type,
      LocalDate invoiceDate,
      Long customerId,
      String customerName,
      BigDecimal discount,
      BigDecimal totalAmount,
      BigDecimal paid,
      BigDecimal remaining) {}

  record CollectionTotals(BigDecimal amount, BigDecimal cash, BigDecimal cliq, BigDecimal other) {}

  /**
   * @param invoices all that the payment was divided on, the oldest first
   */
  record PaymentLine(
      Long id,
      Long receiptNo,
      LocalDate paidAt,
      Long customerId,
      String customerName,
      List<PaidInvoice> invoices,
      PaymentMethod method,
      BigDecimal amount) {}

  record PaidInvoice(Long id, Long invoiceNo, InvoiceType type) {}

  /** What remains, divided by the age of each invoice. The three ages add up to it. */
  record AgeingTotals(
      BigDecimal upTo30, BigDecimal from31To60, BigDecimal over60, BigDecimal remaining) {}

  /**
   * @param late by BR-21, which is not the same as an old debt
   */
  record AgeingLine(
      Long id,
      String fullName,
      String phone,
      BigDecimal upTo30,
      BigDecimal from31To60,
      BigDecimal over60,
      BigDecimal remaining,
      boolean late) {}

  /**
   * One invoice or old debt of a customer, with all that is behind its amounts.
   *
   * @param items empty for an old debt
   * @param payments the oldest first. Null for a reader who may not see payments
   */
  record InvoiceWithDetails(InvoiceLine invoice, List<Item> items, List<PaidPart> payments) {}

  record Item(
      Long id, String description, int quantity, BigDecimal unitPrice, BigDecimal lineTotal) {}

  /**
   * @param id of the payment
   * @param amount what went to this invoice, which may be a part of the payment
   */
  record PaidPart(
      Long id, Long receiptNo, PaymentMethod method, LocalDate paidAt, BigDecimal amount) {}
}
