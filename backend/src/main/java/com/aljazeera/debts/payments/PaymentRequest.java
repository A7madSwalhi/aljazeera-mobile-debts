package com.aljazeera.debts.payments;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * A payment as typed by the user. The server decides which invoices it pays.
 *
 * @param requestKey made by the form when it opens, and the same in every retry
 * @param amount as text
 * @param paidAt null for today. A day before it is for an ADMIN only (BR-17)
 */
record PaymentRequest(
    UUID requestKey, Long customerId, String amount, PaymentMethod method, LocalDate paidAt) {

  /** Only a broken client leaves these out, so the answer is MALFORMED_REQUEST and not a field. */
  PaymentRequest {
    Objects.requireNonNull(requestKey, "requestKey");
    Objects.requireNonNull(method, "method");
  }
}
