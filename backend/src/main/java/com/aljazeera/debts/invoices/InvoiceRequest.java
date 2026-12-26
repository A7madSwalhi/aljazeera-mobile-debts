package com.aljazeera.debts.invoices;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * An invoice as typed by the user. It has no total: the server computes it.
 *
 * @param requestKey made by the form when it opens, and the same in every retry
 * @param dueDate optional
 */
record InvoiceRequest(UUID requestKey, Long customerId, LocalDate dueDate, List<Item> items) {

  /** Only a broken client sends no key, so the answer is MALFORMED_REQUEST and not a field. */
  InvoiceRequest {
    Objects.requireNonNull(requestKey, "requestKey");
    // A null inside the list is refused the same way
    items = items == null ? List.of() : List.copyOf(items);
  }

  /**
   * One line of the invoice.
   *
   * @param quantity as text, so that 1.5 is refused and not cut to 1
   * @param unitPrice the price agreed with the customer, as text
   */
  record Item(Long productId, String quantity, String unitPrice) {}
}
