package com.aljazeera.debts.audit;

import com.aljazeera.debts.audit.AuditLogView.LogUser;
import com.aljazeera.debts.audit.AuditLogView.Subject;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.common.TypedText;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the log (FR-17). Only reading: BR-12. It is SQL because the values are JSON, and because
 * this package must not depend on the packages that write to the log.
 */
@Service
class AuditLogSearch {

  /**
   * The names and numbers inside the values, so that an old name is also found. Not every value: a
   * search for an invoice number must not find amounts, dates and phones.
   */
  private static final List<String> SEARCHED_FIELDS =
      List.of(
          "name",
          "fullName",
          "username",
          "customerName",
          "searchNames",
          "invoiceNo",
          "receiptNo",
          "replacementNo",
          "replacesNo");

  /** The same inside the lines of an invoice and of a payment. */
  private static final List<String> SEARCHED_LISTS =
      List.of("$.items[*].description", "$.allocations[*].invoiceNo");

  /**
   * What the log is about, by its present name or number. A deleted category and a draft have only
   * their log.
   */
  private static final String MATCHING_SUBJECTS =
      """
      SELECT 'CUSTOMER' AS type, id FROM customers WHERE %1$s
      UNION ALL SELECT 'PRODUCT', id FROM products WHERE %2$s
      UNION ALL SELECT 'CATEGORY', id FROM categories WHERE %2$s
      UNION ALL SELECT 'BRAND', id FROM brand_names WHERE %9$s
      UNION ALL SELECT 'CATEGORY', entity_id FROM audit_logs
        WHERE entity_type = 'CATEGORY' AND action = 'DELETE' AND %3$s
      UNION ALL SELECT 'USER', id FROM users WHERE %1$s OR %4$s
      UNION ALL SELECT 'INVOICE', id FROM invoices
        WHERE %5$s OR customer_id IN (SELECT id FROM customers WHERE %1$s)
      UNION ALL SELECT 'PAYMENT', id FROM payments
        WHERE %6$s OR customer_id IN (SELECT id FROM customers WHERE %1$s)
      UNION ALL SELECT 'INVOICE_DRAFT', entity_id FROM audit_logs
        WHERE entity_type = 'INVOICE_DRAFT' AND (%7$s OR %8$s)
      """
          .formatted(
              contains("full_name"),
              contains("name"),
              contains("old_values ->> 'name'"),
              contains("username"),
              contains("invoice_no::text"),
              // As the receipt is shown and printed
              contains("'R-' || receipt_no"),
              contains("new_values ->> 'customerName'"),
              contains("old_values ->> 'customerName'"),
              contains("brand"));

  private static final String MATCHES =
      """
      (%s OR %s OR (a.entity_type, a.entity_id) IN (%s))
      """
          .formatted(
              contains(
                  Stream.of("a.new_values", "a.old_values")
                      .flatMap(
                          values -> SEARCHED_FIELDS.stream().map(field -> textOf(values, field)))
                      .collect(Collectors.joining(", ", "concat_ws(E'\\n', ", ")"))),
              contains(
                  Stream.of("a.new_values", "a.old_values")
                      .flatMap(values ->
                          SEARCHED_LISTS.stream()
                              .map(path ->
                                  "jsonb_path_query_array(%s, '%s')".formatted(values, path)))
                      .collect(Collectors.joining(", ", "concat_ws(E'\\n', ", ")")),
                  ":quoted"),
              MATCHING_SUBJECTS);

  /** The lines of the page first, and the names only for them. */
  private static final String PAGE =
      """
      SELECT a.id, a.created_at, a.action, a.entity_type, a.entity_id, a.old_values, a.new_values,
             a.user_id, actor.full_name AS actor_name,
             coalesce(i.invoice_no, p.receipt_no) AS number,
             coalesce(c.full_name, product.name, category.name, brand.brand, u.full_name, deleted.name,
               CASE WHEN a.entity_type = 'INVOICE_DRAFT' THEN
                 coalesce(a.new_values ->> 'customerName', a.old_values ->> 'customerName',
                   draft.name) END) AS name,
             u.username, i.type AS invoice_type
      FROM audit_logs a
      LEFT JOIN users actor ON actor.id = a.user_id
      LEFT JOIN invoices i ON a.entity_type = 'INVOICE' AND i.id = a.entity_id
      LEFT JOIN payments p ON a.entity_type = 'PAYMENT' AND p.id = a.entity_id
      LEFT JOIN customers c
        ON c.id = CASE WHEN a.entity_type = 'CUSTOMER' THEN a.entity_id
                       ELSE coalesce(i.customer_id, p.customer_id) END
      LEFT JOIN products product ON a.entity_type = 'PRODUCT' AND product.id = a.entity_id
      LEFT JOIN categories category ON a.entity_type = 'CATEGORY' AND category.id = a.entity_id
      LEFT JOIN brand_names brand ON a.entity_type = 'BRAND' AND brand.id = a.entity_id
      LEFT JOIN users u ON a.entity_type = 'USER' AND u.id = a.entity_id
      LEFT JOIN LATERAL (
        SELECT d.old_values ->> 'name' AS name FROM audit_logs d
        WHERE a.entity_type = 'CATEGORY' AND d.entity_type = 'CATEGORY'
          AND d.entity_id = a.entity_id AND d.action = 'DELETE'
        LIMIT 1) deleted ON true
      LEFT JOIN LATERAL (
        SELECT coalesce(d.new_values ->> 'customerName', d.old_values ->> 'customerName') AS name
        FROM audit_logs d
        WHERE a.entity_type = 'INVOICE_DRAFT' AND d.entity_type = 'INVOICE_DRAFT'
          AND d.entity_id = a.entity_id AND d.id < a.id
          AND (jsonb_exists(d.new_values, 'customerName') OR jsonb_exists(d.old_values, 'customerName'))
        ORDER BY d.id DESC LIMIT 1) draft ON true
      WHERE a.id IN (:ids)
      ORDER BY a.created_at DESC, a.id DESC
      """;

  // As AuditService writes it. A number that is not whole never becomes a double
  private static final JsonMapper JSON =
      JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

  private final JdbcClient jdbc;

  AuditLogSearch(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * @param q part of a name or a number, as typed. Empty means everything
   * @param userId who did it, or null for everyone
   * @param action null for every action
   * @param day in the shop, or null for every day
   * @param types what the reader may see
   * @param draftsOf the drafts of others are not shown to this reader (BR-26). Null for all of them
   */
  record Filter(
      String q,
      Long userId,
      AuditAction action,
      LocalDate day,
      Set<AuditEntityType> types,
      Long draftsOf) {}

  /** The newest first. */
  @Transactional(readOnly = true)
  PageView<AuditLogView> search(Filter filter, Pageable page) {
    List<String> conditions = new ArrayList<>(List.of("a.entity_type IN (:types)"));
    Map<String, Object> values = new HashMap<>();
    values.put("types", filter.types().stream().map(Enum::name).toList());
    if (filter.draftsOf() != null) {
      conditions.add("(a.entity_type <> 'INVOICE_DRAFT' OR a.user_id = :draftsOf)");
      values.put("draftsOf", filter.draftsOf());
    }
    if (filter.userId() != null) {
      conditions.add("a.user_id = :userId");
      values.put("userId", filter.userId());
    }
    if (filter.action() != null) {
      conditions.add("a.action = :action");
      values.put("action", filter.action().name());
    }
    if (filter.day() != null) {
      conditions.add("a.created_at >= :from AND a.created_at < :to");
      values.put("from", startOf(filter.day()));
      values.put("to", startOf(filter.day().plusDays(1)));
    }
    String q = TypedText.toSearchText(filter.q());
    if (!q.isEmpty()) {
      conditions.add(MATCHES);
      values.put("letters", TypedText.SEARCH_FROM);
      values.put("same", TypedText.SEARCH_TO);
      values.put("q", q);
      values.put("quoted", insideJson(q));
    }
    String found = " FROM audit_logs a WHERE " + String.join(" AND ", conditions);

    // Counted in the same reading, because a search reads every line that the filters leave
    List<Found> ids =
        jdbc.sql(
                "SELECT a.id, count(*) OVER () AS total"
                    + found
                    + " ORDER BY a.created_at DESC, a.id DESC LIMIT :limit OFFSET :offset")
            .params(values)
            .param("limit", page.getPageSize())
            .param("offset", page.getOffset())
            .query((row, number) -> new Found(row.getLong("id"), row.getLong("total")))
            .list();
    if (ids.isEmpty()) {
      // A page after the last one has no line to tell the number
      long total =
          page.getOffset() == 0
              ? 0
              : jdbc.sql("SELECT count(*)" + found).params(values).query(Long.class).single();
      return new PageView<>(List.of(), page.getPageNumber(), page.getPageSize(), total);
    }
    List<AuditLogView> lines =
        jdbc.sql(PAGE)
            .param("ids", ids.stream().map(Found::id).toList())
            .query((row, number) -> view(row))
            .list();
    return new PageView<>(lines, page.getPageNumber(), page.getPageSize(), ids.getFirst().total());
  }

  private record Found(long id, long total) {}

  /** Also the stopped users, whose lines stay in the log. */
  @Transactional(readOnly = true)
  List<LogUser> findUsers() {
    return jdbc.sql("SELECT id, full_name FROM users ORDER BY id")
        .query((row, number) -> new LogUser(row.getLong("id"), row.getString("full_name")))
        .list();
  }

  // ---- SQL

  private static String contains(String text) {
    return contains(text, ":q");
  }

  /** The text is changed as {@link TypedText#toSearchText} changes the words. */
  private static String contains(String text, String words) {
    // Not LIKE, so that % and _ mean themselves
    return "position(%s in lower(translate(%s, :letters, :same))) > 0".formatted(words, text);
  }

  private static String textOf(String values, String field) {
    String text = "%s ->> '%s'".formatted(values, field);
    return field.equals("receiptNo") ? "'R-' || (" + text + ")" : text;
  }

  /** A list is searched as JSON text, where 6.1" is 6.1\". */
  private static String insideJson(String q) {
    return q.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static Object startOf(LocalDate day) {
    return day.atStartOfDay(ClockConfiguration.ZONE).toInstant().atOffset(ZoneOffset.UTC);
  }

  // ---- rows

  private static AuditLogView view(ResultSet row) throws SQLException {
    Long userId = row.getObject("user_id", Long.class);
    return new AuditLogView(
        row.getLong("id"),
        row.getTimestamp("created_at").toInstant(),
        userId == null ? null : new LogUser(userId, row.getString("actor_name")),
        row.getString("action"),
        row.getString("entity_type"),
        row.getObject("entity_id", Long.class),
        new Subject(
            row.getObject("number", Long.class),
            row.getString("name"),
            row.getString("username"),
            row.getString("invoice_type")),
        values(row.getString("old_values")),
        values(row.getString("new_values")));
  }

  /** Secrets are never written. They are removed here again, whatever wrote the line. */
  private static Map<String, Object> values(String json) {
    return json == null
        ? null
        : AuditDiff.withoutSecrets(
            JSON.readValue(json, new TypeReference<Map<String, Object>>() {}));
  }
}
