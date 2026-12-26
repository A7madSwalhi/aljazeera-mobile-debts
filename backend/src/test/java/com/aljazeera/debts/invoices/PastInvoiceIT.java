package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** The date of an invoice: BR-15 to BR-18, and the stopped customers of BR-09. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PastInvoiceIT {

  /** 23:30 in Amman, so today is the 26th there. */
  private static final Instant NOW = Instant.parse("2026-12-26T20:30:00Z");

  private static final Instant LAST_SECOND = Instant.parse("2026-12-26T20:59:59Z");
  private static final Instant MIDNIGHT = Instant.parse("2026-12-26T21:00:00Z");
  private static final String TODAY = "2026-12-26";
  private static final String FUTURE = "تاريخ الفاتورة لا يمكن أن يكون في المستقبل";

  private static final MovableClock CLOCK = new MovableClock(NOW);

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private CustomerRepository customers;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser owner;
  private CurrentUser seller;
  private CurrentUser actor;
  private long lastProduct;
  private long customer;
  private long phone;

  static Clock clock() {
    return CLOCK;
  }

  @BeforeEach
  void aCustomerAndAProduct() {
    CLOCK.now = NOW;
    owner = insertUser(Role.ADMIN);
    seller = insertUser(Role.CUSTOM, "INVOICES:view", "INVOICES:create", "PAYMENTS:create");
    actor = owner;
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
    customer =
        jdbc.queryForObject(
            "INSERT INTO customers (full_name, phone) VALUES ('سارة حداد', '0790000101') RETURNING id",
            Long.class);
    phone =
        jdbc.queryForObject(
            """
            INSERT INTO products (category_id, name, default_price)
            SELECT id, 'هاتف تجربة', 250 FROM categories WHERE NOT is_card ORDER BY id LIMIT 1
            RETURNING id
            """,
            Long.class);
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

  /**
   * TC-23, BR-18: another price needs no question, and what the product cost then is not known. The
   * due date is before today, but not before the invoice.
   */
  @Test
  void aPastInvoiceKeepsItsDateTheMomentOfEntryAndNoListPrice() throws Exception {
    create(key(), "2025-03-10", "\"dueDate\": \"2025-04-10\"", "170")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.debtAmount").value("170.000"));

    assertThat(text("SELECT invoice_date || '|' || due_date FROM invoices"))
        .isEqualTo("2025-03-10|2025-04-10");
    assertThat(createdAt("invoices")).isEqualTo(NOW);
    assertThat(
            text("SELECT unit_price || '|' || coalesce(list_price::text, '-') FROM invoice_items"))
        .isEqualTo("170.000|-");
    assertThat(
            text(
                """
                SELECT (new_values ->> 'invoiceDate') || '|' || (new_values #>> '{items,0,unitPrice}')
                  || '|' || jsonb_typeof(new_values #> '{items,0,listPrice}')
                FROM audit_logs WHERE entity_type = 'INVOICE' AND entity_id = ?
                """,
                only("id")))
        .isEqualTo("2025-03-10|170.000|null");

    // BR-20
    perform(get("/api/invoices/{id}", only("id")))
        .andExpect(jsonPath("$.invoiceDate").value("2025-03-10"))
        .andExpect(jsonPath("$.items[0].listPrice").isEmpty())
        .andExpect(jsonPath("$.items[0].discount").isEmpty())
        .andExpect(jsonPath("$.discountTotal").isEmpty());
  }

  /** BR-18 stays for today, whether the date was sent or not. */
  @ParameterizedTest
  @ValueSource(strings = {"null", TODAY})
  void anotherPriceIsStillAskedForToday(String date) throws Exception {
    create(key(), date, null, "170")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.warning").value("PRICE_DIFFERS"));
    assertThat(count("invoices")).isZero();
    create(key(), date, null, "250").andExpect(status().isCreated());
    assertThat(text("SELECT list_price::text FROM invoice_items")).isEqualTo("250.000");
  }

  @Test
  void theDueDateIsNotBeforeThePastInvoice() throws Exception {
    refused(
        create(key(), "2025-03-10", "\"dueDate\": \"2025-03-09\"", "170"),
        Map.of("dueDate", "تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة"));
    create(key(), "2025-03-10", "\"dueDate\": \"2025-03-10\"", "170")
        .andExpect(status().isCreated());
  }

  /** The invoice page knows the first payment by the moment of entry, not by its date. */
  @Test
  void theFirstPaymentHasTheDateOfThePastInvoice() throws Exception {
    create(key(), "2025-03-10", FIRST_PAYMENT, "170").andExpect(status().isCreated());

    assertThat(text("SELECT paid_at::text FROM payments")).isEqualTo("2025-03-10");
    assertThat(createdAt("payments")).isEqualTo(NOW).isEqualTo(createdAt("invoices"));
    perform(get("/api/invoices/{id}", only("id")))
        .andExpect(jsonPath("$.remaining").value("110.000"))
        .andExpect(jsonPath("$.payments[0].paidAt").value("2025-03-10"))
        .andExpect(jsonPath("$.payments[0].first").value(true));
  }

  /** BR-16: the older invoice stays open, and what was paid stays where it was. */
  @Test
  void aPastInvoiceDoesNotMoveEarlierPayments() throws Exception {
    create(key(), "2026-06-01", FIRST_PAYMENT, "170").andExpect(status().isCreated());
    long first = only("id");
    String before = allocations();

    create(key(), "2025-03-10", null, "100").andExpect(status().isCreated());

    assertThat(allocations()).isEqualTo(before).isEqualTo(first + "=60.000");
    assertThat(
            text(
                """
                SELECT string_agg(invoice_date || '=' || remaining, ',' ORDER BY invoice_date)
                FROM invoice_balances
                """))
        .isEqualTo("2025-03-10=100.000,2026-06-01=110.000");
  }

  // ---- which dates, and for whom

  /** TC-24, BR-15: the day changes in Amman three hours before it does in UTC. */
  @Test
  void aFutureDateIsRefusedOnBothSidesOfMidnight() throws Exception {
    CLOCK.now = LAST_SECOND;
    refused(create(key(), "2026-12-27", null, "250"), Map.of("invoiceDate", FUTURE));

    CLOCK.now = MIDNIGHT;
    refused(create(key(), "2026-12-28", null, "250"), Map.of("invoiceDate", FUTURE));
    create(key(), "2026-12-27", null, "250").andExpect(status().isCreated());
    assertThat(createdAt("invoices")).isEqualTo(MIDNIGHT);
  }

  @Test
  void aYearOfTwoDigitsIsRefused() throws Exception {
    refused(
        create(key(), "0026-12-25", null, "250"),
        Map.of("invoiceDate", "اكتب سنة التاريخ بأربعة أرقام، مثل 2026"));
  }

  /** TC-25, BR-17, and the same for a first payment. */
  @Test
  void aPastDateIsForAnAdminOnly() throws Exception {
    actor = seller;
    forbidden(create(key(), "2026-12-25", null, "250"));
    forbidden(create(key(), "2025-03-10", FIRST_PAYMENT, "250"));
    refused(create(key(), "2026-12-27", null, "250"), Map.of("invoiceDate", FUTURE));
  }

  /**
   * Another user may name today, but then the day must still be the same. Without a date, as the
   * page sends it, the invoice is of the day on which it arrives.
   */
  @Test
  void anotherUserSellsTodayOnBothSidesOfMidnight() throws Exception {
    actor = seller;
    CLOCK.now = LAST_SECOND;
    create(key(), TODAY, null, "250").andExpect(status().isCreated());

    emptyTheInvoices();
    CLOCK.now = MIDNIGHT;
    forbidden(create(key(), TODAY, null, "250"));
    create(key(), null, null, "250").andExpect(status().isCreated());
    assertThat(text("SELECT invoice_date::text FROM invoices")).isEqualTo("2026-12-27");
  }

  /** The day is read after the lock, and not when the request arrived. */
  @Test
  void theDayMayEndWhileTheRequestWaits() throws Exception {
    actor = seller;
    CLOCK.now = LAST_SECOND;
    forbidden(
        whileCustomerIsLocked(() -> CLOCK.now = MIDNIGHT, () -> create(key(), TODAY, null, "250")));
  }

  // ---- the same key again

  @Test
  void theDateIsPartOfTheContent() throws Exception {
    String key = key();
    String first = body(create(key, "2025-03-10", null, "250"), 201);
    assertThat(body(create(key, "2025-03-10", null, "250"), 200)).isEqualTo(first);

    keyUsed(create(key, "2025-03-11", null, "250"));
    keyUsed(create(key, TODAY, null, "250"));
    keyUsed(create(key, null, null, "250"));
    assertThat(count("invoices")).isEqualTo(1);
  }

  /** The answer was lost, and the user tries again after midnight. */
  @Test
  void withoutADateItIsTheDayOfTheFirstSave() throws Exception {
    actor = seller;
    String key = key();
    String first = body(create(key, null, null, "250"), 201);

    CLOCK.now = MIDNIGHT;
    assertThat(body(create(key, null, null, "250"), 200)).isEqualTo(first);
    // It was allowed then, and nothing new is saved
    assertThat(body(create(key, TODAY, null, "250"), 200)).isEqualTo(first);
    keyUsed(create(key, "2026-12-27", null, "250"));
    assertThat(count("invoices")).isEqualTo(1);
  }

  // ---- a stopped customer (BR-09)

  @Test
  void aStoppedCustomerGetsAPastInvoiceAndStaysStopped() throws Exception {
    stopCustomer();
    create(key(), "2026-12-25", FIRST_PAYMENT, "170").andExpect(status().isCreated());
    assertThat(text("SELECT is_active::text FROM customers WHERE id = ?", customer))
        .isEqualTo("false");
  }

  @Test
  void aStoppedCustomerGetsNoInvoiceOfTodayOrLater() throws Exception {
    stopCustomer();
    Map<String, String> error =
        Map.of("customerId", "هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا");
    refused(create(key(), null, null, "250"), error);
    refused(create(key(), TODAY, null, "250"), error);
    refused(
        create(key(), "2026-12-27", null, "250"),
        Map.of("customerId", error.get("customerId"), "invoiceDate", FUTURE));
    actor = seller;
    refused(
        create(key(), null, null, "250"),
        Map.of("customerId", "هذا الزبون موقوف. فعّله أو اختر زبونًا آخر"));
    forbidden(create(key(), "2026-12-25", null, "250"));
  }

  @Test
  void theSameDayIsPastForAStoppedCustomerAfterMidnight() throws Exception {
    stopCustomer();
    CLOCK.now = LAST_SECOND;
    assertThat(code(create(key(), TODAY, null, "250"))).isEqualTo(422);
    CLOCK.now = MIDNIGHT;
    assertThat(code(create(key(), TODAY, null, "250"))).isEqualTo(201);
  }

  @Test
  void aCustomerStoppedWhileThePastInvoiceWaitsStillGetsIt() throws Exception {
    whileCustomerIsLocked(this::stopCustomer, () -> create(key(), "2025-03-10", null, "250"))
        .andExpect(status().isCreated());
  }

  /** BR-13 has no exception for a past date. */
  @Test
  void aStoppedProductIsRefusedInAPastInvoiceToo() throws Exception {
    jdbc.update("UPDATE products SET is_active = false WHERE id = ?", phone);
    refused(
        create(key(), "2025-03-10", null, "170"),
        Map.of("items[0].productId", "هذه السلعة موقوفة. أزلها من الفاتورة"));
  }

  // ---- the correction of a past invoice (BR-10, BR-17)

  @Test
  void onlyAnAdminCorrectsAPastInvoice() throws Exception {
    long wrong = pastInvoice();
    actor = insertUser(Role.CUSTOM, "INVOICES:view", "INVOICES:create", "INVOICES:edit");
    for (String date : new String[] {null, "2025-03-10", TODAY}) {
      correct(wrong, key(), date, "170")
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
    assertThat(text("SELECT voided_at::text FROM invoices")).isNull();

    // Another price than the price of the product, and no question
    actor = owner;
    CLOCK.now = MIDNIGHT;
    correct(wrong, key(), null, "170").andExpect(status().isCreated());
    assertThat(
            text(
                """
                SELECT invoice_date || '|' || total_amount || '|' || coalesce(list_price::text, '-')
                FROM invoices i JOIN invoice_items ON invoice_id = i.id WHERE replaces_id = ?
                """,
                wrong))
        .isEqualTo("2025-03-10|170.000|-");
    assertThat(
            jdbc.queryForObject(
                    "SELECT created_at FROM invoices WHERE replaces_id = ?",
                    java.sql.Timestamp.class,
                    wrong)
                .toInstant())
        .isEqualTo(MIDNIGHT);
  }

  /** Another date is refused, and not lost silently. */
  @Test
  void aCorrectionDoesNotMoveTheInvoice() throws Exception {
    long wrong = pastInvoice();
    for (String date : List.of("2025-03-11", TODAY, "2026-12-27")) {
      correct(wrong, key(), date, "170")
          .andExpect(status().isUnprocessableContent())
          .andExpect(
              jsonPath(
                  "$.errors",
                  is(
                      Map.of(
                          "invoiceDate",
                          "لا يتغير تاريخ الفاتورة في التصحيح. ألغِ الفاتورة وسجّل فاتورة جديدة"
                              + " بالتاريخ الصحيح"))));
    }
    assertThat(text("SELECT voided_at::text FROM invoices")).isNull();
    correct(wrong, key(), "2025-03-10", "170").andExpect(status().isCreated());
  }

  @Test
  void theSameCorrectionAgainReturnsTheFirstReplacement() throws Exception {
    long wrong = pastInvoice();
    String key = key();
    String first = body(correct(wrong, key, null, "170"), 201);
    CLOCK.now = MIDNIGHT;
    assertThat(body(correct(wrong, key, null, "170"), 200)).isEqualTo(first);
    assertThat(body(correct(wrong, key, "2025-03-10", "170"), 200)).isEqualTo(first);
    keyUsed(correct(wrong, key, "2025-03-11", "170"));
    assertThat(count("invoices")).isEqualTo(2);
  }

  // ---- helpers

  private long pastInvoice() throws Exception {
    create(key(), "2025-03-10", null, "250").andExpect(status().isCreated());
    return only("id");
  }

  private ResultActions correct(long wrong, String key, String date, String price)
      throws Exception {
    return perform(
        post("/api/invoices/{id}/correct", wrong)
            .content(
                "{\"reason\": \"خطأ في السعر\", \"replacement\": %s}"
                    .formatted(sale(key, date, null, price))));
  }

  private static final String FIRST_PAYMENT =
      "\"firstPayment\": {\"amount\": \"60\", \"method\": \"CASH\"}";

  private static String key() {
    return UUID.randomUUID().toString();
  }

  /**
   * @param date null leaves it out, and "null" sends a null
   * @param more another field as JSON, or null
   */
  private String sale(String key, String date, String more, String price) {
    String sentDate =
        date == null
            ? ""
            : "\"invoiceDate\": %s,".formatted(date.equals("null") ? date : "\"" + date + "\"");
    return """
    {"requestKey": "%s", "customerId": %d, %s %s
     "items": [{"productId": %d, "quantity": 1, "unitPrice": "%s"}]}
    """
        .formatted(key, customer, sentDate, more == null ? "" : more + ",", phone, price);
  }

  private ResultActions create(String key, String date, String more, String price)
      throws Exception {
    return perform(post("/api/invoices").content(sale(key, date, more, price)));
  }

  private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(
        request
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of())))
            .contentType(MediaType.APPLICATION_JSON));
  }

  private void refused(ResultActions answer, Map<String, String> errors) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors", is(errors)));
    assertThat(count("invoices")).isZero();
  }

  private void forbidden(ResultActions answer) throws Exception {
    answer.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    assertThat(count("invoices")).isZero();
    assertThat(count("payments")).isZero();
  }

  private static void keyUsed(ResultActions answer) throws Exception {
    answer.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"));
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private static String body(ResultActions answer, int status) throws Exception {
    return answer.andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
  }

  private interface Request {
    ResultActions send() throws Exception;
  }

  /**
   * @param change happens while the request waits for the customer
   */
  private ResultActions whileCustomerIsLocked(Runnable change, Request request) throws Exception {
    try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
      Future<ResultActions> answer =
          tx.execute(status -> {
            customers.findByIdForUpdate(customer);
            Future<ResultActions> waiting = thread.submit(request::send);
            waitUntilBlocked();
            change.run();
            return waiting;
          });
      return answer.get(20, TimeUnit.SECONDS);
    }
  }

  private void waitUntilBlocked() {
    Instant limit = Instant.now().plus(Duration.ofSeconds(20));
    while (count("pg_locks WHERE NOT granted") == 0) {
      assertThat(Instant.now()).as("the request did not wait").isBefore(limit);
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private void stopCustomer() {
    jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", customer);
  }

  private void emptyTheInvoices() {
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
  }

  private CurrentUser insertUser(Role role, String... permissions) {
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES (?, '-', 'سارة', ?, false) RETURNING id
            """,
            Long.class,
            UUID.randomUUID().toString().substring(0, 30),
            role.name());
    return new CurrentUser(id, "user", "سارة", role, false, List.of(permissions));
  }

  private String allocations() {
    return text("SELECT string_agg(invoice_id || '=' || amount, ',') FROM payment_allocations");
  }

  private Instant createdAt(String table) {
    return jdbc.queryForObject("SELECT created_at FROM " + table, java.sql.Timestamp.class)
        .toInstant();
  }

  private String text(String sql, Object... values) {
    return jdbc.queryForObject(sql, String.class, values);
  }

  private long only(String column) {
    return jdbc.queryForObject("SELECT " + column + " FROM invoices", Long.class);
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }
}
