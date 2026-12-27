package com.aljazeera.debts.checks;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Compares the movements with each other once a day (#147). Balances are computed and never stored
 * (BR-01), so there is no second number to compare them with. It only reads, takes no lock that a
 * sale waits for, and repairs nothing.
 *
 * <p>The result stays in memory: after a restart it is computed again.
 */
@Service
class BookCheckService {

  /** A result that is not good is asked for again after this, and not only the next day. */
  static final Duration RETRY = Duration.ofMinutes(1);

  /** Of each difference. The rest is only counted. */
  static final int SHOWN = 10;

  private static final int TIMEOUT_SECONDS = 20;
  private static final Logger LOG = LoggerFactory.getLogger(BookCheckService.class);

  /**
   * What the constraints of the database cannot refuse, because each compares several rows. That a
   * line of an invoice is its quantity times its price is a constraint already.
   */
  enum Kind {
    /** Also of a voided invoice, which keeps its items. An old debt has none. */
    INVOICE_ITEMS(
        """
        SELECT i.id, i.invoice_no AS number, i.customer_id
        FROM invoices i
        LEFT JOIN (SELECT invoice_id, sum(line_total) AS total
                   FROM invoice_items GROUP BY invoice_id) t ON t.invoice_id = i.id
        WHERE i.type = 'SALE' AND i.total_amount IS DISTINCT FROM t.total
        """),
    /** BR-03. Also of a voided payment, which keeps its allocations. */
    PAYMENT_ALLOCATIONS(
        """
        SELECT p.id, p.receipt_no AS number, p.customer_id
        FROM payments p
        LEFT JOIN (SELECT payment_id, sum(amount) AS total
                   FROM payment_allocations GROUP BY payment_id) t ON t.payment_id = p.id
        WHERE p.amount IS DISTINCT FROM t.total
        """),
    /** BR-04 */
    INVOICE_OVERPAID(
        """
        SELECT invoice_id AS id, invoice_no AS number, customer_id
        FROM invoice_balances WHERE remaining < 0
        """),
    /** BR-06. An allocation of a voided payment is only its history. */
    PAYMENT_ON_VOIDED_INVOICE(
        """
        SELECT DISTINCT p.id, p.receipt_no AS number, p.customer_id
        FROM payments p
        JOIN payment_allocations a ON a.payment_id = p.id
        JOIN invoices i ON i.id = a.invoice_id
        WHERE p.voided_at IS NULL AND i.voided_at IS NOT NULL
        """),
    /** BR-03 */
    PAYMENT_OF_OTHER_CUSTOMER(
        """
        SELECT DISTINCT p.id, p.receipt_no AS number, p.customer_id
        FROM payments p
        JOIN payment_allocations a ON a.payment_id = p.id
        JOIN invoices i ON i.id = a.invoice_id
        WHERE i.customer_id <> p.customer_id
        """),
    /**
     * BR-01 without the allocations, against what remains of the invoices. For each customer,
     * because in the totals two mistakes may hide each other.
     */
    CUSTOMER_BALANCE(
        """
        SELECT c.id, NULL::bigint AS number, c.id AS customer_id
        FROM customers c
        LEFT JOIN (SELECT customer_id, sum(total_amount) AS total FROM invoices
                   WHERE voided_at IS NULL GROUP BY customer_id) i ON i.customer_id = c.id
        LEFT JOIN (SELECT customer_id, sum(amount) AS total FROM payments
                   WHERE voided_at IS NULL GROUP BY customer_id) p ON p.customer_id = c.id
        LEFT JOIN (SELECT customer_id, sum(remaining) AS total FROM invoice_balances
                   GROUP BY customer_id) b ON b.customer_id = c.id
        WHERE COALESCE(i.total, 0) - COALESCE(p.total, 0) <> COALESCE(b.total, 0)
        """);

    private final String sql;

    Kind(String sql) {
      this.sql = sql;
    }
  }

  /**
   * An invoice, a payment or a customer to review.
   *
   * @param number of the invoice or the receipt, null for a customer
   */
  record Found(Long id, Long number, Long customerId, String customerName) {}

  /**
   * @param count all of them
   * @param first the oldest of them
   */
  record Difference(Kind kind, long count, List<Found> first) {}

  /**
   * @param failed it could not be completed, so nothing is known about the amounts
   * @param differences empty when all the amounts agree
   */
  record Result(Instant checkedAt, boolean failed, List<Difference> differences) {

    private boolean isGood() {
      return !failed && differences.isEmpty();
    }
  }

  private record Row(Found found, long count) {}

  private final JdbcClient jdbc;
  private final TransactionTemplate reading;
  private final Clock clock;
  private Result last;

  BookCheckService(JdbcClient jdbc, PlatformTransactionManager transactionManager, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
    reading = new TransactionTemplate(transactionManager);
    reading.setReadOnly(true);
    // All the comparisons see the same moment, whatever is sold meanwhile
    reading.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    reading.setTimeout(TIMEOUT_SECONDS);
  }

  /** The check of today. Whoever asks first runs it, so that a missed one is never silent. */
  synchronized Result current() {
    if (isDue()) {
      last = run();
    }
    return last;
  }

  /** The day is compared and not the hours, because the clock may have been set back. */
  private boolean isDue() {
    if (last == null
        || !LocalDate.ofInstant(last.checkedAt(), clock.getZone()).equals(LocalDate.now(clock))) {
      return true;
    }
    return !last.isGood()
        && Duration.between(last.checkedAt(), clock.instant()).abs().compareTo(RETRY) >= 0;
  }

  private Result run() {
    try {
      List<Difference> differences =
          reading.execute(status ->
              Stream.of(Kind.values())
                  .map(this::find)
                  .filter(difference -> difference.count() > 0)
                  .toList());
      if (!differences.isEmpty()) {
        LOG.warn(
            "The daily check found differences: {}",
            differences.stream().map(found -> found.kind() + "=" + found.count()).toList());
      }
      return new Result(clock.instant(), false, differences);
    } catch (RuntimeException e) {
      LOG.error("The daily check of the amounts failed", e);
      return new Result(clock.instant(), true, List.of());
    }
  }

  private Difference find(Kind kind) {
    List<Row> rows =
        jdbc.sql(
                """
                SELECT d.id, d.number, d.customer_id, c.full_name, d.count
                FROM (SELECT f.*, count(*) OVER () AS count FROM (%s) f ORDER BY f.id LIMIT %d) d
                JOIN customers c ON c.id = d.customer_id
                ORDER BY d.id
                """
                    .formatted(kind.sql, SHOWN))
            .query((row, _) ->
                new Row(
                    new Found(
                        row.getLong("id"),
                        row.getObject("number", Long.class),
                        row.getLong("customer_id"),
                        row.getString("full_name")),
                    row.getLong("count")))
            .list();
    return new Difference(
        kind, rows.isEmpty() ? 0 : rows.getFirst().count(), rows.stream().map(Row::found).toList());
  }
}
