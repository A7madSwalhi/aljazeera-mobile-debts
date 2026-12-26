package com.aljazeera.debts.reports;

import com.aljazeera.debts.customers.CustomerChoice;
import com.aljazeera.debts.debtors.CustomerDebts;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentMethod;
import com.aljazeera.debts.reports.Report.CollectionTotals;
import com.aljazeera.debts.reports.Report.CustomerLine;
import com.aljazeera.debts.reports.Report.CustomerTotals;
import com.aljazeera.debts.reports.Report.InvoiceLine;
import com.aljazeera.debts.reports.Report.InvoiceTotals;
import com.aljazeera.debts.reports.Report.PaidInvoice;
import com.aljazeera.debts.reports.Report.PaymentLine;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only place that computes the reports (FR-14), so that every way to show one has the same
 * numbers. Nothing is stored (BR-01), and nothing voided is counted. Stopped customers are.
 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class ReportSearch {

  /** The invoices and the old debts in the period (BR-22), with their discount (BR-20). */
  private static final String SOLD =
      """
      WITH debts AS MATERIALIZED (%s),
      sold AS (
        SELECT b.invoice_id AS id, b.invoice_no, b.type, b.invoice_date, b.customer_id,
               c.full_name, coalesce(d.discount, 0) AS discount, b.total_amount AS total,
               b.paid, b.remaining, coalesce(debts.late, false) AS late
        FROM invoice_balances b
        JOIN customers c ON c.id = b.customer_id
        LEFT JOIN debts ON debts.customer_id = b.customer_id
        LEFT JOIN (
          SELECT invoice_id, sum(quantity * (list_price - unit_price)) AS discount
          FROM invoice_items
          WHERE unit_price < list_price
          GROUP BY invoice_id) d ON d.invoice_id = b.invoice_id
        WHERE %%s AND %%s),
      """
          .formatted(CustomerDebts.SQL);

  private static final String CUSTOMERS =
      SOLD
          + """
          found AS MATERIALIZED (
            SELECT bought.*, p.last_payment
            FROM (
              SELECT customer_id AS id, full_name, late,
                     count(*) FILTER (WHERE type = 'SALE') AS invoice_count,
                     sum(total) AS total, sum(paid) AS paid, sum(remaining) AS remaining,
                     sum(discount) AS discount
              FROM sold
              GROUP BY customer_id, full_name, late) bought
            LEFT JOIN (
              SELECT customer_id, max(paid_at) AS last_payment
              FROM payments
              WHERE voided_at IS NULL
              GROUP BY customer_id) p ON p.customer_id = bought.id
            WHERE %s AND %s AND %s)
          """;

  private static final String INVOICES =
      SOLD
          + """
          found AS MATERIALIZED (SELECT * FROM sold WHERE %s AND %s)
          """;

  private static final String COLLECTION =
      """
      WITH found AS MATERIALIZED (
        SELECT p.id, p.receipt_no, p.paid_at, c.full_name, p.method, p.amount
        FROM payments p JOIN customers c ON c.id = p.customer_id
        WHERE p.voided_at IS NULL AND %s AND %s AND %s AND %s)
      """;

  /**
   * One statement, so that the totals and the lines are from one moment. A row without a line still
   * carries the totals when the page is empty.
   */
  private static final String PAGE =
      """
      SELECT totals.*, line.*
      FROM (SELECT count(*) AS lines, %s FROM found) totals
      LEFT JOIN (
        SELECT *, row_number() OVER (ORDER BY %s) AS line_no
        FROM found
        ORDER BY line_no LIMIT :limit OFFSET :offset) line ON true
      ORDER BY line.line_no
      """;

  private final JdbcClient jdbc;
  private final Clock clock;

  ReportSearch(JdbcClient jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  /**
   * Whoever has an invoice or an old debt in the period, the largest debt first.
   *
   * @param withPayments false for a reader who may not see payments
   */
  Report<CustomerTotals, CustomerLine> customers(
      ReportRequest request, Pageable page, boolean withPayments) {
    ReportFilters filters = new ReportFilters(request, LocalDate.now(clock));
    String found =
        CUSTOMERS.formatted(
            filters.period("b.invoice_date"),
            "true",
            filters.count("invoice_count"),
            filters.amount(),
            filters.status());
    return read(
        found,
        """
        coalesce(sum(total), 0) AS sum_total, coalesce(sum(paid), 0) AS sum_paid,
        coalesce(sum(remaining), 0) AS sum_remaining
        """,
        "remaining DESC, full_name, id",
        filters,
        Optional.empty(),
        page,
        (row, number) ->
            new CustomerTotals(
                row.getBigDecimal("sum_total"),
                row.getBigDecimal("sum_paid"),
                row.getBigDecimal("sum_remaining")),
        (row, number) ->
            new CustomerLine(
                row.getLong("id"),
                row.getString("full_name"),
                row.getLong("invoice_count"),
                row.getBigDecimal("total"),
                row.getBigDecimal("paid"),
                row.getBigDecimal("remaining"),
                withPayments ? row.getObject("last_payment", LocalDate.class) : null,
                row.getBoolean("late")));
  }

  /** The newest first, with the old debts in their place. */
  Report<InvoiceTotals, InvoiceLine> invoices(ReportRequest request, Pageable page) {
    ReportFilters filters = new ReportFilters(request, LocalDate.now(clock));
    Optional<CustomerChoice> customer = findCustomer(request.customerId());
    String found =
        INVOICES.formatted(
            filters.period("b.invoice_date"),
            filters.customer("b.customer_id", customer),
            filters.amount(),
            filters.status());
    return read(
        found,
        """
        count(*) FILTER (WHERE type = 'SALE') AS invoice_count,
        coalesce(sum(total), 0) AS sum_total, coalesce(sum(discount), 0) AS sum_discount,
        coalesce(sum(paid), 0) AS sum_paid, coalesce(sum(remaining), 0) AS sum_remaining
        """,
        "invoice_date DESC, invoice_no DESC",
        filters,
        customer,
        page,
        (row, number) ->
            new InvoiceTotals(
                row.getLong("invoice_count"),
                row.getBigDecimal("sum_total"),
                row.getBigDecimal("sum_discount"),
                row.getBigDecimal("sum_paid"),
                row.getBigDecimal("sum_remaining")),
        (row, number) ->
            new InvoiceLine(
                row.getLong("id"),
                row.getLong("invoice_no"),
                InvoiceType.valueOf(row.getString("type")),
                row.getObject("invoice_date", LocalDate.class),
                row.getString("full_name"),
                row.getBigDecimal("discount"),
                row.getBigDecimal("total"),
                row.getBigDecimal("paid"),
                row.getBigDecimal("remaining")));
  }

  /** The payments by their own day (BR-22), each one once, the newest first. */
  Report<CollectionTotals, PaymentLine> collection(ReportRequest request, Pageable page) {
    ReportFilters filters = new ReportFilters(request, LocalDate.now(clock));
    Optional<CustomerChoice> customer = findCustomer(request.customerId());
    String found =
        COLLECTION.formatted(
            filters.period("p.paid_at"),
            filters.customer("p.customer_id", customer),
            filters.amount("p.amount", "الدفعة"),
            filters.method("p.method"));
    Report<CollectionTotals, PaymentLine> report =
        read(
            found,
            """
            coalesce(sum(amount), 0) AS sum_amount,
            coalesce(sum(amount) FILTER (WHERE method = 'CASH'), 0) AS cash,
            coalesce(sum(amount) FILTER (WHERE method = 'CLIQ'), 0) AS cliq,
            coalesce(sum(amount) FILTER (WHERE method = 'OTHER'), 0) AS other
            """,
            "paid_at DESC, receipt_no DESC",
            filters,
            customer,
            page,
            (row, number) ->
                new CollectionTotals(
                    row.getBigDecimal("sum_amount"),
                    row.getBigDecimal("cash"),
                    row.getBigDecimal("cliq"),
                    row.getBigDecimal("other")),
            (row, number) ->
                new PaymentLine(
                    row.getLong("id"),
                    row.getLong("receipt_no"),
                    row.getObject("paid_at", LocalDate.class),
                    row.getString("full_name"),
                    List.of(),
                    PaymentMethod.valueOf(row.getString("method")),
                    row.getBigDecimal("amount")));
    return withInvoices(report);
  }

  // ---- reading

  private <T, L> Report<T, L> read(
      String found,
      String totals,
      String order,
      ReportFilters filters,
      Optional<CustomerChoice> customer,
      Pageable page,
      RowMapper<T> totalsOf,
      RowMapper<L> lineOf) {
    List<Row<T, L>> rows =
        jdbc.sql(found + PAGE.formatted(totals, order))
            .params(filters.values())
            .param("limit", page.getPageSize())
            .param("offset", page.getOffset())
            .query((row, number) ->
                new Row<>(
                    totalsOf.mapRow(row, number),
                    row.getLong("lines"),
                    row.getObject("line_no") == null ? null : lineOf.mapRow(row, number)))
            .list();
    Row<T, L> first = rows.getFirst();
    return new Report<>(
        filters.words(),
        customer.orElse(null),
        first.totals(),
        first.line() == null ? List.of() : rows.stream().map(Row::line).toList(),
        page.getPageNumber(),
        page.getPageSize(),
        first.lines());
  }

  /**
   * @param line null when the page is empty
   */
  private record Row<T, L>(T totals, long lines, L line) {}

  /** Only for the payments of the page. */
  private Report<CollectionTotals, PaymentLine> withInvoices(
      Report<CollectionTotals, PaymentLine> report) {
    if (report.items().isEmpty()) {
      return report;
    }
    Map<Long, List<PaidInvoice>> paid =
        jdbc
            .sql(
                """
                SELECT a.payment_id, i.id, i.invoice_no, i.type
                FROM payment_allocations a JOIN invoices i ON i.id = a.invoice_id
                WHERE a.payment_id IN (:ids)
                ORDER BY i.invoice_date, i.invoice_no
                """)
            .param("ids", report.items().stream().map(PaymentLine::id).toList())
            .query((row, number) ->
                Map.entry(
                    row.getLong("payment_id"),
                    new PaidInvoice(
                        row.getLong("id"),
                        row.getLong("invoice_no"),
                        InvoiceType.valueOf(row.getString("type")))))
            .list()
            .stream()
            .collect(
                Collectors.groupingBy(
                    Map.Entry::getKey,
                    Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    List<PaymentLine> lines =
        report.items().stream()
            .map(line ->
                new PaymentLine(
                    line.id(),
                    line.receiptNo(),
                    line.paidAt(),
                    line.customerName(),
                    paid.getOrDefault(line.id(), List.of()),
                    line.method(),
                    line.amount()))
            .toList();
    return new Report<>(
        report.filters(),
        report.customer(),
        report.totals(),
        lines,
        report.page(),
        report.size(),
        report.total());
  }

  /** Active or stopped. */
  private Optional<CustomerChoice> findCustomer(Long id) {
    return id == null
        ? Optional.empty()
        : jdbc.sql("SELECT id, full_name, phone FROM customers WHERE id = :id")
            .param("id", id)
            .query((row, number) ->
                new CustomerChoice(
                    row.getLong("id"), row.getString("full_name"), row.getString("phone")))
            .optional();
  }
}
