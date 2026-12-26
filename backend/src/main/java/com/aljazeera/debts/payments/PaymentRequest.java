package com.aljazeera.debts.payments;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A payment as typed by the user. The server decides how much of it each invoice gets.
 *
 * @param requestKey made by the form when it opens, and the same in every retry
 * @param amount as text
 * @param paidAt null for today. A day before it is for an ADMIN only (BR-17)
 * @param invoiceIds the only invoices that it may pay (BR-19), or null for all of them
 */
record PaymentRequest(
    UUID requestKey,
    Long customerId,
    String amount,
    PaymentMethod method,
    LocalDate paidAt,
    List<Long> invoiceIds) {

  /** Only a broken client leaves these out, so the answer is MALFORMED_REQUEST and not a field. */
  PaymentRequest {
    Objects.requireNonNull(requestKey, "requestKey");
    Objects.requireNonNull(method, "method");
    // Refuses a null inside the list too
    invoiceIds = invoiceIds == null ? null : List.copyOf(invoiceIds);
  }
}
