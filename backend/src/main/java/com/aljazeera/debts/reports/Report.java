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
 * @param filters the filters in use, in words, the period first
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

  /** Of the invoices and the old debts in the period, with what is paid and remains until now. */
  record CustomerTotals(BigDecimal totalAmount, BigDecimal paid, BigDecimal remaining) {}

  /**
   * @param invoiceCount without the old debts (BR-25), which are in the amounts
   * @param lastPayment whatever the period. Null for who never paid, and for a reader who may not
   *     see payments
   * @param late by BR-21, whatever the period
   */
  record CustomerLine(
      Long id,
      String fullName,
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
      String customerName,
      List<PaidInvoice> invoices,
      PaymentMethod method,
      BigDecimal amount) {}

  record PaidInvoice(Long id, Long invoiceNo, InvoiceType type) {}
}
