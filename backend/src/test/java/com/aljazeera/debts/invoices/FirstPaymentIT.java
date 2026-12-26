package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.users.Role;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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

/** What the customer paid at the sale (FR-05, BR-08). InvoiceIT covers the invoice without it. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class FirstPaymentIT {

  /** 00:30 in Amman, and still the day before in UTC. */
  private static final Instant NOW = Instant.parse("2026-12-25T21:30:00Z");

  private static final String NONE = "null";

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private CurrentUser actor;
  private long lastProduct;
  private long customer;
  private long phone;
  private long card;

  static Clock clock() {
    return Clock.fixed(NOW, ClockConfiguration.ZONE);
  }

  @BeforeEach
  void aCustomerAndTwoProducts() {
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES (?, '-', 'سارة', 'ADMIN', false) RETURNING id
            """,
            Long.class,
            UUID.randomUUID().toString().substring(0, 30));
    actor = new CurrentUser(id, "user", "سارة", Role.ADMIN, false, List.of());
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
    customer =
        jdbc.queryForObject(
            """
            INSERT INTO customers (full_name, phone) VALUES ('سارة حداد', '0790000101') RETURNING id
            """,
            Long.class);
    phone = insertProduct("هاتف تجربة", "250");
    card = insertProduct("بطاقة تجربة", "5");
  }

  @AfterEach
  void onlyTheSeedStays() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
    jdbc.update("DELETE FROM products WHERE id > ?", lastProduct);
  }

  // ---- saving

  /** TC-03. The row, its allocation and its log are what any payment has. */
  @Test
  void thePaymentIsSavedWithTheInvoice() throws Exception {
    String key = key();
    create(key, paid("60.000", "CLIQ"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.totalAmount").value("260.000"))
        .andExpect(jsonPath("$.debtAmount").value("200.000"))
        .andExpect(jsonPath("$.receiptNo").value(only("receipt_no", "payments")));

    long invoice = only("id", "invoices");
    long payment = only("id", "payments");
    assertThat(
            text(
                """
                SELECT concat_ws('|', request_key, customer_id, amount, method, paid_at,
                  coalesce(notes, '-'), created_by, created_at = ?::timestamptz,
                  coalesce(voided_at::text, '-'), coalesce(replaces_id::text, '-'))
                FROM payments
                """,
                NOW.toString()))
        .isEqualTo("%s|%d|60.000|CLIQ|2026-12-26|-|%d|t|-|-".formatted(key, customer, actor.id()));
    assertThat(
            text("SELECT concat_ws('|', payment_id, invoice_id, amount) FROM payment_allocations"))
        .isEqualTo(payment + "|" + invoice + "|60.000");
    assertThat(text("SELECT paid || '|' || remaining FROM invoice_balances"))
        .isEqualTo("60.000|200.000");

    Map<String, Object> log =
        jdbc.queryForMap(
            """
            SELECT user_id, action, old_values, new_values = ?::jsonb AS as_expected,
              new_values::text AS found
            FROM audit_logs WHERE entity_type = 'PAYMENT' AND entity_id = ?
            """,
            """
            {"receiptNo": %d, "customerId": %d, "customerName": "سارة حداد", "amount": "60.000",
             "method": "CLIQ", "paidAt": "2026-12-26",
             "allocations": [{"invoiceId": %d, "invoiceNo": %d, "amount": "60.000"}]}
            """
                .formatted(
                    only("receipt_no", "payments"),
                    customer,
                    invoice,
                    only("invoice_no", "invoices")),
            payment);
    assertThat(log.get("as_expected")).as("" + log.get("found")).isEqualTo(true);
    assertThat(log.get("user_id")).isEqualTo(actor.id());
    assertThat(log.get("action")).isEqualTo("CREATE");
    assertThat(log.get("old_values")).isNull();
    assertThat(logs()).isEqualTo("INVOICE,PAYMENT");
  }

  /** BR-08, just inside both edges. */
  @ParameterizedTest
  @CsvSource({"0.001, 259.999", "259.999, 0.001", "٦٠٫٥, 199.500"})
  void anAmountBetweenZeroAndTheTotalIsAccepted(String amount, String debt) throws Exception {
    create(key(), paid(amount, "CASH"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.debtAmount").value(debt));
    assertThat(text("SELECT remaining::text FROM invoice_balances")).isEqualTo(debt);
  }

  // ---- on the page of the invoice (S-23)

  @Test
  void theInvoiceShowsThePaymentAsAnOrdinaryReceipt() throws Exception {
    create(key(), paid("60", "CLIQ")).andExpect(status().isCreated());

    read(only("id", "invoices"))
        .andExpect(jsonPath("$.status").value("PARTIALLY_PAID"))
        .andExpect(jsonPath("$.totalAmount").value("260.000"))
        .andExpect(jsonPath("$.paid").value("60.000"))
        .andExpect(jsonPath("$.remaining").value("200.000"))
        .andExpect(jsonPath("$.payments", hasSize(1)))
        .andExpect(jsonPath("$.payments[0].id").value(only("id", "payments")))
        .andExpect(jsonPath("$.payments[0].receiptNo").value(only("receipt_no", "payments")))
        .andExpect(jsonPath("$.payments[0].paidAt").value("2026-12-26"))
        .andExpect(jsonPath("$.payments[0].method").value("CLIQ"))
        .andExpect(jsonPath("$.payments[0].amount").value("60.000"))
        .andExpect(jsonPath("$.payments[0].remainingAfter").value("200.000"))
        .andExpect(jsonPath("$.payments[0].first").value(true));
  }

  @Test
  void anInvoiceWithoutAFirstPaymentHasNoReceipts() throws Exception {
    create(key(), NONE).andExpect(status().isCreated());

    read(only("id", "invoices"))
        .andExpect(jsonPath("$.status").value("UNPAID"))
        .andExpect(jsonPath("$.paid").value("0.000"))
        .andExpect(jsonPath("$.remaining").value("260.000"))
        .andExpect(jsonPath("$.payments", hasSize(0)));
  }

  // ---- refusals

  /** BR-08: a sale that is paid in full is not a debt. */
  @ParameterizedTest
  @ValueSource(strings = {"260", "260.000", "260.001", "999999999.999"})
  void theTotalOrMoreIsRefused(String amount) throws Exception {
    refused(create(key(), paid(amount, "CASH")), "الدفعة الأولى يجب أن تكون أقل من مجموع الفاتورة");
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "0.000", "-1", "1.0001", "", " ", "x", "1000000000"})
  void whatIsNotAnAmountIsRefused(String amount) throws Exception {
    refused(create(key(), paid(amount, "CASH")), "أدخل دفعة أولى صحيحة، أو اترك الحقل فارغًا");
  }

  @Test
  void aPaymentWithoutAnAmountIsRefusedAndNotSkipped() throws Exception {
    refused(create(key(), "{\"method\": \"CASH\"}"), "أدخل دفعة أولى صحيحة، أو اترك الحقل فارغًا");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"amount\": \"60\"}",
        "{\"amount\": \"60\", \"method\": null}",
        "{\"amount\": \"60\", \"method\": \"CARD\"}"
      })
  void aPaymentWithoutAKnownMethodIsMalformed(String payment) throws Exception {
    create(key(), payment)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    nothingIsSaved();
  }

  // ---- the second permission

  @Test
  void thePaymentNeedsItsOwnPermission() throws Exception {
    can("INVOICES:view", "INVOICES:create", "PAYMENTS:view");
    create(key(), paid("60", "CASH"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    nothingIsSaved();
    create(key(), NONE)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.debtAmount").value("260.000"))
        .andExpect(jsonPath("$.receiptNo").isEmpty());
    assertThat(count("payments")).isZero();

    can("PAYMENTS:view", "PAYMENTS:create");
    create(key(), paid("60", "CASH")).andExpect(status().isForbidden());

    can("INVOICES:view", "INVOICES:create", "PAYMENTS:view", "PAYMENTS:create");
    create(key(), paid("60", "CASH")).andExpect(status().isCreated());
    assertThat(count("payments")).isEqualTo(1);
  }

  // ---- all or nothing

  /** TC-04, NFR-02, NFR-07: PostgreSQL itself refuses each of the three rows. */
  @ParameterizedTest
  @CsvSource({
    "payments, amount <> 60",
    "payment_allocations, amount <> 60",
    "audit_logs, entity_type <> 'PAYMENT'"
  })
  void whenThePaymentFailsThereIsNoInvoice(String table, String check) throws Exception {
    String key = key();
    jdbc.execute(
        "ALTER TABLE %s ADD CONSTRAINT refused CHECK (%s) NOT VALID".formatted(table, check));
    try {
      assertThat(catchThrowable(() -> create(key, paid("60", "CASH")))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE %s DROP CONSTRAINT refused".formatted(table));
    }
    nothingIsSaved();

    create(key, paid("60", "CASH")).andExpect(status().isCreated());
  }

  // ---- the same key again

  @Test
  void theSameRequestAgainReturnsTheSameReceipt() throws Exception {
    String key = key();
    String first = body(create(key, paid("60", "CASH")), 201);
    assertThat(body(create(key, paid("٦٠٫٠", "CASH")), 200)).isEqualTo(first);
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(count("payments")).isEqualTo(1);
    assertThat(count("payment_allocations")).isEqualTo(1);
    assertThat(logs()).isEqualTo("INVOICE,PAYMENT");
  }

  /** The answer was lost. Before the retry the payment was voided and another one was added. */
  @Test
  void laterPaymentsDoNotChangeTheAnswer() throws Exception {
    String key = key();
    String first = body(create(key, paid("60", "CASH")), 201);
    jdbc.update(
        "UPDATE payments SET voided_at = now(), voided_by = ?, void_reason = 'خطأ'", actor.id());
    jdbc.update(
        """
        WITH p AS (
          INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
          VALUES (gen_random_uuid(), ?, 10, 'CLIQ', '2026-12-26', ?) RETURNING id)
        INSERT INTO payment_allocations (payment_id, invoice_id, amount)
        SELECT p.id, ?, 10 FROM p
        """,
        customer,
        actor.id(),
        only("id", "invoices"));

    assertThat(body(create(key, paid("60", "CASH")), 200)).isEqualTo(first);
    assertThat(count("payments")).isEqualTo(2);
  }

  @Test
  void theSameKeyWithAnotherPaymentIsRefused() throws Exception {
    String with = key();
    create(with, paid("60", "CASH")).andExpect(status().isCreated());
    for (String other : List.of(paid("60.001", "CASH"), paid("60", "CLIQ"), NONE)) {
      keyUsed(create(with, other));
    }
    String without = key();
    create(without, NONE).andExpect(status().isCreated());
    keyUsed(create(without, paid("60", "CASH")));

    assertThat(count("invoices")).isEqualTo(2);
    assertThat(count("payments")).isEqualTo(1);
  }

  @Test
  void theSameRequestManyTimesAtOnceSavesOnePayment() throws Exception {
    String key = key();
    Callable<String> request =
        () -> {
          var answer = create(key, paid("60", "CASH")).andReturn().getResponse();
          return answer.getStatus() + answer.getContentAsString();
        };
    List<String> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(6)) {
      for (Future<String> answer :
          threads.invokeAll(Collections.nCopies(6, request), 60, TimeUnit.SECONDS)) {
        answers.add(answer.get());
      }
    }
    assertThat(answers.stream().map(answer -> answer.substring(0, 3)))
        .containsExactlyInAnyOrder("201", "200", "200", "200", "200", "200");
    assertThat(answers.stream().map(answer -> answer.substring(3)).distinct()).hasSize(1);
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(count("payments")).isEqualTo(1);
    assertThat(logs()).isEqualTo("INVOICE,PAYMENT");
  }

  /**
   * BR-18 with a first payment: the question saves neither of the two, the yes saves both, and a
   * repeat asks nothing even after another change of the price.
   */
  @Test
  void aPriceDifferenceIsAskedBeforeThePaymentIsSaved() throws Exception {
    String key = key();
    reprice("260");
    priceDiffers(create(key, paid("60", "CLIQ")), "260.000");
    // The price changed again before the yes arrived
    reprice("270");
    priceDiffers(createConfirmed(key, paid("60", "CLIQ"), "260.000"), "270.000");

    String first = body(createConfirmed(key, paid("60", "CLIQ"), "270.000"), 201);
    assertThat(
            text("SELECT unit_price || '|' || list_price FROM invoice_items ORDER BY id LIMIT 1"))
        .isEqualTo("250.000|270.000");
    assertThat(text("SELECT paid || '|' || remaining FROM invoice_balances"))
        .isEqualTo("60.000|200.000");

    reprice("300");
    assertThat(body(createConfirmed(key, paid("60", "CLIQ"), "270.000"), 200)).isEqualTo(first);
    keyUsed(createConfirmed(key, paid("61", "CLIQ"), "270.000"));
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(count("payments")).isEqualTo(1);
    assertThat(logs()).isEqualTo("INVOICE,PAYMENT");
  }

  // ---- helpers

  private void reprice(String price) {
    jdbc.update("UPDATE products SET default_price = ?::numeric WHERE id = ?", price, phone);
  }

  private void priceDiffers(ResultActions answer, String now) throws Exception {
    answer
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.warning").value("PRICE_DIFFERS"))
        .andExpect(jsonPath("$.data.prices[0].listPrice").value(now));
    nothingIsSaved();
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private static String paid(String amount, String method) {
    return "{\"amount\": \"%s\", \"method\": \"%s\"}".formatted(amount, method);
  }

  /**
   * An invoice of 260.000.
   *
   * @param firstPayment JSON
   */
  private ResultActions create(String key, String firstPayment) throws Exception {
    return send(key, firstPayment, "[]", "");
  }

  /**
   * @param listPrice of the phone, as the page showed it
   */
  private ResultActions createConfirmed(String key, String firstPayment, String listPrice)
      throws Exception {
    return send(key, firstPayment, "[\"PRICE_DIFFERS\"]", listPrice);
  }

  private ResultActions send(String key, String firstPayment, String confirmed, String listPrice)
      throws Exception {
    return mvc.perform(
        post("/api/invoices")
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of())))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"requestKey": "%s", "customerId": %d, "firstPayment": %s,
                 "confirmed": %s, "items": [
                  {"productId": %d, "quantity": 1, "unitPrice": "250", "listPrice": "%s"},
                  {"productId": %d, "quantity": 2, "unitPrice": "5"}]}
                """
                    .formatted(key, customer, firstPayment, confirmed, phone, listPrice, card)));
  }

  private ResultActions read(long invoice) throws Exception {
    return mvc.perform(
            get("/api/invoices/{id}", invoice)
                .with(
                    authentication(
                        UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of()))))
        .andExpect(status().isOk());
  }

  private void can(String... permissions) {
    actor = new CurrentUser(actor.id(), "user", "سارة", Role.CUSTOM, false, List.of(permissions));
  }

  private void refused(ResultActions answer, String message) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors", is(Map.of("firstPayment.amount", message))));
    nothingIsSaved();
  }

  private void nothingIsSaved() {
    for (String table : List.of("invoices", "invoice_items", "payments", "payment_allocations")) {
      assertThat(count(table)).as(table).isZero();
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE user_id = ?", Long.class, actor.id()))
        .isZero();
  }

  private static void keyUsed(ResultActions answer) throws Exception {
    answer.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"));
  }

  private static String body(ResultActions answer, int status) throws Exception {
    return answer.andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
  }

  private long insertProduct(String name, String price) {
    return jdbc.queryForObject(
        """
        INSERT INTO products (category_id, name, default_price)
        SELECT id, ?, ?::numeric FROM categories WHERE NOT is_card ORDER BY id LIMIT 1
        RETURNING id
        """,
        Long.class,
        name,
        price);
  }

  private long only(String column, String table) {
    return jdbc.queryForObject("SELECT " + column + " FROM " + table, Long.class);
  }

  private long count(String table) {
    return only("count(*)", table);
  }

  private String text(String sql, Object... values) {
    return jdbc.queryForObject(sql, String.class, values);
  }

  /** What this user did: nobody can empty the table. */
  private String logs() {
    return text(
        "SELECT string_agg(entity_type, ',' ORDER BY id) FROM audit_logs WHERE user_id = ?",
        actor.id());
  }
}
