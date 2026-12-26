package com.aljazeera.debts.reports;

import com.aljazeera.debts.customers.CustomerChoice;
import com.aljazeera.debts.debtors.CustomerDebts;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentMethod;
import com.aljazeera.debts.reports.Report.AgeingLine;
import com.aljazeera.debts.reports.Report.AgeingTotals;
import com.aljazeera.debts.reports.Report.CollectionTotals;
import com.aljazeera.debts.reports.Report.CustomerLine;
import com.aljazeera.debts.reports.Report.CustomerTotals;
import com.aljazeera.debts.reports.Report.InvoiceLine;
import com.aljazeera.debts.reports.Report.InvoiceTotals;
import com.aljazeera.debts.reports.Report.InvoiceWithDetails;
import com.aljazeera.debts.reports.Report.Item;
import com.aljazeera.debts.reports.Report.PaidInvoice;
import com.aljazeera.debts.reports.Report.PaidPart;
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
               c.full_name, c.phone, coalesce(d.discount, 0) AS discount, b.total_amount AS total,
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
              SELECT customer_id AS id, full_name, phone, late,
                     count(*) FILTER (WHERE type = 'SALE') AS invoice_count,
                     sum(total) AS total, sum(paid) AS paid, sum(remaining) AS remaining,
                     sum(discount) AS discount
              FROM sold
              GROUP BY customer_id, full_name, phone, late) bought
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
        SELECT p.id, p.receipt_no, p.paid_at, p.customer_id, c.full_name, p.method, p.amount
        FROM payments p JOIN customers c ON c.id = p.customer_id
        WHERE p.voided_at IS NULL AND %s AND %s AND %s AND %s)
      """;

  /**
   * The balance is that of the home page, and the ages are added up from the invoices and the old
   * debts, by their own day.
   */
  private static final String AGEING =
      """
      WITH found AS MATERIALIZED (
        SELECT c.id, c.full_name, c.phone, d.remaining, d.late,
               coalesce(sum(b.remaining) FILTER (WHERE b.age <= 30), 0) AS up_to_30,
               coalesce(sum(b.remaining) FILTER (WHERE b.age BETWEEN 31 AND 60), 0) AS from_31_to_60,
               coalesce(sum(b.remaining) FILTER (WHERE b.age > 60), 0) AS over_60
        FROM (%s) d
        JOIN customers c ON c.id = d.customer_id
        JOIN (
          SELECT customer_id, remaining, CAST(:today AS date) - invoice_date AS age
          FROM invoice_balances) b ON b.customer_id = d.customer_id
        WHERE %%s AND %%s
        GROUP BY c.id, c.full_name, c.phone, d.remaining, d.late)
      """
          .formatted(CustomerDebts.SQL);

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
        coalesce(sum(invoice_count), 0) AS sum_invoices, coalesce(sum(total), 0) AS sum_total,
        coalesce(sum(paid), 0) AS sum_paid, coalesce(sum(remaining), 0) AS sum_remaining
        """,
        "remaining DESC, full_name, id",
        filters,
        Optional.empty(),
        page,
        (row, number) ->
            new CustomerTotals(
                row.getLong("sum_invoices"),
                row.getBigDecimal("sum_total"),
                row.getBigDecimal("sum_paid"),
                row.getBigDecimal("sum_remaining")),
        (row, number) ->
            new CustomerLine(
                row.getLong("id"),
                row.getString("full_name"),
                row.getString("phone"),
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
    return readInvoices(found, filters, customer, page);
  }

  /**
   * The invoices and the old debts of one customer, active or stopped, each with its items and its
   * payments.
   *
   * @param withPayments false for a reader who may not see payments
   */
  Report<InvoiceTotals, InvoiceWithDetails> customerDetails(
      ReportRequest request, Pageable page, boolean withPayments) {
    ReportFilters filters = new ReportFilters(request, LocalDate.now(clock));
    Optional<CustomerChoice> customer = findCustomer(request.customerId());
    String found =
        INVOICES.formatted(
            filters.period("b.invoice_date"),
            filters.oneCustomer("b.customer_id", customer),
            "true",
            "true");
    Report<InvoiceTotals, InvoiceLine> report = readInvoices(found, filters, customer, page);
    List<Long> ids = report.items().stream().map(InvoiceLine::id).toList();
    Map<Long, List<Item>> items = itemsOf(ids);
    Map<Long, List<PaidPart>> payments = withPayments ? paymentsOf(ids) : Map.of();
    return report.withItems(
        report.items().stream()
            .map(invoice ->
                new InvoiceWithDetails(
                    invoice,
                    items.getOrDefault(invoice.id(), List.of()),
                    withPayments ? payments.getOrDefault(invoice.id(), List.of()) : null))
            .toList());
  }

  /** What every customer owes today by the age of the debt, the largest debt first (BR-25). */
  Report<AgeingTotals, AgeingLine> ageing(ReportRequest request, Pageable page) {
    ReportFilters filters = new ReportFilters(request, LocalDate.now(clock));
    Optional<CustomerChoice> customer = findCustomer(request.customerId());
    filters.untilToday();
    String found =
        AGEING.formatted(
            filters.customer("d.customer_id", customer),
            filters.amount("d.remaining", AmountBasis.REMAINING.words));
    return read(
        found,
        """
        coalesce(sum(up_to_30), 0) AS sum_up_to_30,
        coalesce(sum(from_31_to_60), 0) AS sum_from_31_to_60,
        coalesce(sum(over_60), 0) AS sum_over_60, coalesce(sum(remaining), 0) AS sum_remaining
        """,
        "remaining DESC, full_name, id",
        filters,
        customer,
        page,
        (row, number) ->
            new AgeingTotals(
                row.getBigDecimal("sum_up_to_30"),
                row.getBigDecimal("sum_from_31_to_60"),
                row.getBigDecimal("sum_over_60"),
                row.getBigDecimal("sum_remaining")),
        (row, number) ->
            new AgeingLine(
                row.getLong("id"),
                row.getString("full_name"),
                row.getString("phone"),
                row.getBigDecimal("up_to_30"),
                row.getBigDecimal("from_31_to_60"),
                row.getBigDecimal("over_60"),
                row.getBigDecimal("remaining"),
                row.getBoolean("late")));
  }

  private Report<InvoiceTotals, InvoiceLine> readInvoices(
      String found, ReportFilters filters, Optional<CustomerChoice> customer, Pageable page) {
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
                row.getLong("customer_id"),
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
                    row.getLong("customer_id"),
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
    Map<Long, List<PaidInvoice>> paid =
        listsOf(
            """
            SELECT a.payment_id AS owner_id, i.id, i.invoice_no, i.type
            FROM payment_allocations a JOIN invoices i ON i.id = a.invoice_id
            WHERE a.payment_id IN (:ids)
            ORDER BY i.invoice_date, i.invoice_no
            """,
            report.items().stream().map(PaymentLine::id).toList(),
            (row, number) ->
                new PaidInvoice(
                    row.getLong("id"),
                    row.getLong("invoice_no"),
                    InvoiceType.valueOf(row.getString("type"))));
    List<PaymentLine> lines =
        report.items().stream()
            .map(line ->
                new PaymentLine(
                    line.id(),
                    line.receiptNo(),
                    line.paidAt(),
                    line.customerId(),
                    line.customerName(),
                    paid.getOrDefault(line.id(), List.of()),
                    line.method(),
                    line.amount()))
            .toList();
    return report.withItems(lines);
  }

  private Map<Long, List<Item>> itemsOf(List<Long> invoices) {
    return listsOf(
        """
        SELECT invoice_id AS owner_id, id, description, quantity, unit_price, line_total
        FROM invoice_items
        WHERE invoice_id IN (:ids)
        ORDER BY id
        """,
        invoices,
        (row, number) ->
            new Item(
                row.getLong("id"),
                row.getString("description"),
                row.getInt("quantity"),
                row.getBigDecimal("unit_price"),
                row.getBigDecimal("line_total")));
  }

  /** Each payment with only the part that went to the invoice. */
  private Map<Long, List<PaidPart>> paymentsOf(List<Long> invoices) {
    return listsOf(
        """
        SELECT a.invoice_id AS owner_id, p.id, p.receipt_no, p.method, p.paid_at, a.amount
        FROM payment_allocations a JOIN payments p ON p.id = a.payment_id
        WHERE a.invoice_id IN (:ids) AND p.voided_at IS NULL
        ORDER BY p.paid_at, p.created_at, p.id
        """,
        invoices,
        (row, number) ->
            new PaidPart(
                row.getLong("id"),
                row.getLong("receipt_no"),
                PaymentMethod.valueOf(row.getString("method")),
                row.getObject("paid_at", LocalDate.class),
                row.getBigDecimal("amount")));
  }

  /**
   * What belongs to the lines of the page, in the order of the query.
   *
   * @param sql with {@code :ids}, and the line of each row as {@code owner_id}
   */
  private <V> Map<Long, List<V>> listsOf(String sql, List<Long> ids, RowMapper<V> valueOf) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    return jdbc
        .sql(sql)
        .param("ids", ids)
        .query((row, number) -> Map.entry(row.getLong("owner_id"), valueOf.mapRow(row, number)))
        .list()
        .stream()
        .collect(
            Collectors.groupingBy(
                Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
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
