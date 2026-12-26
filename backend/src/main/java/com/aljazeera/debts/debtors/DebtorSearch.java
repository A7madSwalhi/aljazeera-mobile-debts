package com.aljazeera.debts.debtors;

import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.debtors.DebtorsPage.Debtor;
import com.aljazeera.debts.debtors.DebtorsPage.Totals;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Who owes, how much and since when (FR-08). Nothing here is stored (BR-01). */
@Service
class DebtorSearch {

  /**
   * One statement, so that the totals and the lines are from one moment, and the debts are computed
   * once. A row without a customer still carries the totals when no line is found.
   */
  private static final String SEARCH =
      """
      WITH debts AS MATERIALIZED (%s),
      found AS MATERIALIZED (
        SELECT c.id, c.full_name, c.phone, d.last_payment, d.late, d.remaining
        FROM debts d JOIN customers c ON c.id = d.customer_id
        WHERE (d.late OR NOT :lateOnly)
          -- Not LIKE, so that %% and _ mean themselves
          AND (position(:name in lower(translate(c.full_name, :letters, :same))) > 0
            OR position(:phone in c.phone) > 0))
      SELECT totals.*, line.*, (SELECT count(*) FROM found) AS total
      FROM (
        SELECT coalesce(sum(remaining), 0) AS debt,
               coalesce(sum(remaining) FILTER (WHERE late), 0) AS late_debt,
               count(*) AS debtors,
               (SELECT coalesce(sum(amount), 0) FROM payments
                WHERE paid_at = :today AND voided_at IS NULL) AS collected_today
        FROM debts) totals
      LEFT JOIN (
        SELECT * FROM found ORDER BY remaining DESC, full_name, id
        LIMIT :limit OFFSET :offset) line ON true
      ORDER BY line.remaining DESC, line.full_name, line.id
      """
          .formatted(CustomerDebts.SQL);

  private final JdbcClient jdbc;
  private final Clock clock;

  DebtorSearch(JdbcClient jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  /**
   * The largest debt first, as in the list of the customers, and found by the same rules.
   *
   * @param q part of a name or a phone, as typed. Empty means everyone who owes
   * @param withPayments false for a reader who may not see payments
   */
  @Transactional(readOnly = true)
  DebtorsPage search(String q, boolean lateOnly, Pageable page, boolean withPayments) {
    List<Line> lines =
        jdbc.sql(SEARCH)
            .param("today", LocalDate.now(clock))
            .param("lateOnly", lateOnly)
            .param("name", TypedText.toSearchText(q))
            .param("phone", TypedText.toNumberText(q))
            .param("letters", TypedText.SEARCH_FROM)
            .param("same", TypedText.SEARCH_TO)
            .param("limit", page.getPageSize())
            .param("offset", page.getOffset())
            .query((row, number) -> line(row, withPayments))
            .list();
    Line first = lines.getFirst();
    return new DebtorsPage(
        first.totals(),
        first.debtor() == null ? List.of() : lines.stream().map(Line::debtor).toList(),
        page.getPageNumber(),
        page.getPageSize(),
        first.total());
  }

  /**
   * @param debtor null when no line is found
   */
  private record Line(Totals totals, long total, Debtor debtor) {}

  private static Line line(ResultSet row, boolean withPayments) throws SQLException {
    Totals totals =
        new Totals(
            row.getBigDecimal("debt"),
            row.getBigDecimal("late_debt"),
            withPayments ? row.getBigDecimal("collected_today") : null,
            row.getLong("debtors"));
    Long id = row.getObject("id", Long.class);
    Debtor debtor =
        id == null
            ? null
            : new Debtor(
                id,
                row.getString("full_name"),
                row.getString("phone"),
                withPayments ? row.getObject("last_payment", LocalDate.class) : null,
                row.getBoolean("late"),
                row.getBigDecimal("remaining"));
    return new Line(totals, row.getLong("total"), debtor);
  }
}
