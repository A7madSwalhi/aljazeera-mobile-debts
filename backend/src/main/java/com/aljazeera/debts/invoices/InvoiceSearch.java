package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.TypedText;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * All the invoices and the old debts, voided or not (FR-22). What was paid and what remains come
 * from the view, and nothing is stored (BR-01).
 */
@Service
class InvoiceSearch {

  /**
   * One statement, so that the number of the lines and the lines are from one moment. The view is
   * read again only for the lines of the page, and a row without a line still carries the number.
   */
  private static final String SEARCH =
      """
      WITH found AS MATERIALIZED (
        SELECT i.id, i.invoice_no, i.invoice_date, %s AS place
        FROM invoices i
        JOIN customers c ON c.id = i.customer_id
        LEFT JOIN invoice_balances b ON b.invoice_id = i.id
        WHERE %s),
      page AS MATERIALIZED (
        SELECT id, row_number() OVER (ORDER BY place, invoice_date DESC, invoice_no DESC) AS line_no
        FROM found
        ORDER BY line_no LIMIT :limit OFFSET :offset)
      SELECT totals.total, line.*
      FROM (SELECT count(*) AS total FROM found) totals
      LEFT JOIN (
        SELECT page.line_no, i.id, i.invoice_no, i.type, i.customer_id, c.full_name,
               i.invoice_date, i.total_amount, b.paid, b.remaining
        FROM page
        JOIN invoices i ON i.id = page.id
        JOIN customers c ON c.id = i.customer_id
        LEFT JOIN LATERAL (
          SELECT paid, remaining FROM invoice_balances WHERE invoice_id = page.id) b ON true
      ) line ON true
      ORDER BY line.line_no
      """;

  private static final Pattern DIGITS = Pattern.compile("[0-9]+");

  /** Every phone begins with 077, 078 or 079, so fewer digits would find almost everyone. */
  private static final int PHONE_DIGITS = 4;

  private final JdbcClient jdbc;

  InvoiceSearch(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * @param q as typed: a name, an invoice number, a phone or an amount. Empty means everything
   * @param from the first day, or null. Both ends are in the period
   * @param status null for all
   * @param withPhones false for a reader who may not see customers: a match would tell the phone
   */
  record Filter(String q, LocalDate from, LocalDate to, InvoiceStatus status, boolean withPhones) {}

  /** The newest first, after the invoice that has the typed number and those of the amount. */
  @Transactional(readOnly = true)
  PageView<InvoiceLine> search(Filter filter, Pageable page) {
    checkPeriod(filter);
    List<String> conditions = new ArrayList<>(List.of("true"));
    Map<String, Object> values = new HashMap<>();
    if (filter.from() != null) {
      conditions.add("i.invoice_date >= :from");
      values.put("from", filter.from());
    }
    if (filter.to() != null) {
      conditions.add("i.invoice_date <= :to");
      values.put("to", filter.to());
    }
    if (filter.status() != null) {
      conditions.add(filter.status().condition);
    }
    String place = "0";
    String name = TypedText.toSearchText(filter.q());
    if (!name.isEmpty()) {
      Words words = words(name, filter, values);
      conditions.add("(" + String.join(" OR ", words.matches()) + ")");
      place = words.place();
    }

    List<Row> rows =
        jdbc.sql(SEARCH.formatted(place, String.join(" AND ", conditions)))
            .params(values)
            .param("limit", page.getPageSize())
            .param("offset", page.getOffset())
            .query((row, number) -> row(row))
            .list();
    Row first = rows.getFirst();
    return new PageView<>(
        first.line() == null ? List.of() : rows.stream().map(Row::line).toList(),
        page.getPageNumber(),
        page.getPageSize(),
        first.total());
  }

  /**
   * @param matches the conditions, any of which is enough
   * @param place what comes first
   */
  private record Words(List<String> matches, String place) {}

  /** The rules of {@code q} in docs/03-system-design/api.md. */
  private static Words words(String name, Filter filter, Map<String, Object> values) {
    List<String> matches = new ArrayList<>();
    StringBuilder place = new StringBuilder("CASE");
    // Not LIKE, so that % and _ mean themselves
    matches.add("position(:name in lower(translate(c.full_name, :letters, :same))) > 0");
    values.put("name", name);
    values.put("letters", TypedText.SEARCH_FROM);
    values.put("same", TypedText.SEARCH_TO);

    String digits = TypedText.toNumberText(filter.q());
    if (DIGITS.matcher(digits).matches()) {
      matches.add("position(:digits in i.invoice_no::text) > 0");
      place.append(" WHEN i.invoice_no::text = :digits THEN 0");
      values.put("digits", digits);
      if (filter.withPhones() && digits.length() >= PHONE_DIGITS) {
        matches.add("position(:digits in c.phone) > 0");
      }
    }
    Optional<BigDecimal> amount = TypedAmount.parseSearched(filter.q());
    if (amount.isPresent()) {
      String sameAmount = "(i.total_amount = :amount OR b.remaining = :amount)";
      matches.add(sameAmount);
      place.append(" WHEN ").append(sameAmount).append(" THEN 1");
      values.put("amount", amount.get());
    }
    return new Words(matches, matches.size() == 1 ? "0" : place.append(" ELSE 2 END").toString());
  }

  private static void checkPeriod(Filter filter) {
    LocalDate from = filter.from();
    LocalDate to = filter.to();
    FieldErrors errors = new FieldErrors().add("from", problemOf(from)).add("to", problemOf(to));
    if (from != null && to != null && from.isAfter(to)) {
      errors.add("from", Optional.of("اختر تاريخ بداية قبل تاريخ النهاية"));
    }
    errors.throwIfAny();
  }

  /** ISO also has years such as +999999999, which PostgreSQL does not. */
  private static Optional<String> problemOf(LocalDate day) {
    return day != null && (day.getYear() < 1 || day.getYear() > 9999)
        ? Optional.of("اختر تاريخًا صحيحًا")
        : Optional.empty();
  }

  /**
   * @param line null when the page is empty
   */
  private record Row(long total, InvoiceLine line) {}

  private static Row row(ResultSet row) throws SQLException {
    long total = row.getLong("total");
    if (row.getObject("line_no") == null) {
      return new Row(total, null);
    }
    BigDecimal totalAmount = row.getBigDecimal("total_amount");
    BigDecimal remaining = row.getBigDecimal("remaining");
    return new Row(
        total,
        new InvoiceLine(
            row.getLong("id"),
            row.getLong("invoice_no"),
            InvoiceType.valueOf(row.getString("type")),
            InvoiceStatus.of(totalAmount, remaining),
            row.getLong("customer_id"),
            row.getString("full_name"),
            row.getObject("invoice_date", LocalDate.class),
            totalAmount,
            row.getBigDecimal("paid"),
            remaining));
  }
}
