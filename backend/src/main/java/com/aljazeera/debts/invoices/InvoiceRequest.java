package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.Warning;
import com.aljazeera.debts.payments.PaymentMethod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * An invoice as typed by the user. It has no total: the server computes it.
 *
 * @param requestKey made by the form when it opens, and the same in every retry
 * @param invoiceDate null for the day of the save. A day before it is for an ADMIN only (BR-17)
 * @param dueDate optional
 * @param firstPayment null when the customer paid nothing
 * @param confirmed the warnings that the user has seen and accepted. Null means none
 */
record InvoiceRequest(
    UUID requestKey,
    Long customerId,
    LocalDate invoiceDate,
    LocalDate dueDate,
    List<Item> items,
    FirstPayment firstPayment,
    Set<Warning> confirmed) {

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
   * @param listPrice the original price that the user saw beside it, as text. It says only what was
   *     confirmed: the invoice keeps the price of the product itself
   */
  record Item(Long productId, String quantity, String unitPrice, String listPrice) {

    private boolean showed(BigDecimal price) {
      return TypedAmount.parse(listPrice).filter(seen -> seen.compareTo(price) == 0).isPresent();
    }
  }

  /** A yes to the difference from another price is not a yes to this one. */
  boolean confirmsPrice(int line, BigDecimal current) {
    return confirmed != null
        && confirmed.contains(Warning.PRICE_DIFFERS)
        && items.get(line).showed(current);
  }

  /**
   * What the customer paid at the sale.
   *
   * @param amount as text
   */
  record FirstPayment(String amount, PaymentMethod method) {

    /** The form always has a method, so this is MALFORMED_REQUEST too. */
    FirstPayment {
      Objects.requireNonNull(method, "method");
    }
  }
}
