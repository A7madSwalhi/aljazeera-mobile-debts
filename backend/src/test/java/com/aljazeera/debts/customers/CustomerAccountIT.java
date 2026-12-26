package com.aljazeera.debts.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** The account of a customer and its statement (FR-09, UC-07) on a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CustomerAccountIT {

  private static final Instant NOW = Instant.parse("2026-12-26T08:00:00Z");
  private static final LocalDate TODAY = LocalDate.parse("2026-12-26");
  private static final MovableClock CLOCK = new MovableClock(NOW);

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private CurrentUser admin;
  private long customer;
  private long lastProduct;
  private long phone;
  private long card;

  static Clock clock() {
    return CLOCK;
  }

  @BeforeEach
  void aCustomer() {
    CLOCK.now = NOW;
    admin = insertUser(Role.ADMIN);
    customer = insertCustomer("محمد العلي");
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
    phone = insertProduct("هاتف تجربة", "250");
    card = insertProduct("شاحن تجربة", "5");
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

  // ---- the example of docs/02-requirements/business-rules.md

  @Test
  void theStatementHasTheBalanceAfterEveryMovement() throws Exception {
    long invoice = sell(null, "60", line(phone, 1, "250"), line(card, 2, "5"));
    CLOCK.now = NOW.plusSeconds(60);
    pay("50", null);
    pay("150", null);

    assertThat(statement(customer))
        .containsExactly(
            "SALE|2026-12-26|260.000|260.000",
            "FIRST_PAYMENT|2026-12-26|60.000|200.000",
            "PAYMENT|2026-12-26|50.000|150.000",
            "PAYMENT|2026-12-26|150.000|0.000");
    account(admin, "")
        .andExpect(jsonPath("$.id").value(customer))
        .andExpect(jsonPath("$.fullName").value("محمد العلي"))
        .andExpect(jsonPath("$.phone").value("0790000101"))
        .andExpect(jsonPath("$.address").isEmpty())
        .andExpect(jsonPath("$.active").value(true))
        .andExpect(jsonPath("$.remaining").value("0.000"))
        .andExpect(jsonPath("$.invoiced").value("260.000"))
        .andExpect(jsonPath("$.paid").value("260.000"))
        .andExpect(jsonPath("$.statement.items[0].id").value(invoice));
  }

  /** TC-23. The day of the sale decides, not the moment of the entry. */
  @Test
  void aPastDateHasItsOldPlace() throws Exception {
    sell(null, null, line(phone, 1, "250"));
    CLOCK.now = NOW.plusSeconds(60);
    sell("2025-03-10", null, line(card, 1, "40"));
    oldDebt("30", "2025-03-10", "صفحة 12");
    CLOCK.now = NOW.plusSeconds(120);
    pay("20", "2025-04-01");

    assertThat(statement(customer))
        .containsExactly(
            "SALE|2025-03-10|40.000|40.000",
            "OPENING_BALANCE|2025-03-10|30.000|70.000",
            "PAYMENT|2025-04-01|20.000|50.000",
            "SALE|2026-12-26|250.000|300.000");
  }

  @Test
  void theInvoicesAndPaymentsShowTheLatestFirst() throws Exception {
    long old = oldDebt("30", "2025-03-10", "صفحة 12");
    long sale = sell(null, null, line(phone, 1, "240"), line(card, 2, "5"));
    CLOCK.now = NOW.plusSeconds(60);
    long payment = pay("100", null);

    account(admin, "")
        .andExpect(jsonPath("$.invoices.total").value(2))
        .andExpect(jsonPath("$.invoices.items[0].id").value(sale))
        .andExpect(jsonPath("$.invoices.items[0].type").value("SALE"))
        .andExpect(jsonPath("$.invoices.items[0].status").value("PARTIALLY_PAID"))
        .andExpect(jsonPath("$.invoices.items[0].invoiceDate").value("2026-12-26"))
        .andExpect(jsonPath("$.invoices.items[0].totalAmount").value("250.000"))
        .andExpect(jsonPath("$.invoices.items[0].remaining").value("180.000"))
        .andExpect(jsonPath("$.invoices.items[0].items[0]").value("هاتف تجربة"))
        .andExpect(jsonPath("$.invoices.items[0].items[1]").value("شاحن تجربة"))
        .andExpect(jsonPath("$.invoices.items[0].discounted").value(true))
        .andExpect(jsonPath("$.invoices.items[0].notes").isEmpty())
        .andExpect(jsonPath("$.invoices.items[0].voidReason").isEmpty())
        .andExpect(jsonPath("$.invoices.items[1].id").value(old))
        .andExpect(jsonPath("$.invoices.items[1].type").value("OPENING_BALANCE"))
        .andExpect(jsonPath("$.invoices.items[1].status").value("PAID"))
        .andExpect(jsonPath("$.invoices.items[1].items").isEmpty())
        .andExpect(jsonPath("$.invoices.items[1].discounted").value(false))
        .andExpect(jsonPath("$.invoices.items[1].notes").value("صفحة 12"))
        .andExpect(jsonPath("$.payments.total").value(1))
        .andExpect(jsonPath("$.payments.items[0].id").value(payment))
        .andExpect(jsonPath("$.payments.items[0].method").value("CASH"))
        .andExpect(jsonPath("$.payments.items[0].paidAt").value("2026-12-26"))
        .andExpect(jsonPath("$.payments.items[0].amount").value("100.000"))
        .andExpect(jsonPath("$.payments.items[0].first").value(false))
        .andExpect(jsonPath("$.payments.items[0].allocations.length()").value(2))
        .andExpect(jsonPath("$.payments.items[0].allocations[0].invoiceId").value(old))
        .andExpect(jsonPath("$.payments.items[0].allocations[0].type").value("OPENING_BALANCE"))
        .andExpect(jsonPath("$.payments.items[0].allocations[0].amount").value("30.000"))
        .andExpect(jsonPath("$.payments.items[0].allocations[1].invoiceId").value(sale))
        .andExpect(jsonPath("$.payments.items[0].allocations[1].amount").value("70.000"));
  }

  // ---- voided and corrected

  @Test
  void aVoidedMovementStaysAndChangesNoBalance() throws Exception {
    long invoice = sell(null, null, line(phone, 1, "250"));
    CLOCK.now = NOW.plusSeconds(60);
    long wrong = sell(null, null, line(card, 1, "40"));
    CLOCK.now = NOW.plusSeconds(120);
    long payment = pay("50", null);
    CLOCK.now = NOW.plusSeconds(180);
    pay("10", null);
    change("/api/invoices/" + wrong + "/void", "{\"reason\": \"مكررة\"}");
    change("/api/payments/" + payment + "/void", "{\"reason\": \"خطأ\"}");

    assertThat(statement(customer))
        .containsExactly(
            "SALE|2026-12-26|250.000|250.000",
            "SALE|2026-12-26|40.000|250.000|مكررة",
            "PAYMENT|2026-12-26|50.000|250.000|خطأ",
            "PAYMENT|2026-12-26|10.000|240.000");
    account(admin, "")
        .andExpect(jsonPath("$.remaining").value("240.000"))
        .andExpect(jsonPath("$.invoiced").value("250.000"))
        .andExpect(jsonPath("$.paid").value("10.000"))
        .andExpect(jsonPath("$.invoices.items[0].id").value(wrong))
        .andExpect(jsonPath("$.invoices.items[0].status").value("VOIDED"))
        .andExpect(jsonPath("$.invoices.items[0].remaining").isEmpty())
        .andExpect(jsonPath("$.invoices.items[0].voidReason").value("مكررة"))
        .andExpect(jsonPath("$.invoices.items[1].id").value(invoice))
        .andExpect(jsonPath("$.payments.items[1].id").value(payment))
        .andExpect(jsonPath("$.payments.items[1].voidReason").value("خطأ"))
        .andExpect(jsonPath("$.payments.items[1].replacement").isEmpty());
  }

  @Test
  void bothSidesOfACorrectionNameEachOther() throws Exception {
    // An invoice and a payment with the same id are not mixed up
    for (String table : List.of("invoices", "payments")) {
      jdbc.queryForObject(
          "SELECT setval(pg_get_serial_sequence(?, 'id'), 1000000)", Long.class, table);
    }
    long invoice = sell(null, "50", line(phone, 1, "250"));
    long first = id("SELECT max(id) FROM payments");
    CLOCK.now = NOW.plusSeconds(60);
    correctPayment(first, "5");
    long right = id("SELECT max(id) FROM payments");
    long wrong = sell(null, null, line(card, 2, "5"));
    CLOCK.now = NOW.plusSeconds(120);
    correctInvoice(wrong, line(card, 1, "5"));
    long corrected = id("SELECT max(id) FROM invoices");

    String of = "$.statement.items[?(@.id == %d && @.type == '%s')].";
    account(admin, "")
        .andExpect(jsonPath("$.remaining").value("250.000"))
        .andExpect(
            jsonPath(of.formatted(first, "FIRST_PAYMENT") + "replacement.id").value((int) right))
        .andExpect(
            jsonPath(of.formatted(right, "PAYMENT") + "replaces.number")
                .value(number("payments", first)))
        .andExpect(
            jsonPath(of.formatted(right, "PAYMENT") + "replacement").value(contains(nullValue())))
        .andExpect(
            jsonPath(of.formatted(wrong, "SALE") + "replacement.number")
                .value(number("invoices", corrected)))
        .andExpect(jsonPath(of.formatted(corrected, "SALE") + "replaces.id").value((int) wrong))
        .andExpect(jsonPath("$.payments.items[0].replaces.id").value(first))
        .andExpect(jsonPath("$.payments.items[1].replacement.id").value(right))
        .andExpect(jsonPath("$.payments.items[1].first").value(true))
        .andExpect(jsonPath("$.payments.items[1].allocations[0].invoiceId").value(invoice))
        .andExpect(jsonPath("$.invoices.items[0].replaces.id").value(wrong))
        .andExpect(jsonPath("$.invoices.items[1].replacement.id").value(corrected));
  }

  // ---- pages

  /** Without a page the statement opens at its end, where the balance of today is. */
  @ParameterizedTest
  @CsvSource({"'',2,1", "statementPage=0,0,3", "statementPage=1,1,3", "statementPage=9,9,0"})
  void theStatementHasPages(String page, int number, int lines) throws Exception {
    for (int i = 0; i < 7; i++) {
      sell(null, null, line(card, 1, "5"));
      CLOCK.now = CLOCK.now.plusSeconds(60);
    }
    account(admin, "size=3&" + page)
        .andExpect(jsonPath("$.statement.page").value(number))
        .andExpect(jsonPath("$.statement.size").value(3))
        .andExpect(jsonPath("$.statement.total").value(7))
        .andExpect(jsonPath("$.statement.items.length()").value(lines))
        .andExpect(jsonPath("$.invoices.page").value(0))
        .andExpect(jsonPath("$.invoices.items.length()").value(3))
        .andExpect(jsonPath("$.remaining").value("35.000"));
    if (lines > 0) {
      account(admin, "size=3&" + page)
          .andExpect(
              jsonPath("$.statement.items[0].balanceAfter").value((number * 3 + 1) * 5 + ".000"));
    }
    account(admin, "size=3&invoicesPage=2")
        .andExpect(jsonPath("$.invoices.items.length()").value(1));
    account(admin, "size=3&paymentsPage=2").andExpect(jsonPath("$.payments.items").isEmpty());
  }

  @Test
  void aCustomerWithoutMovementsHasAnEmptyStatement() throws Exception {
    account(admin, "")
        .andExpect(jsonPath("$.remaining").value("0.000"))
        .andExpect(jsonPath("$.invoiced").value("0.000"))
        .andExpect(jsonPath("$.statement.items").isEmpty())
        .andExpect(jsonPath("$.statement.page").value(0));
  }

  // ---- who sees what

  @ParameterizedTest
  @CsvSource({
    "CUSTOMERS:view,false,false",
    "CUSTOMERS:view INVOICES:view,true,false",
    "CUSTOMERS:view PAYMENTS:view,false,true",
    "CUSTOMERS:view INVOICES:view PAYMENTS:view,true,true"
  })
  void aClosedSectionStaysClosed(String permissions, boolean invoices, boolean payments)
      throws Exception {
    sell(null, "60", line(phone, 1, "250"));
    CurrentUser user = insertUser(Role.CUSTOM, permissions.split(" "));
    Map<String, Object> answer = JsonPath.read(text(account(user, "")), "$");
    assertThat(answer.get("remaining")).isEqualTo("190.000");
    assertThat(answer.get("invoiced") != null).isEqualTo(invoices);
    assertThat(answer.get("paid") != null).isEqualTo(invoices);
    assertThat(answer.get("invoices") != null).isEqualTo(invoices);
    assertThat(answer.get("payments") != null).isEqualTo(payments);
    assertThat(answer.get("statement") != null).isEqualTo(invoices && payments);
  }

  @Test
  void theCustomersAreClosedWithoutTheirPermission() throws Exception {
    ask(insertUser(Role.CUSTOM, "INVOICES:view", "PAYMENTS:view"), customer, "")
        .andExpect(status().isForbidden());
    account(insertUser(Role.VIEWER), "").andExpect(jsonPath("$.statement.total").value(0));
  }

  @Test
  void anUnknownCustomerIsNotFound() throws Exception {
    ask(admin, customer + 1, "")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
  }

  /** BR-09, and the decision of the owner about old debts. */
  @Test
  void aStoppedCustomerKeepsTheWholeAccount() throws Exception {
    sell(null, null, line(phone, 1, "250"));
    CLOCK.now = NOW.plusSeconds(60);
    pay("250", null);
    change("/api/customers/" + customer + "/status", "{\"active\": false}");
    oldDebt("30", "2025-03-10", null);

    account(insertUser(Role.VIEWER), "")
        .andExpect(jsonPath("$.active").value(false))
        .andExpect(jsonPath("$.remaining").value("30.000"));
    assertThat(statement(customer))
        .containsExactly(
            "OPENING_BALANCE|2025-03-10|30.000|30.000",
            "SALE|2026-12-26|250.000|280.000",
            "PAYMENT|2026-12-26|250.000|30.000");
  }

  // ---- the balances agree

  /**
   * Everything that a shop does, in any order, for many customers. Then the statement, which adds
   * up the movements, must end with what remains, which comes from the shares of the payments.
   */
  @Test
  void theStatementEndsWithWhatRemainsForEveryCustomer() throws Exception {
    Random random = new Random(30);
    Map<String, Integer> done = new HashMap<>();
    List<Long> all = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      customer = insertCustomer("زبون " + i);
      all.add(customer);
      for (int step = 0; step < 30; step++) {
        // Often in the same moment, so that the fixed order counts too
        CLOCK.now = CLOCK.now.plusSeconds(random.nextInt(3) * 7L);
        String action = doSomething(random);
        if (action != null) {
          done.merge(action, 1, Integer::sum);
        }
      }
    }
    assertThat(done.keySet())
        .containsExactlyInAnyOrder(
            "sale",
            "first payment",
            "past sale",
            "old debt",
            "payment",
            "past payment",
            "chosen",
            "void invoice",
            "void payment",
            "correct invoice",
            "correct payment");
    assertThat(done.values()).allMatch(count -> count >= 5, done.toString());
    assertThat(
            id(
                "SELECT count(*) FROM (SELECT payment_id FROM payment_allocations"
                    + " GROUP BY payment_id HAVING count(*) > 1) several"))
        .isGreaterThan(10);

    for (long one : all) {
      assertStatementAgrees(one);
    }
  }

  private void assertStatementAgrees(long one) throws Exception {
    List<Map<String, Object>> lines = new ArrayList<>();
    Map<String, Object> account;
    int page = 0;
    do {
      account = JsonPath.read(text(ask(admin, one, "size=7&statementPage=" + page++)), "$");
      lines.addAll(JsonPath.read(account, "$.statement.items"));
    } while (lines.size() < (int) JsonPath.read(account, "$.statement.total"));
    assertThat(lines)
        .hasSize(
            (int)
                (id("SELECT count(*) FROM invoices WHERE customer_id = " + one)
                    + id("SELECT count(*) FROM payments WHERE customer_id = " + one)));

    BigDecimal balance = new BigDecimal("0.000");
    String day = "";
    for (Map<String, Object> line : lines) {
      BigDecimal amount = new BigDecimal((String) line.get("amount"));
      boolean isPayment = ((String) line.get("type")).endsWith("PAYMENT");
      if (line.get("voidReason") == null) {
        balance = isPayment ? balance.subtract(amount) : balance.add(amount);
      }
      assertThat((String) line.get("balanceAfter")).isEqualTo(balance.toPlainString());
      // An invoice is always above its payments (BR-16)
      assertThat(balance.signum()).isNotNegative();
      assertThat((String) line.get("date")).isGreaterThanOrEqualTo(day);
      day = (String) line.get("date");
    }
    assertThat(account.get("remaining"))
        .isEqualTo(balance.toPlainString())
        .isEqualTo(
            jdbc.queryForObject(
                "SELECT coalesce(sum(remaining), 0)::numeric(12,3)::text FROM invoice_balances"
                    + " WHERE customer_id = ?",
                String.class,
                one));
  }

  /** What was done, or null if the rules refused it. */
  private String doSomething(Random random) throws Exception {
    String amount = (1 + random.nextInt(60)) + "." + random.nextInt(1000);
    String past = TODAY.minusDays(1 + random.nextInt(40)).toString();
    long invoice = any("invoices", random);
    long payment = any("payments", random);
    return switch (random.nextInt(14)) {
      case 0, 1 -> trySell("sale", null, null, amount);
      case 2 -> trySell("first payment", null, "0.750", amount);
      case 3, 4 -> trySell("past sale", past, random.nextBoolean() ? "0.5" : null, amount);
      case 5 -> done("old debt", postDebt(amount, past, null));
      case 6, 7 -> done("payment", postPayment(amount, null, null));
      case 8, 9 -> done("past payment", postPayment(amount, past, null));
      case 10 -> done("chosen", postPayment(amount, null, invoice));
      case 11 ->
          random.nextBoolean()
              ? done("void invoice", send("/api/invoices/" + invoice + "/void", REASON))
              : done("correct invoice", postCorrection(invoice, line(card, 3, amount)));
      case 12 -> done("void payment", send("/api/payments/" + payment + "/void", REASON));
      default -> done("correct payment", postCorrection(payment, amount));
    };
  }

  private String trySell(String name, String day, String first, String price) throws Exception {
    return done(name, postSale(day, first, line(phone, 1, price), line(card, 2, "3")));
  }

  private static String done(String name, ResultActions answer) {
    int status = answer.andReturn().getResponse().getStatus();
    assertThat(status).as(name).isIn(200, 201, 404, 409, 422);
    return status < 300 ? name : null;
  }

  private long any(String table, Random random) {
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM %s WHERE customer_id = ? AND voided_at IS NULL ORDER BY id"
                .formatted(table),
            Long.class,
            customer);
    return ids.isEmpty() ? 0 : ids.get(random.nextInt(ids.size()));
  }

  /**
   * Two readings at two moments would give a statement without the payment of the balance above.
   */
  @Test
  void theStatementAndTheBalanceAreFromOneMoment() throws Exception {
    sell(null, null, line(phone, 1, "250"));
    AtomicBoolean isOpen = new AtomicBoolean(true);
    try (ExecutorService cashier = Executors.newSingleThreadExecutor()) {
      Future<Integer> paying =
          cashier.submit(() -> {
            int payments = 0;
            while (isOpen.get()) {
              payments +=
                  jdbc.update(
                      """
                      WITH paid AS (
                        INSERT INTO payments (request_key, customer_id, amount, method, paid_at,
                          created_by)
                        VALUES (gen_random_uuid(), ?, 0.001, 'CASH', '2026-12-26', ?) RETURNING id)
                      INSERT INTO payment_allocations (payment_id, invoice_id, amount)
                      SELECT paid.id, i.id, 0.001 FROM paid, invoices i WHERE i.customer_id = ?
                      """,
                      customer,
                      admin.id(),
                      customer);
            }
            return payments;
          });
      try {
        for (int reading = 0; reading < 60; reading++) {
          Map<String, Object> account = JsonPath.read(text(account(admin, "")), "$");
          List<String> balances = JsonPath.read(account, "$.statement.items[*].balanceAfter");
          assertThat(account.get("remaining"))
              .isEqualTo(balances.getLast())
              .isEqualTo(JsonPath.read(account, "$.invoices.items[0].remaining"));
          assertThat((int) JsonPath.read(account, "$.statement.total"))
              .isEqualTo((int) JsonPath.read(account, "$.payments.total") + 1);
        }
      } finally {
        isOpen.set(false);
      }
      assertThat(paying.get()).isGreaterThan(60);
    }
  }

  // ---- requests

  private static final String REASON = "{\"reason\": \"خطأ\"}";

  private ResultActions account(CurrentUser user, String query) throws Exception {
    return ask(user, customer, query).andExpect(status().isOk());
  }

  private ResultActions ask(CurrentUser user, long id, String query) throws Exception {
    return mvc.perform(get("/api/customers/" + id + "?" + query).with(authentication(login(user))));
  }

  /** TYPE|date|amount|balance, and |reason for a voided line. */
  private List<String> statement(long id) throws Exception {
    List<Map<String, Object>> lines = JsonPath.read(text(ask(admin, id, "")), "$.statement.items");
    return lines.stream()
        .map(line ->
            List.of("type", "date", "amount", "balanceAfter", "voidReason").stream()
                .map(line::get)
                .filter(value -> value != null)
                .map(Object::toString)
                .collect(Collectors.joining("|")))
        .toList();
  }

  private static String line(long product, int quantity, String price) {
    return "{\"productId\": %d, \"quantity\": %d, \"unitPrice\": \"%s\"}"
        .formatted(product, quantity, price);
  }

  private String sale(String day, String first, String... lines) {
    return """
    {"requestKey": "%s", "customerId": %d, "invoiceDate": %s, "firstPayment": %s,
     "confirmed": ["PRICE_DIFFERS"], "items": [%s]}
    """
        .formatted(
            UUID.randomUUID(),
            customer,
            quoted(day),
            first == null ? null : "{\"amount\": \"%s\", \"method\": \"CASH\"}".formatted(first),
            String.join(",", lines));
  }

  private ResultActions postSale(String day, String first, String... lines) throws Exception {
    ResultActions answer = send("/api/invoices", sale(day, first, lines));
    return withPrices(answer, "/api/invoices", sale(day, first, lines));
  }

  /** The question about a price wants the current prices back with the lines. */
  private ResultActions withPrices(ResultActions answer, String path, String request)
      throws Exception {
    if (!text(answer).contains("PRICE_DIFFERS")) {
      return answer;
    }
    return send(
        path,
        request
            .replace("\"productId\": " + phone, "\"listPrice\": \"250\", \"productId\": " + phone)
            .replace("\"productId\": " + card, "\"listPrice\": \"5\", \"productId\": " + card));
  }

  private long sell(String day, String first, String... lines) throws Exception {
    return saved(postSale(day, first, lines));
  }

  private ResultActions postDebt(String amount, String day, String notes) throws Exception {
    return send(
        "/api/customers/" + customer + "/opening-balances",
        "{\"requestKey\": \"%s\", \"amount\": \"%s\", \"date\": \"%s\", \"notes\": %s}"
            .formatted(UUID.randomUUID(), amount, day, quoted(notes)));
  }

  private long oldDebt(String amount, String day, String notes) throws Exception {
    return saved(postDebt(amount, day, notes));
  }

  private ResultActions postPayment(String amount, String day, Long invoice) throws Exception {
    return reviewed(
        "/api/payments",
        """
        {"requestKey": "%s", "customerId": %d, "amount": "%s", "method": "CASH", "paidAt": %s,
         "invoiceIds": %s}
        """
            .formatted(
                UUID.randomUUID(),
                customer,
                amount,
                quoted(day),
                invoice == null ? null : "[" + invoice + "]"));
  }

  private long pay(String amount, String day) throws Exception {
    return saved(postPayment(amount, day, null));
  }

  private ResultActions postCorrection(long payment, String amount) throws Exception {
    if (amount.startsWith("{")) {
      String request =
          "{\"reason\": \"خطأ\", \"replacement\": %s}".formatted(sale(null, null, amount));
      String path = "/api/invoices/" + payment + "/correct";
      return withPrices(send(path, request), path, request);
    }
    return reviewed(
        "/api/payments/" + payment + "/correct",
        "{\"requestKey\": \"%s\", \"amount\": \"%s\", \"reason\": \"خطأ\"}"
            .formatted(UUID.randomUUID(), amount));
  }

  private void correctPayment(long payment, String amount) throws Exception {
    saved(postCorrection(payment, amount));
  }

  private void correctInvoice(long invoice, String line) throws Exception {
    saved(postCorrection(invoice, line));
  }

  /** The preview first, and then the same request with what it showed. */
  private ResultActions reviewed(String path, String request) throws Exception {
    ResultActions preview = send(path + "/preview", request);
    if (preview.andReturn().getResponse().getStatus() != 200) {
      return preview;
    }
    Map<String, Object> shown = JsonPath.read(text(preview), "$");
    List<Map<String, Object>> shares = JsonPath.read(shown, "$.allocations");
    Map<String, Object> similar = JsonPath.read(shown, "$.similarPayment");
    return send(
        path,
        request.strip().replaceFirst("}$", "")
            + """
            , "reviewed": {"paidAt": "%s", "balance": "%s", "allocations": [%s],
             "similarReceiptNo": %s}, "confirmed": ["SIMILAR_PAYMENT"]}
            """
                .formatted(
                    shown.get("paidAt"),
                    shown.get("balanceBefore"),
                    shares.stream()
                        .map(share ->
                            "{\"invoiceId\": %s, \"amount\": \"%s\"}"
                                .formatted(share.get("invoiceId"), share.get("amount")))
                        .collect(Collectors.joining(",")),
                    similar == null ? null : similar.get("receiptNo")));
  }

  private void change(String path, String request) throws Exception {
    send(path, request).andExpect(status().is2xxSuccessful());
  }

  private static long saved(ResultActions answer) throws Exception {
    return JsonPath.<Number>read(text(answer.andExpect(status().isCreated())), "$.id").longValue();
  }

  private ResultActions send(String path, String body) throws Exception {
    return mvc.perform(
        post(path)
            .with(authentication(login(admin)))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String text(ResultActions answer) {
    MockHttpServletResponse response = answer.andReturn().getResponse();
    return new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
  }

  private static String quoted(String value) {
    return value == null ? null : "\"" + value + "\"";
  }

  private static UsernamePasswordAuthenticationToken login(CurrentUser user) {
    return UsernamePasswordAuthenticationToken.authenticated(user, null, List.of());
  }

  // ---- rows

  private long id(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  private int number(String table, long id) {
    return jdbc.queryForObject(
        "SELECT %s FROM %s WHERE id = ?"
            .formatted(table.equals("payments") ? "receipt_no" : "invoice_no", table),
        Integer.class,
        id);
  }

  private long insertCustomer(String name) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, '0790000101') RETURNING id",
        Long.class,
        name);
  }

  private long insertProduct(String name, String price) {
    return jdbc.queryForObject(
        """
        INSERT INTO products (category_id, name, default_price)
        VALUES ((SELECT min(id) FROM categories WHERE NOT is_card), ?, ?::numeric) RETURNING id
        """,
        Long.class,
        name,
        price);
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
}
