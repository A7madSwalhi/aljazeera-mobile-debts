package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.Warning;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The right amount of a wrong payment. The customer, the day, the way of paying and the choice of
 * invoices stay as they are in the wrong one, so they are not part of the request.
 *
 * @param requestKey made by the form when it opens, and the same in every retry
 * @param amount as text
 * @param reviewed the numbers that the user saw and accepted. Nothing is saved without them
 * @param confirmed the warnings that the user has seen and accepted. Null means none
 */
record PaymentCorrectionRequest(
    UUID requestKey,
    String reason,
    String amount,
    PaymentAcceptance.Reviewed reviewed,
    Set<Warning> confirmed) {

  /** Only a broken client leaves it out, so the answer is MALFORMED_REQUEST and not a field. */
  PaymentCorrectionRequest {
    Objects.requireNonNull(requestKey, "requestKey");
  }

  PaymentAcceptance acceptance() {
    return new PaymentAcceptance(reviewed, confirmed);
  }
}
