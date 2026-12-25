package com.aljazeera.debts.customers;

import com.aljazeera.debts.common.Warning;
import java.util.Set;

/**
 * A customer as typed.
 *
 * @param address optional
 * @param confirmed the warnings that the user has seen and accepted. Null means none
 */
record CustomerRequest(String fullName, String phone, String address, Set<Warning> confirmed) {

  boolean confirms(Warning warning) {
    return confirmed != null && confirmed.contains(warning);
  }
}
