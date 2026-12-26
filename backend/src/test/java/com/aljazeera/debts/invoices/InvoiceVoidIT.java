package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.users.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** Voiding an invoice (FR-11, UC-09) on a real PostgreSQL. AccessIT tries the permission. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InvoiceVoidIT {

  private static final Instant NOW = Instant.parse("2026-12-26T08:00:00Z");
  private static final MovableClock CLOCK = new MovableClock(NOW);
  private static final int PAID = 201;
  private static final int NOT_PAID = 0;

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private CustomerRepository customers;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser owner;
  private long customer;

  static Clock clock() {
    return CLOCK;
  }

  @BeforeEach
  void aCustomer() {
    CLOCK.now = NOW;
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES (?, '-', 'سارة', 'ADMIN', false) RETURNING id
            """,
            Long.class,
            UUID.randomUUID().toString().substring(0, 30));
    owner = new CurrentUser(id, "user", "سارة", Role.ADMIN, false, List.of());
    customer =
        jdbc.queryForObject(
            "INSERT INTO customers (full_name, phone) VALUES ('محمد العلي', '0790000101')"
                + " RETURNING id",
            Long.class);
  }

  @AfterEach
  void onlyTheSeedStays() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
  }

  // ---- voiding

  /** BR-01, BR-05: the debt is gone, and everything else in the rows is as it was. */
  @Test
  void aVoidedInvoiceStaysAndNoLongerCounts() throws Exception {
    long wrong = invoice("SALE", "259");
    item(wrong);
    invoice("SALE", "40.500");
    String row = content(wrong);
    List<Map<String, Object>> items = jdbc.queryForList("SELECT * FROM invoice_items");

    voidAs(owner, wrong, "  سعر   خاطئ ")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.customerBalance").value("40.500"));

    assertThat(content(wrong)).isEqualTo(row);
    assertThat(jdbc.queryForList("SELECT * FROM invoice_items")).isEqualTo(items);
    Map<String, Object> written =
        jdbc.queryForMap(
            "SELECT voided_at, voided_by, void_reason FROM invoices WHERE id = ?", wrong);
    assertThat(((java.sql.Timestamp) written.get("voided_at")).toInstant()).isEqualTo(NOW);
    assertThat(written.get("voided_by")).isEqualTo(owner.id());
    assertThat(written.get("void_reason")).isEqualTo("سعر خاطئ");
    assertThat(balance()).isEqualTo("40.500");

    Map<String, Object> log =
        jdbc.queryForMap(
            """
            SELECT user_id, action, old_values = ?::jsonb AS old_ok, new_values = ?::jsonb AS new_ok,
              old_values || new_values AS found
            FROM audit_logs WHERE entity_type = 'INVOICE' AND entity_id = ?
            """,
            "{\"status\": \"UNPAID\", \"remaining\": \"259.000\", \"reason\": null}",
            "{\"status\": \"VOIDED\", \"remaining\": null, \"reason\": \"سعر خاطئ\"}",
            wrong);
    assertThat(log.get("old_ok")).as("" + log.get("found")).isEqualTo(true);
    assertThat(log.get("new_ok")).as("" + log.get("found")).isEqualTo(true);
    assertThat(log.get("user_id")).isEqualTo(owner.id());
    assertThat(log.get("action")).isEqualTo("VOID");
  }

  @Test
  void theReasonIsRequired() throws Exception {
    long invoice = invoice("SALE", "90");
    for (String reason : new String[] {null, "", " \u200f\n "}) {
      refusedReason(voidAs(owner, invoice, reason), "اكتب السبب");
    }
    refusedReason(voidAs(owner, invoice, "س".repeat(301)), "السبب 300 حرف على الأكثر");
    assertThat(isVoided(invoice)).isFalse();

    voidAs(owner, invoice, "س".repeat(300)).andExpect(status().isOk());
  }

  @Test
  void aBodyThatIsNotOursIsMalformed() throws Exception {
    long invoice = invoice("SALE", "90");
    send(owner, invoice, "").andExpect(status().isBadRequest());
    send(owner, invoice, "[]").andExpect(status().isBadRequest());
    assertThat(isVoided(invoice)).isFalse();
  }

  /** BR-06, TC-11 */
  @Test
  void anInvoiceWithPaymentsIsRefusedWithTheListOfThem() throws Exception {
    long invoice = invoice("SALE", "90");
    long payment = pay(invoice, "20");

    voidAs(owner, invoice, "سعر خاطئ")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("INVOICE_HAS_PAYMENTS"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "لا يمكن إلغاء الفاتورة لأن عليها دفعات. ألغِ دفعاتها أولًا من حساب الزبون."))
        .andExpect(jsonPath("$.data.payments", hasSize(1)))
        .andExpect(jsonPath("$.data.payments[0].id").value(payment))
        .andExpect(jsonPath("$.data.payments[0].amount").value("20.000"))
        .andExpect(jsonPath("$.data.payments[0].remainingAfter").value("70.000"));
    assertThat(isVoided(invoice)).isFalse();
    assertThat(logs(invoice)).isZero();

    // Once the payment itself is voided, nothing holds the invoice
    jdbc.update(
        "UPDATE payments SET voided_at = now(), voided_by = ?, void_reason = 'خطأ'", owner.id());
    voidAs(owner, invoice, "سعر خاطئ").andExpect(status().isOk());
  }

  @Test
  void theRefusalAndTheAnswerShowNothingThatTheUserMayNotSee() throws Exception {
    CurrentUser clerk = custom("INVOICES:view", "INVOICES:edit");
    long paid = invoice("SALE", "90");
    pay(paid, "20");
    voidAs(clerk, paid, "خطأ")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("INVOICE_HAS_PAYMENTS"))
        .andExpect(jsonPath("$.data").doesNotExist());

    voidAs(clerk, invoice("SALE", "50"), "خطأ")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.customerBalance").isEmpty());
  }

  @Test
  void aVoidedInvoiceIsRefusedAndKeepsItsReason() throws Exception {
    long invoice = invoice("SALE", "90");
    voidAs(owner, invoice, "السبب الأول").andExpect(status().isOk());
    voidAs(owner, invoice, "سبب آخر")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVOICE_ALREADY_VOIDED"))
        .andExpect(jsonPath("$.detail").value("هذه الفاتورة ملغاة سابقًا."));
    assertThat(reason(invoice)).isEqualTo("السبب الأول");
    assertThat(logs(invoice)).isEqualTo(1);
  }

  @Test
  void anUnknownInvoiceIsNotFound() throws Exception {
    voidAs(owner, Long.MAX_VALUE, "خطأ")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("INVOICE_NOT_FOUND"));
  }

  /** Old debts are for the ADMIN only (permissions.md). */
  @Test
  void anOldDebtIsVoidedByTheAdminOnly() throws Exception {
    long debt = invoice("OPENING_BALANCE", "40");
    voidAs(custom("INVOICES:view", "INVOICES:edit"), debt, "خطأ")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    assertThat(isVoided(debt)).isFalse();

    voidAs(owner, debt, "خطأ").andExpect(status().isOk());
    assertThat(balance()).isEqualTo("0");
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogNothingIsVoided() throws Exception {
    long invoice = invoice("SALE", "90");
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (entity_type <> 'INVOICE') NOT VALID");
    try {
      assertThat(catchThrowable(() -> voidAs(owner, invoice, "خطأ"))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    assertThat(isVoided(invoice)).isFalse();
  }

  // ---- at the same moment

  @Test
  void twoVoidsAtOnceGiveOne() throws Exception {
    long invoice = invoice("SALE", "90");
    List<Integer> answers =
        together(
            () -> customers.findByIdForUpdate(customer),
            List.of(
                () -> code(voidAs(owner, invoice, "الأول")),
                () -> code(voidAs(owner, invoice, "الثاني"))));
    assertThat(answers).containsExactlyInAnyOrder(200, 409);
    assertThat(logs(invoice)).isEqualTo(1);
  }

  /** Whichever comes first, no payment is left on a voided invoice. */
  @Test
  void aPaymentAndAVoidAtOnceNeverBothSucceed() throws Exception {
    for (int i = 0; i < 10; i++) {
      long invoice = invoice("SALE", "90");
      List<Integer> answers =
          together(
              () -> customers.findByIdForUpdate(customer),
              List.of(
                  () -> payUnderTheLock(invoice, "20"), () -> code(voidAs(owner, invoice, "خطأ"))));
      assertThat(answers).isIn(List.of(PAID, 422), List.of(NOT_PAID, 200));
    }
    assertThat(
            jdbc.queryForObject(
                """
                SELECT count(*) FROM payment_allocations a JOIN invoices i ON i.id = a.invoice_id
                WHERE i.voided_at IS NOT NULL
                """,
                Long.class))
        .isZero();
  }

  /**
   * The lock of a foreign key is enough: a payment that forgot to lock the customer still waits.
   */
  @Test
  void aPaymentThatIsNotCommittedYetIsSeen() throws Exception {
    long invoice = invoice("SALE", "90");
    List<Integer> answers =
        together(() -> pay(invoice, "20"), List.of(() -> code(voidAs(owner, invoice, "خطأ"))));
    assertThat(answers).containsExactly(422);
    assertThat(isVoided(invoice)).isFalse();
  }

  // ---- helpers

  /** As every payment does it: the customer first, then what remains, then the rows. */
  private int payUnderTheLock(long invoice, String amount) {
    return tx.execute(status -> {
      customers.findByIdForUpdate(customer);
      Long open =
          jdbc.queryForObject(
              "SELECT count(*) FROM invoice_balances WHERE invoice_id = ? AND remaining >="
                  + " ?::numeric",
              Long.class,
              invoice,
              amount);
      if (open == 0) {
        return NOT_PAID;
      }
      pay(invoice, amount);
      return PAID;
    });
  }

  private static CurrentUser custom(String... permissions) {
    return new CurrentUser(1L, "clerk", "موظف", Role.CUSTOM, false, List.of(permissions));
  }

  private ResultActions voidAs(CurrentUser user, long invoice, String reason) throws Exception {
    return send(
        user,
        invoice,
        reason == null ? "{}" : "{\"reason\": \"%s\"}".formatted(reason.replace("\n", "\\n")));
  }

  private ResultActions send(CurrentUser user, long invoice, String body) throws Exception {
    return mvc.perform(
        post("/api/invoices/{id}/void", invoice)
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(user, null, List.of())))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static void refusedReason(ResultActions answer, String message) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors", is(Map.of("reason", message))));
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private long invoice(String type, String total) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount,
          created_by)
        VALUES (gen_random_uuid(), ?, ?, '2026-12-01', ?::numeric, ?) RETURNING id
        """,
        Long.class,
        customer,
        type,
        total,
        owner.id());
  }

  private void item(long invoice) {
    jdbc.update(
        """
        INSERT INTO invoice_items (invoice_id, product_id, description, quantity, unit_price,
          list_price, line_total)
        SELECT ?, min(id), 'شاحن', 1, 259, 300, 259 FROM products
        """,
        invoice);
  }

  private long pay(long invoice, String amount) {
    long payment =
        jdbc.queryForObject(
            """
            INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
            VALUES (gen_random_uuid(), ?, ?::numeric, 'CASH', '2026-12-05', ?) RETURNING id
            """,
            Long.class,
            customer,
            amount,
            owner.id());
    jdbc.update(
        "INSERT INTO payment_allocations (payment_id, invoice_id, amount) VALUES (?, ?, ?::numeric)",
        payment,
        invoice,
        amount);
    return payment;
  }

  private boolean isVoided(long invoice) {
    return reason(invoice) != null;
  }

  private String reason(long invoice) {
    return jdbc.queryForObject(
        "SELECT void_reason FROM invoices WHERE id = ?", String.class, invoice);
  }

  /** Everything in the row but the void columns. */
  private String content(long invoice) {
    return jdbc
        .queryForMap(
            """
            SELECT to_jsonb(i) - 'voided_at' - 'voided_by' - 'void_reason' AS content
            FROM invoices i WHERE id = ?
            """,
            invoice)
        .values()
        .stream()
        .map(String::valueOf)
        .collect(Collectors.joining());
  }

  private String balance() {
    return jdbc.queryForObject(
        "SELECT coalesce(sum(remaining), 0)::text FROM invoice_balances", String.class);
  }

  private long logs(long invoice) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE entity_type = 'INVOICE' AND entity_id = ?",
        Long.class,
        invoice);
  }

  /**
   * @param first runs in a transaction that ends only when all the requests wait for it
   */
  private <T> List<T> together(Runnable first, List<Callable<T>> requests) throws Exception {
    List<Future<T>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
      tx.executeWithoutResult(status -> {
        first.run();
        requests.forEach(request -> answers.add(threads.submit(request)));
        waitUntilBlocked(requests.size());
      });
      List<T> results = new ArrayList<>();
      for (Future<T> answer : answers) {
        results.add(answer.get(20, TimeUnit.SECONDS));
      }
      return results;
    }
  }

  private void waitUntilBlocked(int requests) {
    Instant limit = Instant.now().plus(Duration.ofSeconds(20));
    while (jdbc.queryForObject(
            "SELECT count(DISTINCT pid) FROM pg_locks WHERE NOT granted", Integer.class)
        < requests) {
      assertThat(Instant.now()).as("not all the requests waited").isBefore(limit);
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
