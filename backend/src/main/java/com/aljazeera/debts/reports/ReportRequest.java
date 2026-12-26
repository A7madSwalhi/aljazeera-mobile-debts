package com.aljazeera.debts.reports;

import com.aljazeera.debts.common.Period;
import com.aljazeera.debts.payments.PaymentMethod;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * The filters of docs/02-requirements/reports.md as they arrive. Each report takes the ones it has
 * and leaves the others, and {@link ReportFilters} checks them.
 *
 * @param from with {@link Period#BETWEEN} only, and so is {@code to}
 * @param customerId null for everyone
 * @param count as typed: more invoices than this. Empty means any number
 * @param amount as typed: more than this. Empty means any amount
 * @param status null for every status
 * @param method null for every method
 */
record ReportRequest(
    Period period,
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
    Long customerId,
    String count,
    String amount,
    AmountBasis basis,
    ReportStatus status,
    PaymentMethod method) {

  ReportRequest {
    period = period == null ? Period.ALL : period;
    basis = basis == null ? AmountBasis.REMAINING : basis;
  }
}
