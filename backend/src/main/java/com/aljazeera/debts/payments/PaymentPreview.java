package com.aljazeera.debts.payments;

import com.aljazeera.debts.payments.PaymentReceipt.Allocation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * What a payment would do if it were saved now. Nothing is saved, so the save checks it again.
 *
 * @param paidAt the day that it would be saved with
 * @param balanceBefore what the customer owes now, also on invoices that were not chosen
 * @param allocations the oldest invoice first. Null for a user who may not see invoices
 * @param similarPayment what BR-11 asks about, or null
 */
record PaymentPreview(
    String customerName,
    BigDecimal amount,
    LocalDate paidAt,
    BigDecimal balanceBefore,
    BigDecimal balanceAfter,
    List<Allocation> allocations,
    Similar similarPayment) {

  /**
   * The latest one with the same amount from the same customer. Who recorded it is not told.
   *
   * @param minutesAgo whole minutes since its entry
   */
  record Similar(Long receiptNo, long minutesAgo) {}
}
