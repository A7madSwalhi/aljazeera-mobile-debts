package com.aljazeera.debts.invoices;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * An old debt from the paper notebook, as typed by the user.
 *
 * @param requestKey made by the form when it opens, and the same in every retry
 * @param amount what is still owed, as text
 * @param date the day written in the notebook
 * @param notes optional
 */
public record OpeningBalanceRequest(UUID requestKey, String amount, LocalDate date, String notes) {

  /** Only a broken client sends no key, so the answer is MALFORMED_REQUEST and not a field. */
  public OpeningBalanceRequest {
    Objects.requireNonNull(requestKey, "requestKey");
  }
}
