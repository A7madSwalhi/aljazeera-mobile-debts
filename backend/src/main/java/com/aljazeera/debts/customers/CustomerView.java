package com.aljazeera.debts.customers;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A line of the customers list.
 *
 * @param invoiceCount without voided invoices and opening balances (BR-25)
 * @param remaining what the customer owes now, computed from the invoices and payments (BR-01)
 * @param updatedAt sent back with an edit, to notice one that was saved since
 */
public record CustomerView(
    Long id,
    String fullName,
    String phone,
    String address,
    boolean active,
    long invoiceCount,
    BigDecimal remaining,
    Instant updatedAt) {}
