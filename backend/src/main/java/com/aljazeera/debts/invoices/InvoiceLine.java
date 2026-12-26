package com.aljazeera.debts.invoices;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One line of the list of invoices: a sale or an old debt, voided or not.
 *
 * @param paid computed, and null for a voided invoice, as {@code remaining} is
 * @param replacementNo the number of the invoice that corrected this voided one, or null
 */
record InvoiceLine(
    Long id,
    Long invoiceNo,
    InvoiceType type,
    InvoiceStatus status,
    Long customerId,
    String customerName,
    LocalDate invoiceDate,
    BigDecimal totalAmount,
    BigDecimal paid,
    BigDecimal remaining,
    Long replacementNo) {}
