package com.aljazeera.debts.checks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** The daily check of the amounts and of the clock (#147). Each mistake is made with SQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ChecksIT {

  /** Later than the logs that the other tests leave in the same database. */
  private static final Instant NOW = Instant.parse("2031-05-10T09:00:00Z");

  private static final MovableClock CLOCK = new MovableClock(NOW);

  @TestBean private Clock clock;
  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser admin;
  private long customer;
  private long invoice;
  private long payment;

  static Clock clock() {
    return CLOCK;
  }

  /** One customer with 260, of which 60 is paid. Everything agrees. */
  @BeforeEach
  void aGoodShop() {
    // Another day for every test, so that none sees the result of another
    CLOCK.now = CLOCK.now.plus(Duration.ofDays(1));
    long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES ('checks-' || nextval('invoice_no_seq'), '-', 'سارة', 'ADMIN', false)
            RETURNING id
            """,
            Long.class);
    admin = new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
    customer = customer("محمد العلي");
    invoice = invoice(customer, "SALE", "260");
    item(invoice, 1, "250");
    item(invoice, 2, "5");
    payment = payment(customer, "60");
    allocate(payment, invoice, "60");
  }

  @AfterEach
  void nothingStays() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
  }

  // ---- the amounts

  /** Old debts have no items, and what is voided keeps its items and allocations. */
  @Test
  void aGoodShopHasNoDifference() throws Exception {
    invoice(customer, "OPENING_BALANCE", "40");
    long wrong = payment(customer, "10");
    allocate(wrong, invoice, "10");
    voidRow("payments", wrong);
    long returned = invoice(customer, "SALE", "7");
    item(returned, 1, "7");
    voidRow("invoices", returned);
    customer("زبون دون حركات");

    read()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.books.failed").value(false))
        .andExpect(jsonPath("$.books.checkedAt").value(CLOCK.now.toString()))
        .andExpect(jsonPath("$.books.differences").isEmpty());
  }

  @Test
  void anInvoiceUnlikeItsItemsIsFound() throws Exception {
    jdbc.update("UPDATE invoices SET total_amount = 260.001 WHERE id = ?", invoice);
    assertThat(found()).isEqualTo(Map.of("INVOICE_ITEMS", List.of(number(invoice))));
  }

  @Test
  void aSaleWithoutItemsIsFound() throws Exception {
    jdbc.update("DELETE FROM invoice_items WHERE invoice_id = ?", invoice);
    assertThat(found()).isEqualTo(Map.of("INVOICE_ITEMS", List.of(number(invoice))));
  }

  /** The balance by the payments is then not the one by the invoices. */
  @ParameterizedTest
  @CsvSource({"59.999", "60.001"})
  void aPaymentUnlikeItsAllocationsIsFound(String allocated) throws Exception {
    jdbc.update("UPDATE payment_allocations SET amount = ?::numeric", allocated);
    assertThat(found())
        .isEqualTo(
            Map.of(
                "PAYMENT_ALLOCATIONS", List.of(receipt(payment)), "CUSTOMER_BALANCE", customers()));
  }

  @Test
  void aPaymentWithoutAllocationsIsFound() throws Exception {
    jdbc.update("DELETE FROM payment_allocations");
    assertThat(found()).containsEntry("PAYMENT_ALLOCATIONS", List.of(receipt(payment)));
  }

  @Test
  void anInvoicePaidWithMoreThanItsTotalIsFound() throws Exception {
    allocate(payment(customer, "200.001"), invoice, "200.001");
    assertThat(found()).isEqualTo(Map.of("INVOICE_OVERPAID", List.of(number(invoice))));
  }

  @Test
  void aPaymentOnAVoidedInvoiceIsFound() throws Exception {
    voidRow("invoices", invoice);
    assertThat(found())
        .isEqualTo(
            Map.of(
                "PAYMENT_ON_VOIDED_INVOICE",
                List.of(receipt(payment)),
                "CUSTOMER_BALANCE",
                customers()));
  }

  /** The totals of the shop still agree, and the two customers do not. */
  @Test
  void aPaymentOnTheInvoiceOfAnotherCustomerIsFound() throws Exception {
    long other = customer("سارة حداد");
    jdbc.update("UPDATE payments SET customer_id = ? WHERE id = ?", other, payment);
    assertThat(found())
        .isEqualTo(
            Map.of(
                "PAYMENT_OF_OTHER_CUSTOMER",
                List.of(receipt(payment)),
                "CUSTOMER_BALANCE",
                List.of("محمد العلي", "سارة حداد")));
  }

  @Test
  void ofManyDifferencesTheFirstAreNamedAndAllAreCounted() throws Exception {
    long first = invoice(customer, "SALE", "1");
    for (int i = 0; i < 11; i++) {
      invoice(customer, "SALE", "1");
    }
    read()
        .andExpect(jsonPath("$.books.differences[0].count").value(12))
        .andExpect(jsonPath("$.books.differences[0].first.length()").value(10))
        .andExpect(jsonPath("$.books.differences[0].first[0].id").value(first))
        .andExpect(jsonPath("$.books.differences[0].first[0].customerId").value(customer))
        .andExpect(jsonPath("$.books.differences[0].first[0].customerName").value("محمد العلي"));
  }

  // ---- when

  @Test
  void theCheckRunsOnceADay() throws Exception {
    assertThat(found()).isEmpty();
    jdbc.update("DELETE FROM invoice_items");
    CLOCK.now = CLOCK.now.plus(Duration.ofHours(1));
    assertThat(found()).isEmpty();
    // 00:00 in Amman, which is 21:00 UTC
    CLOCK.now = Instant.parse(CLOCK.now.toString().substring(0, 10) + "T21:00:00Z");
    assertThat(found()).containsKey("INVOICE_ITEMS");
  }

  /** So that the warning does not stay until tomorrow. */
  @Test
  void aDifferenceIsCheckedAgainAfterAMinute() throws Exception {
    jdbc.update("UPDATE payments SET amount = 61");
    assertThat(found()).isNotEmpty();
    jdbc.update("UPDATE payments SET amount = 60");
    assertThat(found()).isNotEmpty();
    CLOCK.now = CLOCK.now.plus(BookCheckService.RETRY);
    assertThat(found()).isEmpty();
  }

  @Test
  void aCheckThatFailedIsNotAllIsWell() throws Exception {
    jdbc.execute("ALTER TABLE invoice_items RENAME TO hidden_items");
    try {
      read()
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.books.failed").value(true))
          .andExpect(jsonPath("$.books.differences").isEmpty());
    } finally {
      jdbc.execute("ALTER TABLE hidden_items RENAME TO invoice_items");
    }
    CLOCK.now = CLOCK.now.plus(BookCheckService.RETRY);
    read().andExpect(jsonPath("$.books.failed").value(false));
  }

  /** The strongest lock that saving a sale takes, on rows and tables. The check passes by it. */
  @Test
  void theCheckWaitsForNoSale() {
    tx.executeWithoutResult(status -> {
      jdbc.queryForList("SELECT 1 FROM customers WHERE id = ? FOR UPDATE", customer);
      jdbc.execute("LOCK TABLE customers IN SHARE ROW EXCLUSIVE MODE");
      jdbc.update("UPDATE invoices SET total_amount = 1 WHERE id = ?", invoice);
      try (var threads = Executors.newSingleThreadExecutor()) {
        assertThat(threads.submit(this::found).get(10, TimeUnit.SECONDS)).isEmpty();
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
      status.setRollbackOnly();
    });
  }

  // ---- the clock

  /**
   * Five minutes are allowed, for a computer that corrects its own clock. Rolled back, because a
   * log cannot be deleted.
   */
  @Transactional
  @ParameterizedTest
  @CsvSource({"-60, false", "0, false", "300, false", "301, true", "86400, true"})
  void aClockBehindTheLastOperationIsFound(long secondsBack, boolean behind) throws Exception {
    Instant last = CLOCK.now;
    log(last);
    CLOCK.now = last.minusSeconds(secondsBack);
    read()
        .andExpect(jsonPath("$.clock.now").value(CLOCK.now.toString()))
        .andExpect(jsonPath("$.clock.lastOperationAt").value(last.toString()))
        .andExpect(jsonPath("$.clock.behind").value(behind));
    CLOCK.now = last;
  }

  /** The dates of the rows are of 2020, and they were entered now (BR-15). */
  @Transactional
  @Test
  void anOldDateIsNotAClockProblem() throws Exception {
    log(CLOCK.now);
    jdbc.update("UPDATE invoices SET invoice_date = '2020-01-01'");
    jdbc.update("UPDATE payments SET paid_at = '2020-01-01'");
    read().andExpect(jsonPath("$.clock.behind").value(false));
  }

  // ---- helpers

  private ResultActions read() throws Exception {
    return mvc.perform(
        get("/api/checks")
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(admin, null, List.of()))));
  }

  /** Every kind that was found, with the numbers, or with the names of the customers. */
  @SuppressWarnings("unchecked")
  private Map<String, List<Object>> found() throws Exception {
    String answer = read().andReturn().getResponse().getContentAsString();
    assertThat(JsonPath.<Boolean>read(answer, "$.books.failed")).isFalse();
    List<Map<String, Object>> differences = JsonPath.read(answer, "$.books.differences");
    return differences.stream()
        .collect(
            Collectors.toMap(
                difference -> (String) difference.get("kind"),
                difference ->
                    ((List<Map<String, Object>>) difference.get("first"))
                        .stream()
                            .map(row ->
                                row.get("number") == null
                                    ? row.get("customerName")
                                    : (Object) ((Number) row.get("number")).longValue())
                            .toList()));
  }

  private List<Object> customers() {
    return List.of("محمد العلي");
  }

  private Object number(long id) {
    return jdbc.queryForObject("SELECT invoice_no FROM invoices WHERE id = ?", Long.class, id);
  }

  private Object receipt(long id) {
    return jdbc.queryForObject("SELECT receipt_no FROM payments WHERE id = ?", Long.class, id);
  }

  private void log(Instant at) {
    jdbc.update(
        "INSERT INTO audit_logs (action, entity_type, created_at) VALUES ('LOGOUT', 'USER', ?)",
        Timestamp.from(at));
  }

  private long customer(String name) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, '0790000101') RETURNING id",
        Long.class,
        name);
  }

  private long invoice(long customerId, String type, String total) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (gen_random_uuid(), ?, ?, '2026-12-01', ?::numeric, ?) RETURNING id
        """,
        Long.class,
        customerId,
        type,
        total,
        admin.id());
  }

  private void item(long invoiceId, int quantity, String price) {
    jdbc.update(
        """
        INSERT INTO invoice_items (invoice_id, product_id, description, quantity, unit_price, line_total)
        SELECT ?, min(id), 'سلعة', ?, ?::numeric, ? * ?::numeric FROM products
        """,
        invoiceId,
        quantity,
        price,
        quantity,
        price);
  }

  private long payment(long customerId, String amount) {
    return jdbc.queryForObject(
        """
        INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
        VALUES (gen_random_uuid(), ?, ?::numeric, 'CASH', '2026-12-02', ?) RETURNING id
        """,
        Long.class,
        customerId,
        amount,
        admin.id());
  }

  private void allocate(long paymentId, long invoiceId, String amount) {
    jdbc.update(
        "INSERT INTO payment_allocations (payment_id, invoice_id, amount) VALUES (?, ?, ?::numeric)",
        paymentId,
        invoiceId,
        amount);
  }

  private void voidRow(String table, long id) {
    jdbc.update(
        "UPDATE "
            + table
            + " SET voided_at = now(), voided_by = ?, void_reason = 'خطأ' WHERE id = ?",
        admin.id(),
        id);
  }
}
