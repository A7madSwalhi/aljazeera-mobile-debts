package com.aljazeera.debts.invoices;

import com.aljazeera.debts.payments.PaymentMethod;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A draft to go on with: what was typed, beside its customer and products as they are now. A form
 * that opens it shows what has changed.
 *
 * @param customer null when none was chosen
 */
record InvoiceDraftView(
    Long id,
    UUID requestKey,
    int version,
    DraftUser createdBy,
    Instant createdAt,
    Instant updatedAt,
    DraftCustomer customer,
    LocalDate invoiceDate,
    LocalDate dueDate,
    DraftPayment firstPayment,
    List<DraftItem> items) {

  record DraftUser(Long id, String fullName) {}

  /** No more fields: the user may be one who may not see the customers. */
  record DraftCustomer(Long id, String fullName, String phone, boolean active) {}

  record DraftPayment(String amount, PaymentMethod method) {}

  /**
   * @param quantity as typed, and so is {@code unitPrice}
   * @param seenPrice the price of the product when the draft was saved, or null
   * @param listPrice its price now
   */
  record DraftItem(
      Long productId,
      String name,
      boolean active,
      String quantity,
      String unitPrice,
      BigDecimal seenPrice,
      BigDecimal listPrice) {}

  /**
   * A line of the list.
   *
   * @param customerName null when none was chosen
   * @param total null while a quantity or a price is not complete. Never a debt
   */
  record DraftLine(
      Long id,
      DraftUser createdBy,
      Instant updatedAt,
      String customerName,
      int itemCount,
      BigDecimal total) {}
}
