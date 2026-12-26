package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.Warning;
import com.aljazeera.debts.payments.PaymentPreview.Similar;
import com.aljazeera.debts.payments.PaymentReceipt.Allocation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * What the user accepted before saving a payment or its correction.
 *
 * @param reviewed null if nothing was reviewed
 * @param confirmed the accepted warnings. Null means none
 */
record PaymentAcceptance(Reviewed reviewed, Set<Warning> confirmed) {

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
