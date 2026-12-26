package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.payments.PaymentMethod;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * An invoice that is not finished, as typed. Only its size and its shape are checked here.
 *
 * @param requestKey of the form. The invoice is saved with the same one
 * @param version of the draft that the form was filled from. Null for a new draft
 */
record InvoiceDraftRequest(
    UUID requestKey,
    Integer version,
    Long customerId,
    LocalDate invoiceDate,
    LocalDate dueDate,
    List<Item> items,
    FirstPayment firstPayment) {

  /** Far more than a sale has. Only so that one draft cannot fill the database. */
  static final int MAX_ITEMS = 200;

  /** Longer than any amount or quantity, and than the spaces around it. */
  static final int MAX_TEXT = 30;

  record Item(Long productId, String quantity, String unitPrice, String listPrice) {

    Item {
      Objects.requireNonNull(productId, "productId");
    }
  }

  record FirstPayment(String amount, PaymentMethod method) {

    FirstPayment {
      Objects.requireNonNull(method, "method");
    }
  }

  /** What only a broken client sends is MALFORMED_REQUEST, as for an invoice. */
  InvoiceDraftRequest {
    Objects.requireNonNull(requestKey, "requestKey");
    items = items == null ? List.of() : List.copyOf(items);
  }

  DraftContent check() {
    FieldErrors errors = new FieldErrors();
    if (items.size() > MAX_ITEMS) {
      errors.add("items", Optional.of("المسودة تتسع لـ %d سلعة فقط".formatted(MAX_ITEMS)));
      errors.throwIfAny();
    }
    List<DraftContent.Item> lines = new ArrayList<>();
    for (int i = 0; i < items.size(); i++) {
      Item item = items.get(i);
      String field = "items[%d].".formatted(i);
      lines.add(
          new DraftContent.Item(
              item.productId(),
              text(field + "quantity", item.quantity(), errors),
              text(field + "unitPrice", item.unitPrice(), errors),
              amount(item.listPrice())));
    }
    String paid =
        firstPayment == null ? "" : text("firstPayment.amount", firstPayment.amount(), errors);
    DraftContent content =
        new DraftContent(
            customerId,
            invoiceDate,
            dueDate,
            paid.isEmpty() ? null : new DraftContent.FirstPayment(paid, firstPayment.method()),
            lines);
    if (content.isEmpty()) {
      errors.add("items", Optional.of("اكتب شيئًا في الفاتورة قبل حفظها كمسودة"));
    }
    errors.throwIfAny();
    return content;
  }

  private static String text(String field, String typed, FieldErrors errors) {
    String text = TypedText.clean(typed);
    if (text.length() > MAX_TEXT) {
      errors.add(field, Optional.of("النص أطول من %d حرفًا".formatted(MAX_TEXT)));
    }
    return text;
  }

  /** Not typed by the user, so another text is dropped and not refused. */
  private static String amount(String price) {
    return TypedAmount.parse(price)
        .map(amount -> amount.setScale(3, RoundingMode.UNNECESSARY).toPlainString())
        .orElse(null);
  }
}
