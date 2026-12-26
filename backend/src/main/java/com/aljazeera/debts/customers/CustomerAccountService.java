package com.aljazeera.debts.customers;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.customers.CustomerAccount.Allocation;
import com.aljazeera.debts.customers.CustomerAccount.InvoiceLine;
import com.aljazeera.debts.customers.CustomerAccount.Movement;
import com.aljazeera.debts.customers.CustomerAccount.MovementType;
import com.aljazeera.debts.customers.CustomerAccount.PaymentLine;
import com.aljazeera.debts.customers.CustomerAccount.Reference;
import com.aljazeera.debts.invoices.InvoiceStatus;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentMethod;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Reads the account of one customer (UC-07). Nothing here is stored (BR-01). */
@Service
class CustomerAccountService {

  /**
   * @param statement null for the last page, where the balance of today is
   */
  record Pages(int invoices, int payments, Integer statement, int size) {}

  private static final String TOTALS =
      """
      SELECT coalesce(sum(total_amount), 0) AS invoiced, coalesce(sum(paid), 0) AS paid,
             coalesce(sum(remaining), 0) AS remaining
      FROM invoice_balances WHERE customer_id = :customer
      """;

  /**
   * The lines of the page first, and the rest only for them. What remains is not joined, because
   * the balances of all the invoices of the shop would then be computed.
   */
  private static final String INVOICES =
      """
      SELECT i.*, old.id AS old_id, old.invoice_no AS old_no, new.id AS new_id,
             new.invoice_no AS new_no,
             (SELECT b.remaining FROM invoice_balances b WHERE b.invoice_id = i.id) AS remaining,
             ARRAY(SELECT t.description FROM invoice_items t WHERE t.invoice_id = i.id
                   ORDER BY t.id) AS items,
             EXISTS (SELECT FROM invoice_items t
                     WHERE t.invoice_id = i.id AND t.unit_price < t.list_price) AS discounted
      FROM (
        SELECT * FROM invoices WHERE customer_id = :customer
        ORDER BY invoice_date DESC, created_at DESC, id DESC
        LIMIT :limit OFFSET :offset) i
      LEFT JOIN invoices old ON old.id = i.replaces_id
      LEFT JOIN invoices new ON new.replaces_id = i.id
      ORDER BY i.invoice_date DESC, i.created_at DESC, i.id DESC
      """;

  /** A first payment has the request key of its invoice, and no other payment has. */
  private static final String IS_FIRST =
      "EXISTS (SELECT FROM invoices f WHERE f.request_key = %s.request_key)";

  private static final String PAYMENTS =
      """
      SELECT p.*, old.id AS old_id, old.receipt_no AS old_no, new.id AS new_id,
             new.receipt_no AS new_no, %s AS is_first
      FROM (
        SELECT * FROM payments WHERE customer_id = :customer
        ORDER BY paid_at DESC, created_at DESC, id DESC
        LIMIT :limit OFFSET :offset) p
      LEFT JOIN payments old ON old.id = p.replaces_id
      LEFT JOIN payments new ON new.replaces_id = p.id
      ORDER BY p.paid_at DESC, p.created_at DESC, p.id DESC
      """
          .formatted(IS_FIRST.formatted("p"));

  private static final String ALLOCATIONS =
      """
      SELECT a.payment_id, a.amount, i.id, i.invoice_no, i.type
      FROM payment_allocations a JOIN invoices i ON i.id = a.invoice_id
      WHERE a.payment_id IN (:payments)
      ORDER BY i.invoice_date, i.invoice_no
      """;

  /**
   * By the day, then by the moment of the entry. An invoice and its first payment have the same
   * moment, and the invoice is the first. The balance is of all the lines until this one, also of
   * those on the pages before.
   */
  private static final String STATEMENT =
      """
      SELECT m.*, coalesce(old_invoice.id, old_payment.id) AS old_id,
             coalesce(old_invoice.invoice_no, old_payment.receipt_no) AS old_no,
             coalesce(new_invoice.id, new_payment.id) AS new_id,
             coalesce(new_invoice.invoice_no, new_payment.receipt_no) AS new_no,
             NOT m.is_invoice AND %s AS is_first
      FROM (
        SELECT l.*, sum(CASE WHEN voided_at IS NOT NULL THEN 0 WHEN is_invoice THEN amount
                             ELSE -amount END)
                 OVER (ORDER BY day, created_at, is_invoice DESC, id ROWS UNBOUNDED PRECEDING)
                 AS balance
        FROM (
          SELECT true AS is_invoice, id, invoice_no AS number, type, invoice_date AS day,
                 created_at, total_amount AS amount, voided_at, void_reason, replaces_id,
                 request_key
          FROM invoices WHERE customer_id = :customer
          UNION ALL
          SELECT false, id, receipt_no, 'PAYMENT', paid_at, created_at, amount, voided_at,
                 void_reason, replaces_id, request_key
          FROM payments WHERE customer_id = :customer) l
        ORDER BY day, created_at, is_invoice DESC, id
        LIMIT :limit OFFSET :offset) m
      LEFT JOIN invoices old_invoice ON m.is_invoice AND old_invoice.id = m.replaces_id
      LEFT JOIN invoices new_invoice ON m.is_invoice AND new_invoice.replaces_id = m.id
      LEFT JOIN payments old_payment ON NOT m.is_invoice AND old_payment.id = m.replaces_id
      LEFT JOIN payments new_payment ON NOT m.is_invoice AND new_payment.replaces_id = m.id
      ORDER BY m.day, m.created_at, m.is_invoice DESC, m.id
      """
          .formatted(IS_FIRST.formatted("m"));

  private final CustomerRepository customers;
  private final JdbcClient jdbc;

  CustomerAccountService(CustomerRepository customers, JdbcClient jdbc) {
    this.customers = customers;
    this.jdbc = jdbc;
  }

  /**
   * All from one moment, or a payment saved meanwhile would be in the statement and not in the
   * balance above it.
   */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  CustomerAccount read(Long id, CurrentUser user, Pages pages) {
    Customer customer = customers.findById(id).orElseThrow(CustomerService::notFound);
    boolean seesInvoices = user.can(Permission.INVOICES_VIEW);
    boolean seesPayments = user.can(Permission.PAYMENTS_VIEW);
    Totals totals =
        jdbc.sql(TOTALS)
            .param("customer", id)
            .query((row, number) ->
                new Totals(
                    row.getBigDecimal("remaining"),
                    row.getBigDecimal("invoiced"),
                    row.getBigDecimal("paid")))
            .single();
    long invoiceCount = count("invoices", id);
    long paymentCount = count("payments", id);
    return new CustomerAccount(
        id,
        customer.getFullName(),
        customer.getPhone(),
        customer.getAddress(),
        customer.isActive(),
        totals.remaining(),
        seesInvoices ? totals.invoiced() : null,
        seesInvoices ? totals.paid() : null,
        seesInvoices
            ? page(
                INVOICES,
                id,
                PageView.request(pages.invoices(), pages.size()),
                invoiceCount,
                CustomerAccountService::invoice)
            : null,
        seesPayments
            ? payments(id, PageView.request(pages.payments(), pages.size()), paymentCount)
            : null,
        seesInvoices && seesPayments
            ? page(
                STATEMENT,
                id,
                statementPage(pages, invoiceCount + paymentCount),
                invoiceCount + paymentCount,
                CustomerAccountService::movement)
            : null);
  }

  private record Totals(BigDecimal remaining, BigDecimal invoiced, BigDecimal paid) {}

  private static Pageable statementPage(Pages pages, long total) {
    if (pages.statement() != null) {
      return PageView.request(pages.statement(), pages.size());
    }
    int size = PageView.request(0, pages.size()).getPageSize();
    return PageView.request((int) (Math.max(total - 1, 0) / size), size);
  }

  private long count(String table, Long customerId) {
    return jdbc.sql("SELECT count(*) FROM %s WHERE customer_id = :customer".formatted(table))
        .param("customer", customerId)
        .query(Long.class)
        .single();
  }

  private <T> PageView<T> page(
      String sql, Long customerId, Pageable page, long total, RowMapper<T> mapper) {
    List<T> lines =
        jdbc.sql(sql)
            .param("customer", customerId)
            .param("limit", page.getPageSize())
            .param("offset", page.getOffset())
            .query(mapper)
            .list();
    return new PageView<>(lines, page.getPageNumber(), page.getPageSize(), total);
  }

  private PageView<PaymentLine> payments(Long customerId, Pageable page, long total) {
    PageView<PaymentLine> found =
        page(PAYMENTS, customerId, page, total, CustomerAccountService::payment);
    if (found.items().isEmpty()) {
      return found;
    }
    Map<Long, List<Allocation>> allocations =
        jdbc
            .sql(ALLOCATIONS)
            .param("payments", found.items().stream().map(PaymentLine::id).toList())
            .query((row, number) ->
                Map.entry(
                    row.getLong("payment_id"),
                    new Allocation(
                        row.getLong("id"),
                        row.getLong("invoice_no"),
                        InvoiceType.valueOf(row.getString("type")),
                        row.getBigDecimal("amount"))))
            .list()
            .stream()
            .collect(groupingBy(Map.Entry::getKey, mapping(Map.Entry::getValue, toList())));
    return new PageView<>(
        found.items().stream()
            .map(line -> withAllocations(line, allocations.getOrDefault(line.id(), List.of())))
            .toList(),
        found.page(),
        found.size(),
        total);
  }

  private static PaymentLine withAllocations(PaymentLine line, List<Allocation> allocations) {
    return new PaymentLine(
        line.id(),
        line.receiptNo(),
        line.paidAt(),
        line.method(),
        line.amount(),
        line.first(),
        allocations,
        line.voidReason(),
        line.replaces(),
        line.replacement());
  }

  private static InvoiceLine invoice(ResultSet row, int number) throws SQLException {
    BigDecimal total = row.getBigDecimal("total_amount");
    // The view leaves out a voided invoice
    BigDecimal remaining = row.getBigDecimal("remaining");
    InvoiceType type = InvoiceType.valueOf(row.getString("type"));
    return new InvoiceLine(
        row.getLong("id"),
        row.getLong("invoice_no"),
        type,
        remaining == null ? InvoiceStatus.VOIDED : InvoiceStatus.of(total, remaining),
        row.getObject("invoice_date", LocalDate.class),
        total,
        remaining,
        type == InvoiceType.OPENING_BALANCE ? row.getString("notes") : null,
        List.of((String[]) row.getArray("items").getArray()),
        row.getBoolean("discounted"),
        row.getString("void_reason"),
        reference(row, "old"),
        reference(row, "new"));
  }

  private static PaymentLine payment(ResultSet row, int number) throws SQLException {
    return new PaymentLine(
        row.getLong("id"),
        row.getLong("receipt_no"),
        row.getObject("paid_at", LocalDate.class),
        PaymentMethod.valueOf(row.getString("method")),
        row.getBigDecimal("amount"),
        row.getBoolean("is_first"),
        List.of(),
        row.getString("void_reason"),
        reference(row, "old"),
        reference(row, "new"));
  }

  private static Movement movement(ResultSet row, int number) throws SQLException {
    return new Movement(
        row.getBoolean("is_first")
            ? MovementType.FIRST_PAYMENT
            : MovementType.valueOf(row.getString("type")),
        row.getLong("id"),
        row.getLong("number"),
        row.getObject("day", LocalDate.class),
        row.getBigDecimal("amount"),
        row.getBigDecimal("balance"),
        row.getString("void_reason"),
        reference(row, "old"),
        reference(row, "new"));
  }

  private static Reference reference(ResultSet row, String side) throws SQLException {
    Long id = row.getObject(side + "_id", Long.class);
    return id == null ? null : new Reference(id, row.getLong(side + "_no"));
  }
}
