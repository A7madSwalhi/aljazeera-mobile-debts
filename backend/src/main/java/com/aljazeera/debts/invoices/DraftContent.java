package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.payments.PaymentMethod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * What was typed in an invoice that is not finished. The amounts and quantities are the text of the
 * user, which may be incomplete or wrong. {@link InvoiceRules} checks them when it becomes an
 * invoice.
 *
 * @param customerId null when none was chosen yet
 * @param invoiceDate null for the day of the save
 * @param firstPayment null when nothing was typed
 */
record DraftContent(
    Long customerId,
    LocalDate invoiceDate,
    LocalDate dueDate,
    FirstPayment firstPayment,
    List<Item> items) {

  // Its own mapper: the settings of the API must not change what is stored
  private static final JsonMapper JSON = new JsonMapper();

  record FirstPayment(String amount, PaymentMethod method) {}

  /**
   * @param listPrice the price of the product that the user saw, to tell later that it changed.
   *     Null when it is not known
   */
  record Item(Long productId, String quantity, String unitPrice, String listPrice) {}

  boolean isEmpty() {
    return customerId == null
        && invoiceDate == null
        && dueDate == null
        && firstPayment == null
        && items.isEmpty();
  }

  /** Empty without items, or while a quantity or a price is incomplete or wrong. */
  Optional<BigDecimal> total() {
    if (items.isEmpty()) {
      return Optional.empty();
    }
    BigDecimal total = BigDecimal.ZERO;
    for (Item item : items) {
      Optional<Integer> quantity = InvoiceRules.parseQuantity(item.quantity());
      Optional<BigDecimal> price = TypedAmount.parsePositive(item.unitPrice());
      if (quantity.isEmpty() || price.isEmpty()) {
        return Optional.empty();
      }
      total = total.add(price.get().multiply(BigDecimal.valueOf(quantity.get())));
    }
    return Optional.of(total);
  }

  String toJson() {
    return JSON.writeValueAsString(this);
  }

  static DraftContent fromJson(String json) {
    return JSON.readValue(json, DraftContent.class);
  }
}
