package com.aljazeera.debts.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** What the user accepts before a payment is saved, and the question of BR-11 (S-28). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentReviewIT {

  /** 23:50 in Amman. */
  private static final Instant NOW = Instant.parse("2026-12-26T20:50:00Z");

  private static final MovableClock CLOCK = new MovableClock(NOW);
  private static final String SAVE = "/api/payments";
  private static final String PREVIEW = "/api/payments/preview";

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private CustomerRepository customers;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser admin;
  private CurrentUser cashier;
  private long customer;

  /** 40.000 of 15/11 and 110.000 of 01/12, as in the design. */
  private long older;

  private long newer;

  static Clock clock() {
    return CLOCK;
  }

  @BeforeEach
  void aCustomerWithTwoInvoices() {
    CLOCK.now = NOW;
    admin = insertUser(Role.ADMIN);
    cashier = insertUser(Role.CUSTOM, "PAYMENTS:view", "PAYMENTS:create");
    customer = insertCustomer("محمد العلي");
    newer = insertInvoice(customer, "2026-12-01", "110");
    older = insertInvoice(customer, "2026-11-15", "40");
  }

  @AfterEach
  void removeAll() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
  }

  // ---- the preview

  @Test
  void thePreviewShowsWhatTheSaveDoesAndSavesNothing() throws Exception {
    long logs = count("audit_logs");
    String receipts = text("SELECT last_value::text || is_called FROM receipt_no_seq");
    String shares =
        """
        [{"invoiceId": %d, "invoiceNo": %d, "type": "SALE", "amount": "40.000"},
         {"invoiceId": %d, "invoiceNo": %d, "type": "SALE", "amount": "10.000"}]
        """
            .formatted(older, invoiceNo(older), newer, invoiceNo(newer));
    String request = request("٥٠");
    ResultActions preview =
        send(PREVIEW, request, admin)
            .andExpect(status().isOk())
            .andExpect(
                content()
                    .json(
                        """
                        {"customerName": "محمد العلي", "amount": "50.000", "paidAt": "2026-12-26",
                         "balanceBefore": "150.000", "balanceAfter": "100.000",
                         "allocations": %s, "similarPayment": null}
                        """
                            .formatted(shares),
                        JsonCompareMode.STRICT));
    assertThat(count("payments") + count("payment_allocations")).isZero();
    assertThat(count("audit_logs")).isEqualTo(logs);
    assertThat(text("SELECT last_value::text || is_called FROM receipt_no_seq"))
        .isEqualTo(receipts);

    send(SAVE, accepting(request, preview), admin)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.customerBalance").value("100.000"))
        .andExpect(content().json("{\"allocations\": %s}".formatted(shares)));
  }

  /** BR-19. The balance is still the one of the customer. */
  @Test
  void thePreviewOfChosenInvoices() throws Exception {
    send(PREVIEW, request(key(), "50", null, "[%d]".formatted(newer)), admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.allocations.length()").value(1))
        .andExpect(jsonPath("$.allocations[0].invoiceId").value(newer))
        .andExpect(jsonPath("$.balanceBefore").value("150.000"))
        .andExpect(jsonPath("$.balanceAfter").value("100.000"));
  }

  /** The same refusals as the save, so the review never shows a payment that cannot be saved. */
  @Test
  void whatCannotBeSavedHasNoPreview() throws Exception {
    String chosen = "[%d]".formatted(newer);
    Map<String, Integer> refused =
        Map.of(
            request("0"), 422,
            request("150.001"), 422,
            request(key(), "5", "2026-12-27", "null"), 422,
            request(key(), "5", "2026-11-14", "null"), 422,
            request(key(), "110.001", null, chosen), 422,
            request(key(), "5", null, "[]"), 422);
    for (Map.Entry<String, Integer> wrong : refused.entrySet()) {
      send(PREVIEW, wrong.getKey(), admin).andExpect(status().is(wrong.getValue()));
    }
    send(PREVIEW, request(key(), "5", null, chosen), cashier).andExpect(status().isForbidden());
    send(PREVIEW, request(key(), "5", "2026-12-25", "null"), cashier)
        .andExpect(status().isForbidden());
  }

  /** They already see the balance on the page of the payment, but no invoice. */
  @Test
  void whoMayNotSeeInvoicesLearnsNothingAboutThem() throws Exception {
    String request = request("50");
    String shown =
        """
        {"customerName": "محمد العلي", "amount": "50.000", "paidAt": "2026-12-26",
         "balanceBefore": "150.000", "balanceAfter": "100.000", "allocations": null,
         "similarPayment": null}
        """;
    ResultActions preview =
        send(PREVIEW, request, cashier).andExpect(content().json(shown, JsonCompareMode.STRICT));
    // The same money on other invoices is not told either, and stops nothing
    voidInvoice(older);
    insertInvoice(customer, "2026-10-01", "40");
    send(SAVE, accepting(request, preview), cashier).andExpect(status().isCreated());

    // Neither in a refusal: not who recorded it, nor on which invoices
    ResultActions refusal = outdated(send(SAVE, request("50"), cashier));
    assertThat((Map<String, Object>) JsonPath.read(text(refusal), "$.data.preview"))
        .containsEntry("allocations", null)
        .containsEntry(
            "similarPayment", Map.of("receiptNo", (int) max("receipt_no"), "minutesAgo", 0));
  }

  // ---- other numbers than the reviewed ones

  @Test
  void aSecondPaymentMeanwhileAsksForAnotherReview() throws Exception {
    String request = request("50");
    ResultActions preview = send(PREVIEW, request, admin);
    pay("20").andExpect(status().isCreated());

    ResultActions refusal =
        outdated(send(SAVE, accepting(request, preview), admin))
            .andExpect(jsonPath("$.data.preview.balanceBefore").value("130.000"))
            .andExpect(jsonPath("$.data.preview.balanceAfter").value("80.000"))
            .andExpect(jsonPath("$.data.preview.allocations[0].amount").value("20.000"))
            .andExpect(jsonPath("$.data.preview.allocations[1].amount").value("30.000"));
    assertThat(count("payments")).isEqualTo(1);
    assertThat(logs(admin)).isEqualTo(1);
    // The old review stays refused, and the new numbers go through with the same key
    outdated(send(SAVE, accepting(request, preview), admin));
    send(SAVE, accepting(request, refusal, "$.data.preview"), admin)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.customerBalance").value("80.000"));
  }

  @Test
  void aVoidMeanwhileAsksForAnotherReview() throws Exception {
    String request = request("50");
    ResultActions preview = send(PREVIEW, request, admin);
    voidInvoice(older);
    outdated(send(SAVE, accepting(request, preview), admin))
        .andExpect(jsonPath("$.data.preview.balanceBefore").value("110.000"))
        .andExpect(jsonPath("$.data.preview.allocations.length()").value(1))
        .andExpect(jsonPath("$.data.preview.allocations[0].amount").value("50.000"));
    assertThat(count("payments")).isZero();
  }

  /** It takes the money first, although it was entered last. */
  @Test
  void aNewPastInvoiceMeanwhileAsksForAnotherReview() throws Exception {
    String request = request("50");
    ResultActions preview = send(PREVIEW, request, admin);
    long past = insertInvoice(customer, "2026-10-01", "30");
    outdated(send(SAVE, accepting(request, preview), admin))
        .andExpect(jsonPath("$.data.preview.balanceBefore").value("180.000"))
        .andExpect(jsonPath("$.data.preview.allocations[0].invoiceId").value(past))
        .andExpect(jsonPath("$.data.preview.allocations[0].amount").value("30.000"));
    assertThat(count("payments")).isZero();
  }

  /** The money goes where the review said, and only the balance is another one. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aNewSaleMeanwhileAsksForAnotherReview(boolean seesInvoices) throws Exception {
    CurrentUser user = seesInvoices ? admin : cashier;
    String request = request("50");
    ResultActions preview = send(PREVIEW, request, user);
    insertInvoice(customer, "2026-12-26", "20");
    outdated(send(SAVE, accepting(request, preview), user))
        .andExpect(jsonPath("$.data.preview.balanceBefore").value("170.000"))
        .andExpect(jsonPath("$.data.preview.balanceAfter").value("120.000"));
    assertThat(count("payments")).isZero();
  }

  /** The balance is the same as in the review, but the money would go to another invoice. */
  @Test
  void anotherSplitOfTheSameBalanceAsksToo() throws Exception {
    String request = request("50");
    ResultActions preview = send(PREVIEW, request, admin);
    voidInvoice(older);
    long other = insertInvoice(customer, "2026-11-15", "40");
    outdated(send(SAVE, accepting(request, preview), admin))
        .andExpect(jsonPath("$.data.preview.balanceBefore").value("150.000"))
        .andExpect(jsonPath("$.data.preview.allocations[0].invoiceId").value(other));
    assertThat(count("payments")).isZero();
  }

  /** The invoices are the same, and only their shares are not. */
  @Test
  void otherSharesOfTheSameInvoicesAskToo() throws Exception {
    String request = request("50");
    ResultActions preview = send(PREVIEW, request, admin);
    jdbc.update("UPDATE invoices SET total_amount = 45 WHERE id = ?", older);
    jdbc.update("UPDATE invoices SET total_amount = 105 WHERE id = ?", newer);
    outdated(send(SAVE, accepting(request, preview), admin))
        .andExpect(jsonPath("$.data.preview.allocations[0].amount").value("45.000"));
  }

  /** What was not reviewed at all, or for other numbers than those of the amount. */
  @Test
  void aPaymentWithoutItsReviewIsNotSaved() throws Exception {
    outdated(send(SAVE, request("50"), admin));
    outdated(send(SAVE, request("50"), cashier));
    String request = request("50");
    outdated(send(SAVE, accepting(request, send(PREVIEW, request("49"), admin)), admin));
    String balanceOnly = accepting(request, send(PREVIEW, request, cashier));
    outdated(send(SAVE, balanceOnly, admin));
    assertThat(count("payments")).isZero();
  }

  /** The review says 26/12, and the payment would be saved with 27/12. */
  @Test
  void midnightMeanwhileAsksForAnotherReview() throws Exception {
    String request = request("50");
    ResultActions preview = send(PREVIEW, request, cashier);
    CLOCK.now = NOW.plus(Duration.ofMinutes(20));
    ResultActions refusal =
        outdated(send(SAVE, accepting(request, preview), cashier))
            .andExpect(jsonPath("$.data.preview.paidAt").value("2026-12-27"));
    send(SAVE, accepting(request, refusal, "$.data.preview"), cashier)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.paidAt").value("2026-12-27"));
  }

  /** The balance changes while the payment waits for the lock of the customer. */
  @Test
  void theNumbersAreComparedAfterTheLock() throws Exception {
    String request = request("50");
    String accepted = accepting(request, send(PREVIEW, request, admin));
    ResultActions answer = whileLocked(() -> voidInvoice(older), List.of(accepted)).getFirst();
    outdated(answer).andExpect(jsonPath("$.data.preview.balanceBefore").value("110.000"));
    assertThat(count("payments")).isZero();
  }

  // ---- the same amount again (BR-11)

  /** Measured from the entry. The earlier one has a date of last month. */
  @ParameterizedTest
  @CsvSource({"PT0S, 0", "PT59S, 0", "PT3M, 3", "PT4M59S, 4", "PT5M, 5", "PT5M1S,", "PT24H,"})
  void theSameAmountWithinFiveMinutesNeedsAConfirmation(Duration later, Integer minutes)
      throws Exception {
    String first = request(key(), "30", "2026-12-01", "null");
    send(SAVE, accepting(first, send(PREVIEW, first, admin)), admin)
        .andExpect(status().isCreated());
    long receipt = max("receipt_no");
    CLOCK.now = NOW.plus(later);

    String request = request("30.0");
    ResultActions preview = send(PREVIEW, request, admin).andExpect(status().isOk());
    String unconfirmed = accepting(request, preview).replace("SIMILAR_PAYMENT", "PRICE_DIFFERS");
    ResultActions answer = send(SAVE, unconfirmed, admin);
    if (minutes == null) {
      preview.andExpect(jsonPath("$.similarPayment").isEmpty());
      answer.andExpect(status().isCreated());
      return;
    }
    Map<String, Object> similar = Map.of("receiptNo", (int) receipt, "minutesAgo", minutes);
    preview.andExpect(jsonPath("$.similarPayment", is(similar)));
    asksAboutTheSimilarOne(answer)
        .andExpect(jsonPath("$.data.preview.similarPayment", is(similar)));
    assertThat(count("payments")).isEqualTo(1);
    assertThat(logs(admin)).isEqualTo(1);
    // The same request, now confirmed
    send(SAVE, accepting(request, answer, "$.data.preview"), admin).andExpect(status().isCreated());
  }

  /** Whoever took it, in whatever way, and also with an invoice. */
  @Test
  void aPaymentOfAnotherUserCounts() throws Exception {
    pay(cashier, "30").andExpect(status().isCreated());
    String request = request("30").replace("CASH", "CLIQ");
    send(PREVIEW, request, admin)
        .andExpect(jsonPath("$.similarPayment.receiptNo").value(max("receipt_no")));
  }

  @Test
  void theFirstPaymentOfAnInvoiceCounts() throws Exception {
    Map<String, Object> product =
        jdbc.queryForMap(
            """
            SELECT id, default_price::text AS price FROM products
            WHERE is_active AND default_price > 20 ORDER BY id LIMIT 1
            """);
    send(
            "/api/invoices",
            """
            {"requestKey": "%s", "customerId": %d, "firstPayment": {"amount": "6", "method": "CASH"},
             "items": [{"productId": %s, "quantity": 1, "unitPrice": "%s"}]}
            """
                .formatted(key(), customer, product.get("id"), product.get("price")),
            admin)
        .andExpect(status().isCreated());
    send(PREVIEW, request("6"), admin)
        .andExpect(jsonPath("$.similarPayment.receiptNo").value(max("receipt_no")));
  }

  @Test
  void aVoidedPaymentAnotherAmountAndAnotherCustomerDoNotCount() throws Exception {
    pay("30").andExpect(status().isCreated());
    send(PREVIEW, request("30.001"), admin).andExpect(jsonPath("$.similarPayment").isEmpty());
    long other = insertCustomer("سارة حداد");
    insertInvoice(other, "2026-01-01", "500");
    String ofAnother =
        request("30").replace("\"customerId\": " + customer, "\"customerId\": " + other);
    send(PREVIEW, ofAnother, admin)
        .andExpect(jsonPath("$.customerName").value("سارة حداد"))
        .andExpect(jsonPath("$.similarPayment").isEmpty());
    voidPayments();
    send(PREVIEW, request("30"), admin).andExpect(jsonPath("$.similarPayment").isEmpty());
    pay("30").andExpect(status().isCreated());
  }

  /** The balance is the reviewed one again, but by another payment than the confirmed one. */
  @Test
  void aConfirmationIsOnlyForThePaymentThatWasShown() throws Exception {
    pay("30").andExpect(status().isCreated());
    String request = request("30");
    ResultActions preview = send(PREVIEW, request, admin);
    voidPayments();
    pay("30").andExpect(status().isCreated());
    asksAboutTheSimilarOne(send(SAVE, accepting(request, preview), admin))
        .andExpect(jsonPath("$.data.preview.similarPayment.receiptNo").value(max("receipt_no")));
    assertThat(count("payments")).isEqualTo(2);
  }

  // ---- the same key again

  /** Its answer was lost. The payment itself is the similar one by now, and nothing is asked. */
  @ParameterizedTest
  @ValueSource(strings = {"50", "150"})
  void theSameRequestAgainIsNotAskedAbout(String amount) throws Exception {
    String request = request(amount);
    String accepted = accepting(request, send(PREVIEW, request, cashier));
    String first = text(send(SAVE, accepted, cashier).andExpect(status().isCreated()));
    assertThat(text(send(SAVE, accepted, cashier).andExpect(status().isOk()))).isEqualTo(first);
    assertThat(text(send(SAVE, request, cashier).andExpect(status().isOk()))).isEqualTo(first);
    // Reviewed once more instead: it says that it is saved
    send(PREVIEW, request, cashier)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "حُفظت هذه الدفعة سابقًا بالإيصال R-%d، ولن تتكرر."
                        .formatted(max("receipt_no"))));
    send(PREVIEW, request.replace("CASH", "CLIQ"), cashier)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"));
    assertThat(count("payments")).isEqualTo(1);
    assertThat(logs(cashier)).isEqualTo(1);
  }

  /** Two users, or two windows. Both reviewed before either saved. */
  @Test
  void ofTwoIdenticalPaymentsAtOnceOneIsAskedAbout() throws Exception {
    String mine = request("50");
    String theirs = request("50");
    List<ResultActions> answers =
        whileLocked(
            () -> {},
            List.of(
                accepting(mine, send(PREVIEW, mine, admin)),
                accepting(theirs, send(PREVIEW, theirs, admin))));
    assertThat(answers.stream().map(PaymentReviewIT::code)).containsExactlyInAnyOrder(201, 409);
    boolean mineIsSaved = code(answers.getFirst()) == 201;
    ResultActions refusal =
        outdated(answers.get(mineIsSaved ? 1 : 0))
            .andExpect(jsonPath("$.data.preview.balanceBefore").value("100.000"))
            .andExpect(jsonPath("$.data.preview.similarPayment.minutesAgo").value(0))
            .andExpect(
                jsonPath("$.data.preview.similarPayment.receiptNo").value(max("receipt_no")));
    assertThat(count("payments")).isEqualTo(1);
    // The new numbers alone are not the confirmation
    String again = accepting(mineIsSaved ? theirs : mine, refusal, "$.data.preview");
    asksAboutTheSimilarOne(send(SAVE, again.replace("SIMILAR_PAYMENT", "PRICE_DIFFERS"), admin));
    send(SAVE, again, admin).andExpect(status().isCreated());
  }

  // ---- helpers

  /** The request with the numbers and the warning of this preview, as the page sends it. */
  static String accepting(String request, ResultActions preview) {
    return code(preview) == 200 ? accepting(request, preview, "$") : request;
  }

  private static String accepting(String request, ResultActions answer, String path) {
    Map<String, Object> preview = JsonPath.read(text(answer), path);
    Map<String, Object> similar = (Map<String, Object>) preview.get("similarPayment");
    List<Map<String, Object>> shares = (List<Map<String, Object>>) preview.get("allocations");
    String reviewed =
        """
        , "reviewed": {"paidAt": "%s", "balance": "%s", "allocations": %s, "similarReceiptNo": %s},
         "confirmed": %s}
        """
            .formatted(
                preview.get("paidAt"),
                preview.get("balanceBefore"),
                shares == null
                    ? null
                    : shares.stream()
                        .map(share ->
                            "{\"invoiceId\": %s, \"amount\": \"%s\"}"
                                .formatted(share.get("invoiceId"), share.get("amount")))
                        .toList(),
                similar == null ? null : similar.get("receiptNo"),
                similar == null ? "[]" : "[\"SIMILAR_PAYMENT\"]");
    return request.strip().replaceFirst("}$", "") + reviewed;
  }

  static ResultActions outdated(ResultActions answer) throws Exception {
    return answer
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REVIEW_OUTDATED"));
  }

  private static ResultActions asksAboutTheSimilarOne(ResultActions answer) throws Exception {
    return answer
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFIRMATION_REQUIRED"))
        .andExpect(jsonPath("$.warning").value("SIMILAR_PAYMENT"));
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private String request(String amount) {
    return request(key(), amount, null, "null");
  }

  private String request(String key, String amount, String day, String invoiceIds) {
    return """
    {"requestKey": "%s", "customerId": %d, "amount": "%s", "method": "CASH", "paidAt": %s,
     "invoiceIds": %s}
    """
        .formatted(key, customer, amount, day == null ? null : "\"" + day + "\"", invoiceIds);
  }

  /** Reviewed and saved. */
  private ResultActions pay(String amount) throws Exception {
    return pay(admin, amount);
  }

  private ResultActions pay(CurrentUser user, String amount) throws Exception {
    String request = request(amount);
    return send(SAVE, accepting(request, send(PREVIEW, request, user)), user);
  }

  private ResultActions send(String path, String body, CurrentUser user) throws Exception {
    return mvc.perform(
        post(path)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()))));
  }

  /** Saves all of them at once, and changes something before the first one gets the lock. */
  private List<ResultActions> whileLocked(Runnable change, List<String> requests) throws Exception {
    try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
      List<Future<ResultActions>> answers =
          tx.execute(status -> {
            customers.findByIdForUpdate(customer);
            change.run();
            List<Future<ResultActions>> sent =
                requests.stream()
                    .map(request -> threads.submit(() -> send(SAVE, request, admin)))
                    .toList();
            waitUntilBlocked(requests.size());
            return sent;
          });
      List<ResultActions> results = new ArrayList<>();
      for (Future<ResultActions> answer : answers) {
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

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private static String text(ResultActions answer) {
    return new String(
        answer.andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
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

  private long insertCustomer(String name) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, '0790000101') RETURNING id",
        Long.class,
        name);
  }

  private long insertInvoice(long customerId, String date, String amount) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (gen_random_uuid(), ?, 'SALE', ?::date, ?::numeric, ?) RETURNING id
        """,
        Long.class,
        customerId,
        date,
        amount,
        admin.id());
  }

  private void voidInvoice(long id) {
    jdbc.update(
        "UPDATE invoices SET voided_at = now(), voided_by = ?, void_reason = 'خطأ' WHERE id = ?",
        admin.id(),
        id);
  }

  private void voidPayments() {
    jdbc.update(
        "UPDATE payments SET voided_at = now(), voided_by = ?, void_reason = 'خطأ'", admin.id());
  }

  private long invoiceNo(long id) {
    return jdbc.queryForObject("SELECT invoice_no FROM invoices WHERE id = ?", Long.class, id);
  }

  private long max(String column) {
    return jdbc.queryForObject("SELECT max(" + column + ") FROM payments", Long.class);
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  private String text(String sql) {
    return jdbc.queryForObject(sql, String.class);
  }

  private long logs(CurrentUser user) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE user_id = ?", Long.class, user.id());
  }
}
