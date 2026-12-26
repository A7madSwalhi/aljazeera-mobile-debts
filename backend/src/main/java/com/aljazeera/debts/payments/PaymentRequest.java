package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.Warning;
import com.aljazeera.debts.payments.PaymentPreview.Similar;
import com.aljazeera.debts.payments.PaymentReceipt.Allocation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A payment as typed by the user. The server decides how much of it each invoice gets.
 *
 * @param requestKey made by the form when it opens, and the same in every retry
 * @param amount as text
 * @param paidAt null for today. A day before it is for an ADMIN only (BR-17)
 * @param invoiceIds the only invoices that it may pay (BR-19), or null for all of them
 * @param reviewed the numbers that the user saw and accepted. Nothing is saved without them
 * @param confirmed the warnings that the user has seen and accepted. Null means none
 */
record PaymentRequest(
    UUID requestKey,
    Long customerId,
    String amount,
    PaymentMethod method,
    LocalDate paidAt,
    List<Long> invoiceIds,
    Reviewed reviewed,
    Set<Warning> confirmed) {

  /** Only a broken client leaves these out, so the answer is MALFORMED_REQUEST and not a field. */
  PaymentRequest {
    Objects.requireNonNull(requestKey, "requestKey");
    Objects.requireNonNull(method, "method");
    // Refuses a null inside the list too
    invoiceIds = invoiceIds == null ? null : List.copyOf(invoiceIds);
  }

  /** The user saw these very numbers, and not others that changed meanwhile. */
  boolean isReviewOf(PaymentPreview current) {
    return reviewed != null
        && current.paidAt().equals(reviewed.paidAt())
        && isSame(current.balanceBefore(), reviewed.balance())
        && (current.allocations() == null || isSame(current.allocations(), reviewed.allocations()));
  }

  /** BR-11: a confirmation is for the payment that was shown, and not for a newer one. */
  boolean confirms(Similar similar) {
    return confirmed != null
        && confirmed.contains(Warning.SIMILAR_PAYMENT)
        && reviewed != null
        && similar.receiptNo().equals(reviewed.similarReceiptNo());
  }

  private static boolean isSame(List<Allocation> current, List<Share> seen) {
    if (seen == null || seen.size() != current.size()) {
      return false;
    }
    for (int i = 0; i < seen.size(); i++) {
      Allocation allocation = current.get(i);
      if (!allocation.invoiceId().equals(seen.get(i).invoiceId())
          || !isSame(allocation.amount(), seen.get(i).amount())) {
        return false;
      }
    }
    return true;
  }

  /** Not equals(), for which 5.0 is not 5.000. */
  private static boolean isSame(BigDecimal current, BigDecimal seen) {
    return seen != null && current.compareTo(seen) == 0;
  }

  /**
   * From the {@link PaymentPreview} on the screen.
   *
   * @param allocations not needed from a user who may not see invoices
   * @param similarReceiptNo of the payment in the warning, or null without one
   */
  record Reviewed(
      LocalDate paidAt, BigDecimal balance, List<Share> allocations, Long similarReceiptNo) {

    Reviewed {
      allocations = allocations == null ? null : List.copyOf(allocations);
    }
  }

  record Share(Long invoiceId, BigDecimal amount) {}
}
