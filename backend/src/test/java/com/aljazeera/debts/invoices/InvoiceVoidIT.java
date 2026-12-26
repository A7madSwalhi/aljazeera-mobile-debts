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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** Voiding and correcting an invoice (FR-11, FR-16, UC-09) on a real PostgreSQL. */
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
  private long lastProduct;
  private long phone;
  private long card;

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
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
    phone = product("هاتف تجربة", "250");
    card = product("بطاقة تجربة", "5");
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

  // ---- voiding

  /** BR-01, BR-05: the debt is gone, and everything else in the rows is as it was. */
  @Test
  void aVoidedInvoiceStaysAndNoLongerCounts() throws Exception {
    long wrong = invoice("SALE", "259");
    item(wrong, card, "شاحن", "259", "300");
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

    assertLog(
        wrong,
        "VOID",
        "{\"status\": \"UNPAID\", \"remaining\": \"259.000\", \"reason\": null}",
        "{\"status\": \"VOIDED\", \"remaining\": null, \"reason\": \"سعر خاطئ\"}");
  }

  @Test
  void theReasonIsRequired() throws Exception {
    long invoice = invoice("SALE", "90");
    for (String reason : new String[] {null, "", " \u200f\n "}) {
      refused(voidAs(owner, invoice, reason), Map.of("reason", "اكتب السبب"));
    }
    refused(voidAs(owner, invoice, "س".repeat(301)), Map.of("reason", "السبب 300 حرف على الأكثر"));
    assertThat(isVoided(invoice)).isFalse();

    voidAs(owner, invoice, "س".repeat(300)).andExpect(status().isOk());
  }

  @Test
  void aBodyThatIsNotOursIsMalformed() throws Exception {
    long invoice = invoice("SALE", "90");
    send(owner, invoice, "void", "").andExpect(status().isBadRequest());
    send(owner, invoice, "void", "[]").andExpect(status().isBadRequest());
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

  /** With a payment that the app itself saved. */
  @Test
  void aFirstPaymentHoldsItsInvoiceToo() throws Exception {
    String sale = sale(customer, key(), null, line(card, 4, "5"));
    perform(
            owner,
            post("/api/invoices"),
            sale.replace(
                "\"items\"",
                "\"firstPayment\": {\"amount\": \"6\", \"method\": \"CLIQ\"}, \"items\""))
        .andExpect(status().isCreated());
    long invoice = jdbc.queryForObject("SELECT id FROM invoices", Long.class);
    voidAs(owner, invoice, "خطأ")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.data.payments[0].first").value(true))
        .andExpect(jsonPath("$.data.payments[0].amount").value("6.000"));
    assertThat(isVoided(invoice)).isFalse();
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
    alreadyVoided(voidAs(owner, invoice, "سبب آخر"));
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

  // ---- correcting

  /** BR-10: the sale of today, once more with another price and quantity. */
  @Test
  void aCorrectionVoidsTheWrongInvoiceAndSavesTheRightOne() throws Exception {
    long wrong = soldToday();
    String row = content(wrong);
    List<String> items = items(wrong);

    correct(
            owner,
            wrong,
            key(),
            " سعر  خاطئ ",
            "2027-01-25",
            line(card, 3, "5"),
            line(phone, 1, "240", "250"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(replacement(wrong)))
        .andExpect(jsonPath("$.totalAmount").value("255.000"));

    long right = replacement(wrong);
    assertThat(content(wrong)).isEqualTo(row);
    assertThat(items(wrong)).isEqualTo(items);
    assertThat(reason(wrong)).isEqualTo("سعر خاطئ");
    assertThat(
            jdbc.queryForObject(
                """
                SELECT concat_ws('|', w.voided_by = ?, w.voided_at = r.created_at, r.type,
                  r.customer_id = w.customer_id, r.invoice_date, r.due_date, r.total_amount,
                  r.voided_at IS NULL)
                FROM invoices r JOIN invoices w ON w.id = r.replaces_id WHERE r.id = ?
                """,
                String.class,
                owner.id(),
                right))
        .isEqualTo("t|t|SALE|t|2026-12-26|2027-01-25|255.000|t");
    assertThat(items(right))
        .containsExactly("بطاقة تجربة|3|5.000|5.000", "هاتف تجربة|1|240.000|250.000");
    assertThat(balance()).isEqualTo("255.000");
  }

  @Test
  void theLogOfACorrectionHasBothSidesAndTheReason() throws Exception {
    long wrong = soldToday();
    correct(owner, wrong, key(), "سعر خاطئ", null, line(phone, 1, "240", "250"))
        .andExpect(status().isCreated());
    long right = replacement(wrong);

    // On the wrong invoice, and only what changed
    assertLog(
        wrong,
        "CORRECT",
        """
        {"totalAmount": "250.000", "replacementId": null, "replacementNo": null, "reason": null,
         "items": [{"productId": %d, "description": "هاتف تجربة", "quantity": 1,
           "unitPrice": "250.000", "listPrice": "250.000", "lineTotal": "250.000"}]}
        """
            .formatted(phone),
        """
        {"totalAmount": "240.000", "replacementId": %d, "replacementNo": %d, "reason": "سعر خاطئ",
         "items": [{"productId": %d, "description": "هاتف تجربة", "quantity": 1,
           "unitPrice": "240.000", "listPrice": "250.000", "lineTotal": "240.000"}]}
        """
            .formatted(right, number(right), phone));
    assertLog(
        right,
        "CREATE",
        null,
        """
        {"invoiceNo": %d, "type": "SALE", "customerId": %d, "customerName": "محمد العلي",
         "invoiceDate": "2026-12-26", "totalAmount": "240.000",
         "replacesId": %d, "replacesNo": %d,
         "items": [{"productId": %d, "description": "هاتف تجربة", "quantity": 1,
           "unitPrice": "240.000", "listPrice": "250.000", "lineTotal": "240.000"}]}
        """
            .formatted(number(right), customer, wrong, number(wrong), phone));
  }

  /** BR-18, as for any invoice of today. A past day has no price to compare with: see below. */
  @Test
  void aCorrectionOfTodayAsksAboutAnotherPrice() throws Exception {
    long wrong = soldToday();
    String key = key();
    for (String unconfirmed : List.of(line(phone, 1, "240"), line(phone, 1, "240", "245"))) {
      correct(owner, wrong, key, "خطأ", null, unconfirmed)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("CONFIRMATION_REQUIRED"))
          .andExpect(jsonPath("$.warning").value("PRICE_DIFFERS"))
          .andExpect(jsonPath("$.data.prices[0].listPrice").value("250.000"));
      assertUntouched(wrong);
    }
    correct(owner, wrong, key, "خطأ", null, line(phone, 1, "240", "250"))
        .andExpect(status().isCreated());
  }

  /** BR-15: the day of the sale stays, and with it what the products were on that day. */
  @Test
  void aCorrectionOfAnOldSaleKeepsItsDay() throws Exception {
    long wrong = invoice("SALE", "259");
    item(wrong, card, "الاسم القديم", "259", "300");
    correct(owner, wrong, key(), "خطأ", "2026-11-30", line(card, 1, "200"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(
            jsonPath(
                "$.errors", is(Map.of("dueDate", "تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة"))));

    correct(owner, wrong, key(), "خطأ", "2026-12-01", line(card, 1, "200"), line(phone, 1, "9"))
        .andExpect(status().isCreated());

    long right = replacement(wrong);
    assertThat(
            jdbc.queryForObject(
                "SELECT invoice_date || '|' || created_at::date FROM invoices WHERE id = ?",
                String.class,
                right))
        .isEqualTo("2026-12-01|2026-12-26");
    // The price of the phone on that day is not known
    assertThat(items(right))
        .containsExactly("الاسم القديم|1|200.000|300.000", "هاتف تجربة|1|9.000|null");
  }

  /** BR-17 */
  @Test
  void onlyAnAdminCorrectsASaleOfAnotherDay() throws Exception {
    CurrentUser clerk = custom("INVOICES:view", "INVOICES:edit");
    long today = soldToday();
    long old = invoice("SALE", "259");
    correct(clerk, old, key(), "خطأ", null, line(card, 1, "5"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
        .andExpect(
            jsonPath("$.detail").value("تصحيح فاتورة بتاريخ سابق لمن لديه صلاحية كاملة فقط."));
    assertUntouched(old);

    correct(clerk, today, key(), "خطأ", null, line(card, 1, "5")).andExpect(status().isCreated());
  }

  @Test
  void aCorrectionIsRefusedAsAVoidIs() throws Exception {
    long paid = soldToday();
    pay(paid, "20");
    correct(owner, paid, key(), "خطأ", null, line(card, 1, "5"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("INVOICE_HAS_PAYMENTS"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "لا يمكن تصحيح الفاتورة لأن عليها دفعات. ألغِ دفعاتها أولًا من حساب الزبون."))
        .andExpect(jsonPath("$.data.payments[0].amount").value("20.000"));
    assertUntouched(paid);
    correct(custom("INVOICES:view", "INVOICES:edit"), paid, key(), "خطأ", null, line(card, 1, "5"))
        .andExpect(jsonPath("$.code").value("INVOICE_HAS_PAYMENTS"))
        .andExpect(jsonPath("$.data").doesNotExist());

    long voided = soldToday();
    voidAs(owner, voided, "السبب الأول").andExpect(status().isOk());
    alreadyVoided(correct(owner, voided, key(), "خطأ", null, line(card, 1, "5")));

    long corrected = soldToday();
    correct(owner, corrected, key(), "خطأ", null, line(card, 1, "5"))
        .andExpect(status().isCreated());
    alreadyVoided(correct(owner, corrected, key(), "خطأ", null, line(card, 2, "5")));
    alreadyVoided(voidAs(owner, corrected, "خطأ"));

    correct(owner, Long.MAX_VALUE, key(), "خطأ", null, line(card, 1, "5"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("INVOICE_NOT_FOUND"));
  }

  @Test
  void anOldDebtIsNotCorrectedHere() throws Exception {
    long debt = invoice("OPENING_BALANCE", "40");
    correct(owner, debt, key(), "خطأ", null, line(card, 1, "5"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("OPENING_BALANCE_NOT_CORRECTABLE"));
    assertUntouched(debt);
  }

  @Test
  void aWrongReplacementChangesNothing() throws Exception {
    long wrong = soldToday();
    long other =
        jdbc.queryForObject(
            "INSERT INTO customers (full_name, phone) VALUES ('سارة', '0790000102') RETURNING id",
            Long.class);
    refused(
        correctFor(other, owner, wrong, key(), " ", null, line(card, 1, "5")),
        Map.of(
            "reason", "اكتب السبب",
            "customerId",
                "لا يتغير الزبون في التصحيح. ألغِ الفاتورة وسجّل فاتورة جديدة للزبون الصحيح"));
    refused(correct(owner, wrong, key(), "خطأ", null), Map.of("items", "أضف سلعة واحدة على الأقل"));
    refused(
        send(
            owner,
            wrong,
            "correct",
            "{\"reason\": \"خطأ\", \"replacement\": %s}"
                .formatted(
                    sale(customer, key(), null, line(card, 2, "5"))
                        .replace(
                            "\"items\"",
                            "\"firstPayment\": {\"amount\": \"1\", \"method\": \"CASH\"},"
                                + " \"items\""))),
        Map.of("firstPayment.amount", "لا تُسجل دفعة مع التصحيح. سجّلها بعده"));
    // BR-13, even for a product that was on the wrong invoice
    jdbc.update("UPDATE products SET is_active = false WHERE id = ?", phone);
    refused(
        correct(owner, wrong, key(), "خطأ", null, line(phone, 1, "240", "250")),
        Map.of("items[0].productId", "هذه السلعة موقوفة. أزلها من الفاتورة"));
    for (String body :
        List.of("{\"reason\": \"خطأ\"}", "{\"reason\": \"خطأ\", \"replacement\": {}}")) {
      send(owner, wrong, "correct", body)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
    assertUntouched(wrong);
  }

  /** The owner's decision: a stopped customer gets a debt only if it is from before today. */
  @Test
  void aStoppedCustomerGetsOnlyAReplacementOfAnotherDay() throws Exception {
    long today = soldToday();
    long old = invoice("SALE", "259");
    jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", customer);
    refused(
        correct(owner, today, key(), "خطأ", null, line(card, 1, "5")),
        Map.of("customerId", "هذا الزبون موقوف. فعّله أو اختر زبونًا آخر"));
    assertUntouched(today);
    correct(owner, old, key(), "خطأ", null, line(card, 1, "5")).andExpect(status().isCreated());
  }

  /** TC-16 for invoices: the replacement is saved already when its log fails. */
  @Test
  void aFailureInTheMiddleKeepsTheWrongInvoice() throws Exception {
    for (String step : List.of("CREATE", "CORRECT")) {
      long wrong = soldToday();
      String key = key();
      jdbc.execute(
          "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> '%s') NOT VALID"
              .formatted(step));
      try {
        assertThat(
                catchThrowable(() -> correct(owner, wrong, key, "خطأ", null, line(card, 1, "5"))))
            .isNotNull();
      } finally {
        jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
      }
      assertUntouched(wrong);
      // The key stays free
      correct(owner, wrong, key, "خطأ", null, line(card, 1, "5")).andExpect(status().isCreated());
    }
  }

  // ---- the same key again

  /** NFR-08, also after midnight, when it could not be saved any more. */
  @Test
  void theSameCorrectionAgainReturnsTheFirstReplacement() throws Exception {
    CurrentUser clerk = custom("INVOICES:view", "INVOICES:edit");
    long wrong = soldToday();
    String key = key();
    String first = body(correct(clerk, wrong, key, "خطأ", null, line(card, 1, "5")), 201);
    CLOCK.now = NOW.plus(Duration.ofDays(1));
    jdbc.update("UPDATE products SET is_active = false WHERE id = ?", card);

    assertThat(body(correct(clerk, wrong, key, " خطأ ", null, line(card, 1, "5.000")), 200))
        .isEqualTo(first);
    assertThat(count("invoices")).isEqualTo(2);
    assertThat(logs(wrong)).isEqualTo(1);
  }

  @Test
  void theSameKeyForAnythingElseIsRefused() throws Exception {
    long wrong = soldToday();
    long second = soldToday();
    String key = key();
    String line = line(card, 1, "5");
    correct(owner, wrong, key, "خطأ", null, line).andExpect(status().isCreated());

    keyUsed(correct(owner, wrong, key, "سبب آخر", null, line));
    keyUsed(correct(owner, wrong, key, "خطأ", null, line(card, 2, "5")));
    keyUsed(correct(owner, second, key, "خطأ", null, line));
    // The same content as a new sale was never saved
    keyUsed(create(key, line));
    assertUntouched(second);

    String sale = key();
    create(sale, line).andExpect(status().isCreated());
    keyUsed(correct(owner, second, sale, "خطأ", null, line));
    assertUntouched(second);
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
    assertThat(paymentsOnVoided()).isZero();
  }

  @Test
  void theSameCorrectionManyTimesAtOnceGivesOneReplacement() throws Exception {
    long wrong = soldToday();
    String key = key();
    Callable<Integer> request =
        () ->
            code(
                correct(owner, wrong, key, "خطأ", null, line(card, 1, "5"), line(phone, 1, "250")));
    assertThat(
            together(
                () -> customers.findByIdForUpdate(customer),
                List.of(request, request, request, request)))
        .containsExactlyInAnyOrder(201, 200, 200, 200);
    assertThat(count("invoices")).isEqualTo(2);
    assertThat(logs(wrong)).isEqualTo(1);
  }

  @Test
  void onlyOneOfAVoidAndTwoCorrectionsWins() throws Exception {
    for (int i = 0; i < 10; i++) {
      long wrong = soldToday();
      List<Integer> answers =
          together(
              () -> customers.findByIdForUpdate(customer),
              List.of(
                  () -> code(voidAs(owner, wrong, "إلغاء")),
                  () -> code(correct(owner, wrong, key(), "الأول", null, line(card, 1, "5"))),
                  () -> code(correct(owner, wrong, key(), "الثاني", null, line(card, 2, "5")))));
      assertThat(answers.stream().filter(code -> code == 409)).hasSize(2);
      assertThat(answers).containsAnyOf(200, 201);
      assertThat(logs(wrong)).isEqualTo(1);
    }
  }

  @Test
  void aPaymentAndACorrectionAtOnceNeverBothSucceed() throws Exception {
    for (int i = 0; i < 10; i++) {
      long wrong = soldToday();
      List<Integer> answers =
          together(
              () -> customers.findByIdForUpdate(customer),
              List.of(
                  () -> payUnderTheLock(wrong, "20"),
                  () -> code(correct(owner, wrong, key(), "خطأ", null, line(card, 1, "5")))));
      assertThat(answers).isIn(List.of(PAID, 422), List.of(NOT_PAID, 201));
    }
    assertThat(paymentsOnVoided()).isZero();
  }

  /** Every operation at once, many times. A deadlock would answer with a 500. */
  @Test
  void salesCorrectionsAndVoidsNeverBlockEachOther() throws Exception {
    List<Callable<Integer>> work = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      long wrong = soldToday();
      boolean active = i % 2 == 0;
      work.add(() -> code(create(key(), line(phone, 1, "250"), line(card, 1, "5"))));
      work.add(() ->
          code(
              correct(
                  owner, wrong, key(), "خطأ", null, line(card, 1, "5"), line(phone, 1, "250"))));
      work.add(() -> code(voidAs(owner, wrong, "خطأ")));
      work.add(() -> payUnderTheLock(wrong, "20"));
      work.add(
          () -> jdbc.update("UPDATE products SET is_active = ? WHERE id = ?", active, card) + 200);
    }
    List<Integer> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
      for (Future<Integer> answer : threads.invokeAll(work, 60, TimeUnit.SECONDS)) {
        answers.add(answer.get());
      }
    }
    assertThat(answers).allSatisfy(answer -> assertThat(answer).isIn(NOT_PAID, 200, 201, 409, 422));
    assertThat(paymentsOnVoided()).isZero();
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

  private CurrentUser custom(String... permissions) {
    return new CurrentUser(owner.id(), "clerk", "موظف", Role.CUSTOM, false, List.of(permissions));
  }

  private ResultActions voidAs(CurrentUser user, long invoice, String reason) throws Exception {
    return send(
        user,
        invoice,
        "void",
        reason == null ? "{}" : "{\"reason\": \"%s\"}".formatted(reason.replace("\n", "\\n")));
  }

  private ResultActions correct(
      CurrentUser user, long invoice, String key, String reason, String dueDate, String... lines)
      throws Exception {
    return correctFor(customer, user, invoice, key, reason, dueDate, lines);
  }

  private ResultActions correctFor(
      long buyer,
      CurrentUser user,
      long invoice,
      String key,
      String reason,
      String dueDate,
      String... lines)
      throws Exception {
    return send(
        user,
        invoice,
        "correct",
        "{\"reason\": \"%s\", \"replacement\": %s}"
            .formatted(reason, sale(buyer, key, dueDate, lines)));
  }

  private ResultActions create(String key, String... lines) throws Exception {
    return perform(owner, post("/api/invoices"), sale(customer, key, null, lines));
  }

  private static String sale(long buyer, String key, String dueDate, String... lines) {
    return "{\"requestKey\": \"%s\", \"customerId\": %d, \"dueDate\": %s, \"items\": [%s],"
        .concat(" \"confirmed\": [\"PRICE_DIFFERS\"]}")
        .formatted(
            key, buyer, dueDate == null ? null : "\"" + dueDate + "\"", String.join(",", lines));
  }

  private static String line(long product, int quantity, String price) {
    return "{\"productId\": %d, \"quantity\": %d, \"unitPrice\": \"%s\"}"
        .formatted(product, quantity, price);
  }

  /**
   * @param listPrice the price that the user saw when confirming another one
   */
  private static String line(long product, int quantity, String price, String listPrice) {
    return line(product, quantity, price)
        .replace("}", ", \"listPrice\": \"%s\"}".formatted(listPrice));
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private ResultActions send(CurrentUser user, long invoice, String operation, String body)
      throws Exception {
    return perform(user, post("/api/invoices/{id}/{operation}", invoice, operation), body);
  }

  private ResultActions perform(
      CurrentUser user, MockHttpServletRequestBuilder request, String body) throws Exception {
    return mvc.perform(
        request
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(user, null, List.of())))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static void refused(ResultActions answer, Map<String, String> errors) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors", is(errors)));
  }

  private static void alreadyVoided(ResultActions answer) throws Exception {
    answer
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVOICE_ALREADY_VOIDED"))
        .andExpect(jsonPath("$.detail").value("هذه الفاتورة ملغاة سابقًا."));
  }

  private static void keyUsed(ResultActions answer) throws Exception {
    answer.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"));
  }

  private static String body(ResultActions answer, int status) throws Exception {
    return answer.andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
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

  /** One phone for its price, sold a moment ago. */
  private long soldToday() {
    long invoice = invoice("SALE", "250");
    jdbc.update("UPDATE invoices SET invoice_date = '2026-12-26' WHERE id = ?", invoice);
    item(invoice, phone, "هاتف تجربة", "250", "250");
    return invoice;
  }

  private void item(long invoice, long product, String name, String price, String original) {
    jdbc.update(
        """
        INSERT INTO invoice_items (invoice_id, product_id, description, quantity, unit_price,
          list_price, line_total)
        VALUES (?, ?, ?, 1, ?::numeric, ?::numeric, ?::numeric)
        """,
        invoice,
        product,
        name,
        price,
        original,
        price);
  }

  private long product(String name, String price) {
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

  private List<String> items(long invoice) {
    return jdbc
        .queryForList(
            """
            SELECT description, quantity, unit_price, list_price FROM invoice_items
            WHERE invoice_id = ? ORDER BY id
            """,
            invoice)
        .stream()
        .map(row -> row.values().stream().map(String::valueOf).collect(Collectors.joining("|")))
        .toList();
  }

  private long replacement(long wrong) {
    return jdbc.queryForObject("SELECT id FROM invoices WHERE replaces_id = ?", Long.class, wrong);
  }

  private long number(long invoice) {
    return jdbc.queryForObject("SELECT invoice_no FROM invoices WHERE id = ?", Long.class, invoice);
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  private long paymentsOnVoided() {
    return jdbc.queryForObject(
        """
        SELECT count(*) FROM payment_allocations a JOIN invoices i ON i.id = a.invoice_id
        WHERE i.voided_at IS NOT NULL
        """,
        Long.class);
  }

  /** Not voided, not replaced and not in the log. */
  private void assertUntouched(long invoice) {
    assertThat(isVoided(invoice)).isFalse();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM invoices WHERE replaces_id = ?", Long.class, invoice))
        .isZero();
    assertThat(logs(invoice)).isZero();
  }

  private void assertLog(long invoice, String action, String before, String after) {
    Map<String, Object> log =
        jdbc.queryForMap(
            """
            SELECT user_id, action, old_values IS NOT DISTINCT FROM ?::jsonb AS old_ok,
              new_values = ?::jsonb AS new_ok, concat(old_values, new_values) AS found
            FROM audit_logs WHERE entity_type = 'INVOICE' AND entity_id = ?
            """,
            before,
            after,
            invoice);
    assertThat(log.get("old_ok")).as("" + log.get("found")).isEqualTo(true);
    assertThat(log.get("new_ok")).as("" + log.get("found")).isEqualTo(true);
    assertThat(log.get("user_id")).isEqualTo(owner.id());
    assertThat(log.get("action")).isEqualTo(action);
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
