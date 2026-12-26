package com.aljazeera.debts.customers;

import java.math.BigDecimal;

/**
 * The customer of a new payment.
 *
 * @param remaining what the customer owes now, which is the most that may be paid (BR-04)
 */
record PayingCustomer(Long id, String fullName, BigDecimal remaining) {}
