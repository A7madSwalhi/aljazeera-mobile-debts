package com.aljazeera.debts.customers;

import com.aljazeera.debts.common.Warning;
import com.aljazeera.debts.invoices.OpeningBalanceRequest;
import java.time.Instant;
import java.util.Set;

/**
 * A customer as typed.
 *
 * @param address optional
 * @param confirmed the warnings that the user has seen and accepted. Null means none
 * @param openingBalance an old debt to save with a new customer, by an ADMIN only. Null means none,
 *     and an edit ignores it
 * @param updatedAt for an edit, from the values that the user saw. A new customer has none
 */
record CustomerRequest(
    String fullName,
    String phone,
    String address,
    Set<Warning> confirmed,
    OpeningBalanceRequest openingBalance,
    Instant updatedAt) {

  boolean confirms(Warning warning) {
    return confirmed != null && confirmed.contains(warning);
  }
}
