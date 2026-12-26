package com.aljazeera.debts.debtors;

/**
 * What each customer owes now and whether it is late. The only place of BR-21: every list, account
 * and report that says "late" reads it from here, and computes it again on every read.
 */
public final class CustomerDebts {

  /**
   * One row for each customer who owes, active or stopped, to use as {@code FROM (...) d}. It needs
   * the parameter {@code :today}, which is {@code LocalDate.now(clock)}.
   *
   * <ul>
   *   <li>{@code customer_id}
   *   <li>{@code remaining}: the balance (BR-01), always above zero
   *   <li>{@code last_payment}: the day of the last payment that is not voided, or null
   *   <li>{@code late}: more than {@code settings.late_days} days since that day, or since the
   *       oldest open invoice of a customer who never paid, or an open invoice is past its due date
   * </ul>
   */
  public static final String SQL =
      """
      SELECT owed.customer_id, owed.remaining, paid.last_payment,
             CAST(:today AS date) - coalesce(paid.last_payment, owed.oldest_open) > s.late_days
               OR coalesce(owed.first_due < CAST(:today AS date), false) AS late
      FROM (
        SELECT customer_id, sum(remaining) AS remaining,
               min(invoice_date) FILTER (WHERE remaining > 0) AS oldest_open,
               min(due_date) FILTER (WHERE remaining > 0) AS first_due
        FROM invoice_balances
        GROUP BY customer_id
        HAVING sum(remaining) > 0) owed
      LEFT JOIN (
        SELECT customer_id, max(paid_at) AS last_payment
        FROM payments
        WHERE voided_at IS NULL
        GROUP BY customer_id) paid ON paid.customer_id = owed.customer_id
      CROSS JOIN settings s
      """;

  private CustomerDebts() {}
}
