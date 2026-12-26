package com.aljazeera.debts.customers;

/**
 * A customer to choose in an invoice or a payment. No more fields here: the user may be one who may
 * not see the customers and what they owe.
 */
public record CustomerChoice(Long id, String fullName, String phone) {}
