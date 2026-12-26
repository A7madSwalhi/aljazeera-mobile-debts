package com.aljazeera.debts.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.users.Role;
import java.io.UnsupportedEncodingException;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** Taking a payment and its receipt (FR-06, FR-07, UC-06). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentIT {

  /** 23:50 in Amman. */
  private static final Instant NOW = Instant.parse("2026-12-26T20:50:00Z");

  private static final Duration OVER_MIDNIGHT = Duration.ofMinutes(20);
  private static final MovableClock CLOCK = new MovableClock(NOW);
  private static final String TODAY = "2026-12-26";
  private static final String NO_DATE = null;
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
    return ClockConfiguration.exactAsTheDatabase(CLOCK);
  }

  @BeforeEach
  void aCustomerWithTwoInvoices() {
    CLOCK.now = NOW;
    admin = insertUser(Role.ADMIN);
    cashier = insertUser(Role.CUSTOM, "PAYMENTS:view", "PAYMENTS:create");
    customer = insertCustomer("محمد العلي", true);
    // The newer one first, so that neither the id nor the number gives the order
    newer = insertInvoice(customer, "SALE", "2026-12-01", "110");
    older = insertInvoice(customer, "SALE", "2026-11-15", "40");
  }

  @AfterEach
  void removeAll() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
  }

  // ---- saving

  /** TC-07 */
  @Test
  void thePaymentGoesToTheOldestInvoiceFirst() throws Exception {
    String key = key();
    String body = body(pay(cashier, key, "٧٠", "CLIQ", NO_DATE), 201);

    long payment = only("id", "payments");
    String receipt =
        """
        {"id": %d, "receiptNo": %d, "customerId": %d, "customerName": "محمد العلي",
         "amount": "70.000", "method": "CLIQ", "paidAt": "2026-12-26",
         "createdAt": "2026-12-26T20:50:00Z", "createdBy": "سارة", "customerBalance": "80.000",
         "allocations": [
           {"invoiceId": %d, "invoiceNo": %d, "type": "SALE", "amount": "40.000"},
           {"invoiceId": %d, "invoiceNo": %d, "type": "SALE", "amount": "30.000"}],
         "voided": null, "replaces": null}
        """
            .formatted(
                payment,
                only("receipt_no", "payments"),
                customer,
                older,
                invoiceNo(older),
                newer,
                invoiceNo(newer));
    perform(get("/api/payments/{id}", payment), cashier)
        .andExpect(status().isOk())
        .andExpect(content().json(receipt, JsonCompareMode.STRICT))
        .andExpect(content().string(body));
    assertThat(
            text(
                """
                SELECT concat_ws('|', request_key, customer_id, amount, method, paid_at, created_by,
                  created_at = ?::timestamptz, coalesce(voided_at::text, '-'))
                FROM payments
                """,
                NOW.toString()))
        .isEqualTo("%s|%d|70.000|CLIQ|2026-12-26|%d|t|-".formatted(key, customer, cashier.id()));
    assertThat(remaining(older)).isEqualTo("0.000");
    assertThat(remaining(newer)).isEqualTo("80.000");
    assertThat(
            text(
                """
                SELECT (new_values->>'amount') || '|' || jsonb_array_length(new_values->'allocations')
                FROM audit_logs WHERE entity_type = 'PAYMENT' AND action = 'CREATE' AND user_id = ?
                """,
                cashier.id()))
        .isEqualTo("70.000|2");
  }

  /** TC-06, FR-07 */
  @Test
  void theWholeDebtCanBePaid() throws Exception {
    pay("150.000")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.customerBalance").value("0.000"));
    assertThat(balance()).isEqualTo("0.000");
    exceeds(pay("0.001"), "0.000");
  }

  /** BR-25: an old debt is paid in the place of its date, although its number is the newest. */
  @Test
  void anOldDebtIsPaidByItsDate() throws Exception {
    long oldDebt = insertInvoice(customer, "OPENING_BALANCE", "2026-11-20", "10");
    pay("45")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.allocations[0].invoiceId").value(older))
        .andExpect(jsonPath("$.allocations[1].invoiceId").value(oldDebt))
        .andExpect(jsonPath("$.allocations[1].type").value("OPENING_BALANCE"))
        .andExpect(jsonPath("$.allocations[1].amount").value("5.000"))
        .andExpect(jsonPath("$.allocations.length()").value(2));
  }

  @Test
  void aVoidedInvoiceAndAnotherCustomerGetNothing() throws Exception {
    voidInvoice(older);
    long other = insertCustomer("سارة حداد", true);
    insertInvoice(other, "SALE", "2026-01-01", "500");

    exceeds(pay("110.001"), "110.000");
    pay("110").andExpect(status().isCreated());
    assertThat(remaining(newer)).isEqualTo("0.000");
    assertThat(text("SELECT sum(remaining)::text FROM invoice_balances")).isEqualTo("500.000");
  }

  /** BR-16: a new past invoice moves no earlier payment, and the next one pays it by its date. */
  @Test
  void aNewPastInvoiceWaitsForTheNextPayment() throws Exception {
    String earlier = body(pay("60"), 201);
    long id = only("id", "payments");
    String shares = "SELECT string_agg(a::text, ';' ORDER BY id) FROM payment_allocations a";
    String before = text(shares);

    sellOn("2026-10-01", "30").andExpect(status().isCreated());
    long past = max("id", "invoices");
    assertThat(text(shares)).isEqualTo(before);
    assertThat(remaining(past)).isEqualTo("30.000");
    assertThat(remaining(older)).isEqualTo("0.000");
    assertThat(remaining(newer)).isEqualTo("90.000");
    // Nor the receipt, but for what the customer owes now
    assertThat(body(perform(get("/api/payments/{id}", id), admin), 200))
        .isEqualTo(earlier.replace("\"90.000\"", "\"120.000\""));

    pay("35")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.allocations.length()").value(2))
        .andExpect(jsonPath("$.allocations[0].invoiceId").value(past))
        .andExpect(jsonPath("$.allocations[0].amount").value("30.000"))
        .andExpect(jsonPath("$.allocations[1].invoiceId").value(newer))
        .andExpect(jsonPath("$.allocations[1].amount").value("5.000"));
    assertThat(text(shares)).startsWith(before + ";");
  }

  /** What a voided payment had paid is open again. */
  @Test
  void theNextPaymentStartsWithWhatAVoidedOnePaid() throws Exception {
    pay("60").andExpect(status().isCreated());
    voidPayments();
    pay("45")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.allocations.length()").value(2));
    assertThat(remaining(older)).isEqualTo("0.000");
    assertThat(remaining(newer)).isEqualTo("105.000");
  }

  /** The owner's decision: a stopped customer may have an old debt, and stays stopped. */
  @Test
  void aStoppedCustomerCanPay() throws Exception {
    customer = insertCustomer("عمر زيدان", false);
    insertInvoice(customer, "OPENING_BALANCE", "2025-03-10", "12.5");
    pay("12.5")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.customerBalance").value("0.000"));
    assertThat(
            jdbc.queryForObject(
                "SELECT is_active FROM customers WHERE id = ?", Boolean.class, customer))
        .isFalse();
  }

  // ---- refusals

  /** TC-05, BR-04 */
  @ParameterizedTest
  @ValueSource(strings = {"150.001", "999999999.999"})
  void moreThanWhatRemainsIsRefused(String amount) throws Exception {
    exceeds(pay(amount), "150.000");
    nothingIsSaved();
    assertThat(balance()).isEqualTo("150.000");
  }

  @Test
  void everyWrongFieldHasItsMessage() throws Exception {
    long missing = customer + 1000;
    refused(
        send(body(key(), "null", "0", "CASH", NO_DATE), admin),
        Map.of(
            "customerId",
            "اختر الزبون",
            "amount",
            "أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى"));
    refused(
        send(body(key(), "" + missing, "5", "CASH", "2026-12-27"), admin),
        Map.of(
            "customerId",
            "الزبون غير موجود. اختر زبونًا آخر",
            "paidAt",
            "تاريخ الدفعة لا يمكن أن يكون في المستقبل"));
    nothingIsSaved();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"customerId\": 1, \"amount\": \"5\", \"method\": \"CASH\"}",
        "{\"requestKey\": \"0b8f7c1e-5d0a-4c55-9d5e-2f1f6b1f7a10\", \"amount\": \"5\"}",
        "{\"requestKey\": \"0b8f7c1e-5d0a-4c55-9d5e-2f1f6b1f7a10\", \"method\": \"CARD\"}"
      })
  void aRequestWithoutAKeyOrAMethodIsMalformed(String request) throws Exception {
    send(request, admin)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
  }

  /** NFR-02, NFR-07: PostgreSQL itself refuses each of the three rows. */
  @ParameterizedTest
  @CsvSource({
    "payments, amount <> 70",
    "payment_allocations, amount <> 30",
    "audit_logs, entity_type <> 'PAYMENT'"
  })
  void allOfItIsSavedOrNothing(String table, String check) throws Exception {
    String key = key();
    jdbc.execute(
        "ALTER TABLE %s ADD CONSTRAINT refused CHECK (%s) NOT VALID".formatted(table, check));
    try {
      assertThat(catchThrowable(() -> pay(admin, key, "70", "CASH", NO_DATE))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE %s DROP CONSTRAINT refused".formatted(table));
    }
    nothingIsSaved();
    pay(admin, key, "70", "CASH", NO_DATE).andExpect(status().isCreated());
  }

  // ---- chosen invoices (BR-19)

  /** TC-27 */
  @Test
  void onlyTheChosenInvoiceIsPaid() throws Exception {
    payFor("50", newer)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.allocations.length()").value(1))
        .andExpect(jsonPath("$.allocations[0].invoiceId").value(newer))
        .andExpect(jsonPath("$.allocations[0].amount").value("50.000"))
        .andExpect(jsonPath("$.customerBalance").value("100.000"));
    assertThat(remaining(older)).isEqualTo("40.000");
    assertThat(remaining(newer)).isEqualTo("60.000");
  }

  /** In whatever order they were chosen. The one between them was not. */
  @Test
  void theOldestOfTheChosenIsPaidFirst() throws Exception {
    long between = insertInvoice(customer, "SALE", "2026-11-20", "30");
    payFor("50", newer, older)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.allocations.length()").value(2))
        .andExpect(jsonPath("$.allocations[0].invoiceId").value(older))
        .andExpect(jsonPath("$.allocations[0].amount").value("40.000"))
        .andExpect(jsonPath("$.allocations[1].invoiceId").value(newer))
        .andExpect(jsonPath("$.allocations[1].amount").value("10.000"));
    assertThat(remaining(between)).isEqualTo("30.000");
  }

  /** TC-28: the customer owes 150.000. */
  @Test
  void moreThanWhatRemainsOnTheChosenIsRefused() throws Exception {
    String message = "المبلغ أكبر من المتبقي على الفواتير المختارة، وهو 110.000 د.أ";
    for (String amount : List.of("120", "110.001")) {
      payFor(amount, newer)
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.code").value("AMOUNT_EXCEEDS_BALANCE"))
          .andExpect(jsonPath("$.errors", is(Map.of("amount", message))));
    }
    nothingIsSaved();
    payFor("110", newer).andExpect(status().isCreated());
    assertThat(remaining(newer)).isEqualTo("0.000");
  }

  @Test
  void anInvoiceThatCannotBePaidIsRefusedEvenBesideAnOpenOne() throws Exception {
    long voided = insertInvoice(customer, "SALE", "2026-11-01", "5");
    voidInvoice(voided);
    long paid = insertInvoice(customer, "OPENING_BALANCE", "2025-01-01", "5");
    pay("5").andExpect(status().isCreated());
    long stranger = insertCustomer("سارة حداد", true);
    long ofAnother = insertInvoice(stranger, "SALE", "2026-01-01", "500");

    String notOfThisCustomer = "إحدى الفواتير المختارة ليست لهذا الزبون. راجع اختيارك";
    Map<Long, String> messages =
        Map.of(
            voided,
            "الفاتورة %d ملغاة. راجع اختيارك".formatted(invoiceNo(voided)),
            paid,
            "الدين القديم %d مسدد. راجع اختيارك".formatted(invoiceNo(paid)),
            ofAnother,
            notOfThisCustomer,
            ofAnother + 1000,
            notOfThisCustomer);
    for (Map.Entry<Long, String> wrong : messages.entrySet()) {
      refused(payFor("1", newer, wrong.getKey()), Map.of("invoiceIds", wrong.getValue()));
      refused(payFor("1", wrong.getKey()), Map.of("invoiceIds", wrong.getValue()));
    }
    refused(payFor("1"), Map.of("invoiceIds", "اختر فاتورة واحدة على الأقل"));
    refused(payFor("1", newer, newer), Map.of("invoiceIds", "اختيرت الفاتورة نفسها أكثر من مرة"));
    assertThat(count("payments")).isEqualTo(1);
    assertThat(logs(admin)).isEqualTo(1);
    assertThat(balance()).isEqualTo("150.000");
  }

  @Test
  void aListWithANullIsMalformed() throws Exception {
    send(chosen(key(), "5", "[null]"), admin)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
  }

  /** The refusals tell the number and the state of an invoice. */
  @Test
  void whoMayNotSeeInvoicesMayNotChooseThem() throws Exception {
    send(chosen(key(), "5", "[%d]".formatted(newer)), cashier)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    nothingIsSaved();
    CurrentUser reader = insertUser(Role.CUSTOM, "PAYMENTS:create", "INVOICES:view");
    send(chosen(key(), "5", "[%d]".formatted(newer)), reader).andExpect(status().isCreated());
  }

  /** BR-16: the older invoice is not paid, so its day does not matter, and neither does its age. */
  @Test
  void onlyTheDaysOfTheChosenCount() throws Exception {
    refused(
        send(body(key(), "" + customer, "5", "CASH", "2026-11-30", "[%d]".formatted(newer)), admin),
        Map.of(
            "paidAt",
            "تاريخ الدفعة قبل تاريخ الفاتورة %d، وهو 01/12/2026".formatted(invoiceNo(newer))));
    send(body(key(), "" + customer, "5", "CASH", "2026-11-15", "[%d]".formatted(older)), admin)
        .andExpect(status().isCreated());
  }

  /** The log keeps the choice too, also of an invoice that the amount did not reach. */
  @Test
  void theChoiceIsPartOfTheRequest() throws Exception {
    String key = key();
    String both = "[%d, %d]".formatted(newer, older);
    String first = body(send(chosen(key, "30", both), admin), 201);
    assertThat(
            text(
                """
                SELECT string_agg(c->>'invoiceNo', ',' ORDER BY n)
                FROM audit_logs, jsonb_array_elements(new_values->'chosenInvoices')
                  WITH ORDINALITY AS x(c, n)
                WHERE entity_type = 'PAYMENT' AND user_id = ?
                """,
                admin.id()))
        .isEqualTo(invoiceNo(older) + "," + invoiceNo(newer));

    // The same two in another order are the same choice
    assertThat(body(send(chosen(key, "30", both), admin), 200)).isEqualTo(first);
    String reversed = "[%d, %d]".formatted(older, newer);
    assertThat(body(send(chosen(key, "30", reversed), admin), 200)).isEqualTo(first);
    // All of these would have paid the same invoice
    String receipt = "الإيصال R-" + only("receipt_no", "payments");
    keyUsed(send(chosen(key, "30", "[%d]".formatted(older)), admin), receipt);
    keyUsed(send(chosen(key, "30", "[%d]".formatted(newer)), admin), receipt);
    keyUsed(pay(admin, key, "30", "CASH", NO_DATE), receipt);
    assertThat(count("payments")).isEqualTo(1);
  }

  /** The chosen invoice is paid by now, and the lost answer still comes back. */
  @Test
  void aPaymentOfAllThatWasChosenComesBackToo() throws Exception {
    String key = key();
    String choice = "[%d]".formatted(newer);
    String first = body(send(chosen(key, "110", choice), admin), 201);
    assertThat(body(send(chosen(key, "110", choice), admin), 200)).isEqualTo(first);
    String automatic = key();
    pay(admin, automatic, "40", "CASH", NO_DATE).andExpect(status().isCreated());
    keyUsed(send(chosen(automatic, "40", "[%d]".formatted(older)), admin), "بالإيصال");
  }

  // ---- the day of the payment

  /** BR-15, BR-17 */
  @Test
  void anAdminMayWriteAPastDay() throws Exception {
    pay(admin, key(), "40", "CASH", "2026-11-15")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.paidAt").value("2026-11-15"))
        .andExpect(jsonPath("$.createdAt").value("2026-12-26T20:50:00Z"));
  }

  /** BR-17 */
  @Test
  void anyoneElseMayNot() throws Exception {
    pay(cashier, key(), "40", "CASH", "2026-12-25")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    nothingIsSaved();
    pay(cashier, key(), "40", "CASH", TODAY).andExpect(status().isCreated());
  }

  /** TC-24, BR-16: only the invoices that the amount reaches count, and the newest one is named. */
  @Test
  void aDayBeforeAPaidInvoiceIsRefused() throws Exception {
    String message = "تاريخ الدفعة قبل تاريخ الفاتورة %d، وهو %s";
    refused(
        pay(admin, key(), "40", "CASH", "2026-11-14"),
        Map.of("paidAt", message.formatted(invoiceNo(older), "15/11/2026")));
    refused(
        pay(admin, key(), "40.001", "CASH", "2026-11-14"),
        Map.of("paidAt", message.formatted(invoiceNo(newer), "01/12/2026")));
    refused(
        pay(admin, key(), "40.001", "CASH", "2026-11-30"),
        Map.of("paidAt", message.formatted(invoiceNo(newer), "01/12/2026")));
    nothingIsSaved();
    pay(admin, key(), "40.001", "CASH", "2026-12-01").andExpect(status().isCreated());
  }

  @Test
  void withoutADayItIsTheDayInAmman() throws Exception {
    CLOCK.now = NOW.plus(OVER_MIDNIGHT);
    pay("5").andExpect(status().isCreated()).andExpect(jsonPath("$.paidAt").value("2026-12-27"));
  }

  // ---- the same key again

  /** TC-08 */
  @Test
  void theSameRequestAgainReturnsTheSameReceipt() throws Exception {
    CLOCK.now = NOW.plusNanos(617_447_895);
    String key = key();
    String first = body(pay(cashier, key, "150", "CASH", NO_DATE), 201);
    assertThat(body(pay(cashier, key, "١٥٠٫٠", "CASH", NO_DATE), 200)).isEqualTo(first);
    // The day is over, and the first one was saved with it
    CLOCK.now = NOW.plus(OVER_MIDNIGHT);
    assertThat(body(pay(cashier, key, "150", "CASH", NO_DATE), 200)).isEqualTo(first);
    assertThat(body(pay(cashier, key, "150", "CASH", TODAY), 200)).isEqualTo(first);
    assertThat(count("payments")).isEqualTo(1);
    assertThat(count("payment_allocations")).isEqualTo(2);
    assertThat(logs(cashier)).isEqualTo(1);
  }

  @Test
  void theReceiptOfAPastDayComesBackToo() throws Exception {
    String key = key();
    String first = body(pay(admin, key, "5", "CASH", "2026-12-20"), 201);
    assertThat(body(pay(admin, key, "5", "CASH", "2026-12-20"), 200)).isEqualTo(first);
    keyUsed(pay(admin, key, "5", "CASH", NO_DATE), "بالإيصال");
  }

  @Test
  void theSameKeyWithOtherContentIsRefused() throws Exception {
    String key = key();
    pay(admin, key, "50", "CASH", NO_DATE).andExpect(status().isCreated());
    long other = insertCustomer("سارة حداد", true);
    insertInvoice(other, "SALE", "2026-01-01", "500");

    String receipt = "الإيصال R-" + only("receipt_no", "payments");
    keyUsed(pay(admin, key, "50.001", "CASH", NO_DATE), receipt);
    keyUsed(pay(admin, key, "50", "CLIQ", NO_DATE), receipt);
    keyUsed(pay(admin, key, "50", "CASH", "2026-12-25"), receipt);
    keyUsed(pay(cashier, key, "50", "CASH", NO_DATE), receipt);
    keyUsed(send(body(key, "" + other, "50", "CASH", NO_DATE), admin), receipt);
    // Also when it is more than what remains by now
    keyUsed(pay(admin, key, "149", "CASH", NO_DATE), receipt);
    assertThat(count("payments")).isEqualTo(1);
    assertThat(logs(admin)).isEqualTo(1);
  }

  /** The first payment has the key of its invoice, and the same amount, method and customer. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theKeyOfAnInvoiceIsNotTheKeyOfAPayment(boolean withFirstPayment) throws Exception {
    String key = key();
    String firstPayment = withFirstPayment ? "{\"amount\": \"6\", \"method\": \"CASH\"}" : "null";
    sell(key, firstPayment).andExpect(status().isCreated());
    long payments = count("payments");

    keyUsed(pay(admin, key, "6", "CASH", NO_DATE), "الفاتورة " + max("invoice_no", "invoices"));
    assertThat(count("payments")).isEqualTo(payments);
    sell(key, firstPayment).andExpect(status().isOk());
  }

  @Test
  void theKeyOfAnOldDebtIsNotTheKeyOfAPayment() throws Exception {
    String key = key();
    jdbc.update(
        "UPDATE invoices SET type = 'OPENING_BALANCE', request_key = ?::uuid WHERE id = ?",
        key,
        older);
    keyUsed(pay(admin, key, "6", "CASH", NO_DATE), "الدين القديم " + invoiceNo(older));
  }

  @Test
  void theKeyOfAPaymentIsNotTheKeyOfAnInvoice() throws Exception {
    String key = key();
    pay(admin, key, "6", "CASH", NO_DATE).andExpect(status().isCreated());
    String receipt = "الإيصال R-" + only("receipt_no", "payments");
    keyUsed(sell(key, "{\"amount\": \"6\", \"method\": \"CASH\"}"), receipt);
    keyUsed(sell(key, "null"), receipt);
    assertThat(count("invoices")).isEqualTo(2);
    pay(admin, key, "6", "CASH", NO_DATE).andExpect(status().isOk());
  }

  // ---- reading

  @Test
  void aReceiptThatDoesNotExist() throws Exception {
    perform(get("/api/payments/999999"), admin)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
  }

  @Test
  void theBalanceIsOnlyForWhoMayKnowIt() throws Exception {
    pay("50").andExpect(status().isCreated());
    long payment = only("id", "payments");
    CurrentUser onlyReceipts = insertUser(Role.CUSTOM, "PAYMENTS:view");
    perform(get("/api/payments/{id}", payment), onlyReceipts)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.amount").value("50.000"))
        .andExpect(jsonPath("$.customerBalance").isEmpty());
    for (CurrentUser user :
        List.of(
            insertUser(Role.VIEWER),
            cashier,
            insertUser(Role.CUSTOM, "PAYMENTS:view", "CUSTOMERS:view"))) {
      perform(get("/api/payments/{id}", payment), user)
          .andExpect(jsonPath("$.customerBalance").value("100.000"));
    }
  }

  @Test
  void aVoidedReceiptSaysSo() throws Exception {
    pay("50").andExpect(status().isCreated());
    voidPayments();
    perform(get("/api/payments/{id}", only("id", "payments")), admin)
        .andExpect(jsonPath("$.customerBalance").value("150.000"))
        .andExpect(jsonPath("$.allocations.length()").value(2))
        .andExpect(jsonPath("$.voided.at").value("2026-12-26T20:55:00Z"))
        .andExpect(jsonPath("$.voided.by").value("سارة"))
        .andExpect(jsonPath("$.voided.reason").value("خطأ"));
  }

  // ---- at the same moment

  /** TC-09. Both wait for the customer, so neither has read what remains yet. */
  @Test
  void ofTwoPaymentsThatTogetherExceedTheDebtOneIsSaved() throws Exception {
    List<ResultActions> answers =
        together(
            () -> customers.findByIdForUpdate(customer),
            List.of(() -> pay("100"), () -> pay("100")));

    assertThat(answers.stream().map(PaymentIT::code)).containsExactlyInAnyOrder(201, 422);
    exceeds(answers.stream().filter(a -> code(a) == 422).findFirst().orElseThrow(), "50.000");
    assertThat(count("payments")).isEqualTo(1);
    assertThat(balance()).isEqualTo("50.000");
  }

  @Test
  void theSameRequestManyTimesAtOnceSavesOnePayment() throws Exception {
    String key = key();
    Callable<ResultActions> request = () -> pay(admin, key, "50", "CASH", NO_DATE);
    List<ResultActions> answers =
        together(
            () -> customers.findByIdForUpdate(customer),
            List.of(request, request, request, request));
    assertThat(answers.stream().map(PaymentIT::code)).containsExactlyInAnyOrder(201, 200, 200, 200);
    assertThat(answers.stream().map(PaymentIT::text).distinct()).hasSize(1);
    assertThat(count("payments")).isEqualTo(1);
    assertThat(logs(admin)).isEqualTo(1);
  }

  /** The lock of the customer does not stop these two, so the key needs its own. */
  @Test
  void theSameKeyForTwoCustomersAtOnceSavesOnePayment() throws Exception {
    long other = insertCustomer("سارة حداد", true);
    insertInvoice(other, "SALE", "2026-01-01", "500");
    String key = key();
    List<ResultActions> answers =
        together(
            () ->
                jdbc.queryForList(
                    "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(?, 0))", key),
            List.of(
                () -> pay(admin, key, "50", "CASH", NO_DATE),
                () -> send(body(key, "" + other, "50", "CASH", NO_DATE), admin)));
    assertThat(answers.stream().map(PaymentIT::code)).containsExactlyInAnyOrder(201, 409);
    assertThat(count("payments")).isEqualTo(1);
  }

  /** The whole debt was reviewed, and a sale is saved before the payment gets the lock. */
  @Test
  void aSaleMeanwhileDoesNotChangeWhatIsPaid() throws Exception {
    List<ResultActions> answers =
        together(
            () -> {
              customers.findByIdForUpdate(customer);
              insertInvoice(customer, "SALE", TODAY, "20");
            },
            List.of(() -> pay("150")));
    PaymentReviewIT.outdated(answers.getFirst())
        .andExpect(jsonPath("$.data.preview.balanceBefore").value("170.000"));
    nothingIsSaved();
    pay("150")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.amount").value("150.000"))
        .andExpect(jsonPath("$.customerBalance").value("20.000"));
  }

  /** Whichever gets the lock first. The payment is for all of the only invoice. */
  @Test
  void ofAPaymentAndAVoidOfItsInvoiceOneSucceeds() throws Exception {
    for (int i = 0; i < 10; i++) {
      long buyer = insertCustomer("سارة حداد", true);
      long invoice = insertInvoice(buyer, "SALE", TODAY, "30");
      List<ResultActions> answers =
          together(
              () -> customers.findByIdForUpdate(buyer),
              List.of(
                  () -> send(body(key(), "" + buyer, "30", "CASH", NO_DATE), admin),
                  () -> voidThroughTheApi(invoice)));
      List<Integer> codes = answers.stream().map(PaymentIT::code).toList();
      assertThat(codes).isIn(List.of(201, 422), List.of(422, 200));
      if (codes.getFirst() == 201) {
        answers.get(1).andExpect(jsonPath("$.code").value("INVOICE_HAS_PAYMENTS"));
      } else {
        answers.getFirst().andExpect(jsonPath("$.code").value("AMOUNT_EXCEEDS_BALANCE"));
      }
    }
    noVoidedInvoiceIsPaid();
  }

  /** The rest of the debt could take the money, but it was not chosen. */
  @Test
  void ofAPaymentAndAVoidOfTheChosenInvoiceOneSucceeds() throws Exception {
    for (int i = 0; i < 10; i++) {
      long invoice = insertInvoice(customer, "SALE", TODAY, "30");
      List<ResultActions> answers =
          together(
              () -> customers.findByIdForUpdate(customer),
              List.of(() -> payFor("10", invoice), () -> voidThroughTheApi(invoice)));
      List<Integer> codes = answers.stream().map(PaymentIT::code).toList();
      assertThat(codes).isIn(List.of(201, 422), List.of(422, 200));
      if (codes.getFirst() == 422) {
        refused(
            answers.getFirst(),
            Map.of("invoiceIds", "الفاتورة %d ملغاة. راجع اختيارك".formatted(invoiceNo(invoice))));
      }
    }
    assertThat(remaining(older)).isEqualTo("40.000");
    assertThat(remaining(newer)).isEqualTo("110.000");
    noVoidedInvoiceIsPaid();
  }

  /** The debt is enough for both of them, but the chosen invoice is not. */
  @Test
  void twoPaymentsOfAChosenInvoiceNeverExceedIt() throws Exception {
    for (int i = 0; i < 10; i++) {
      long invoice = insertInvoice(customer, "SALE", TODAY, "30");
      List<ResultActions> answers =
          together(
              () -> customers.findByIdForUpdate(customer),
              List.of(() -> payFor("20", invoice), () -> payFor("20", invoice)));
      assertThat(answers.stream().map(PaymentIT::code)).containsExactlyInAnyOrder(201, 422);
      assertThat(remaining(invoice)).isEqualTo("10.000");
    }
    // The whole of it was paid before the second one got the lock
    long last = insertInvoice(customer, "SALE", TODAY, "30");
    List<ResultActions> answers =
        together(
            () -> customers.findByIdForUpdate(customer),
            List.of(() -> payFor("30", last), () -> payFor("30", last)));
    refused(
        answers.stream().filter(a -> code(a) == 422).findFirst().orElseThrow(),
        Map.of("invoiceIds", "الفاتورة %d مسددة. راجع اختيارك".formatted(invoiceNo(last))));
    assertThat(remaining(older)).isEqualTo("40.000");
  }

  /** The replacement may be paid, the invoice that it corrects may not. */
  @Test
  void aPaymentAndACorrectionAtOnceLeaveNoPaymentOnTheWrongInvoice() throws Exception {
    for (int i = 0; i < 10; i++) {
      long buyer = insertCustomer("سارة حداد", true);
      long invoice = insertInvoice(buyer, "SALE", TODAY, "20");
      List<ResultActions> answers =
          together(
              () -> customers.findByIdForUpdate(buyer),
              List.of(
                  () -> send(body(key(), "" + buyer, "20", "CASH", NO_DATE), admin),
                  () -> correct(invoice, key(), "" + buyer)));
      boolean corrected = code(answers.get(1)) == 201;
      assertThat(code(answers.get(1))).isIn(201, 422);
      if (corrected) {
        // Another invoice than the one in the review
        PaymentReviewIT.outdated(answers.getFirst());
        answers = List.of(send(body(key(), "" + buyer, "20", "CASH", NO_DATE), admin));
      }
      answers.getFirst().andExpect(status().isCreated());
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM payment_allocations WHERE invoice_id = ?",
                  Integer.class,
                  invoice))
          .isEqualTo(corrected ? 0 : 1);
    }
    noVoidedInvoiceIsPaid();
  }

  @Test
  void theKeyOfAPaymentIsNotTheKeyOfACorrection() throws Exception {
    String key = key();
    pay(admin, key, "40", "CASH", NO_DATE).andExpect(status().isCreated());
    correct(newer, key, "" + customer)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"));
    assertThat(remaining(newer)).isEqualTo("110.000");
  }

  /** The invoice is voided while the payment waits for the lock. */
  @Test
  void aVoidedInvoiceIsNotPaidByAPaymentThatWaited() throws Exception {
    List<ResultActions> answers =
        together(
            () -> {
              customers.findByIdForUpdate(customer);
              voidInvoice(older);
            },
            List.of(() -> pay("150"), () -> pay("50")));
    answers
        .getFirst()
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors.amount").value(containsString(" 110.000 د.أ")));
    // Its review had a share of the voided invoice
    PaymentReviewIT.outdated(answers.get(1));
    nothingIsSaved();
    pay("50").andExpect(status().isCreated());
    assertThat(remaining(newer)).isEqualTo("60.000");
    noVoidedInvoiceIsPaid();
  }

  /**
   * Payments, sales with a first payment, and voidings of the same invoices, many times. A deadlock
   * would be an exception here. The voidings start with the newest invoice and the payments with
   * the oldest, so that they meet in the middle and both kinds of answers are sure.
   */
  @Test
  void paymentsSalesAndVoidingsTogetherKeepEveryRule() throws Exception {
    List<Callable<Integer>> work = new ArrayList<>();
    for (int day = 20; day > 0; day--) {
      long invoice = insertInvoice(customer, "SALE", "2026-10-%02d".formatted(day), "7.001");
      String key = key();
      work.add(() -> codeInTheEnd(() -> pay("9.5")));
      work.add(() -> codeInTheEnd(() -> pay(cashier, key, "3.333", "CLIQ", NO_DATE)));
      work.add(() -> codeInTheEnd(() -> pay(cashier, key, "3.333", "CLIQ", NO_DATE)));
      work.add(() -> code(sell(key(), "{\"amount\": \"1\", \"method\": \"CASH\"}")));
      // 204 here, to tell it from the 200 of a repeated payment
      Callable<Integer> voiding = () -> code(voidThroughTheApi(invoice)) == 200 ? 204 : 422;
      Callable<Integer> choosing = () -> codeInTheEnd(() -> payFor("2", invoice));
      // Each of the two is first for half of the invoices
      work.addAll(day % 2 == 0 ? List.of(choosing, voiding) : List.of(voiding, choosing));
    }
    List<Integer> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
      for (Future<Integer> answer : threads.invokeAll(work, 60, TimeUnit.SECONDS)) {
        answers.add(answer.get());
      }
    }
    assertThat(answers).allSatisfy(answer -> assertThat(answer).isIn(200, 201, 204, 422));
    assertThat(answers).contains(200, 201, 204, 422);
    noVoidedInvoiceIsPaid();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM invoice_balances WHERE remaining < 0", Long.class))
        .isZero();
    // BR-03
    assertThat(
            jdbc.queryForObject(
                """
                SELECT count(*) FROM payments p WHERE amount <>
                  (SELECT sum(amount) FROM payment_allocations WHERE payment_id = p.id)
                """,
                Long.class))
        .isZero();
  }

  // ---- helpers

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private static String body(
      String key, String customer, String amount, String method, String day) {
    return body(key, customer, amount, method, day, "null");
  }

  private static String body(
      String key, String customer, String amount, String method, String day, String invoiceIds) {
    return """
    {"requestKey": "%s", "customerId": %s, "amount": "%s", "method": "%s", "paidAt": %s,
     "invoiceIds": %s}
    """
        .formatted(
            key, customer, amount, method, day == null ? null : "\"" + day + "\"", invoiceIds);
  }

  private String chosen(String key, String amount, String invoiceIds) {
    return body(key, "" + customer, amount, "CASH", NO_DATE, invoiceIds);
  }

  private ResultActions payFor(String amount, Long... invoiceIds) throws Exception {
    return send(chosen(key(), amount, List.of(invoiceIds).toString()), admin);
  }

  private ResultActions pay(String amount) throws Exception {
    return pay(admin, key(), amount, "CASH", NO_DATE);
  }

  private ResultActions pay(CurrentUser user, String key, String amount, String method, String day)
      throws Exception {
    return send(body(key, "" + customer, amount, method, day), user);
  }

  /** Reviews it first, as the page does, and accepts whatever the review says. */
  private ResultActions send(String body, CurrentUser user) throws Exception {
    return sendTo(
        "/api/payments", PaymentReviewIT.accepting(body, sendTo(PREVIEW, body, user)), user);
  }

  private ResultActions sendTo(String path, String body, CurrentUser user) throws Exception {
    return perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body), user);
  }

  /** Another payment between the review and the save asks for a new review, which is given here. */
  private static int codeInTheEnd(Callable<ResultActions> request) throws Exception {
    int code = 409;
    for (int i = 0; i < 200 && code == 409; i++) {
      code = code(request.call());
    }
    return code;
  }

  /** One piece for the same customer, at its own price so that nothing has to be confirmed. */
  private ResultActions sell(String key, String firstPayment) throws Exception {
    Map<String, Object> product = aProduct();
    return perform(
        post("/api/invoices")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"requestKey": "%s", "customerId": %d, "firstPayment": %s, "items": [
                  {"productId": %s, "quantity": 1, "unitPrice": "%s"}]}
                """
                    .formatted(
                        key, customer, firstPayment, product.get("id"), product.get("price"))),
        admin);
  }

  private ResultActions perform(MockHttpServletRequestBuilder request, CurrentUser user)
      throws Exception {
    return mvc.perform(
        request
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()))));
  }

  private static void refused(ResultActions answer, Map<String, String> errors) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors", is(errors)));
  }

  private static void exceeds(ResultActions answer, String remaining) throws Exception {
    String message = "المبلغ أكبر من المتبقي على الزبون، وهو %s د.أ".formatted(remaining);
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("AMOUNT_EXCEEDS_BALANCE"))
        .andExpect(jsonPath("$.detail").value(message))
        .andExpect(jsonPath("$.errors", is(Map.of("amount", message))));
  }

  private static void keyUsed(ResultActions answer, String saved) throws Exception {
    answer
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"))
        .andExpect(jsonPath("$.detail").value(containsString(saved)));
  }

  private void nothingIsSaved() {
    assertThat(count("payments")).isZero();
    assertThat(count("payment_allocations")).isZero();
    assertThat(logs(admin) + logs(cashier)).isZero();
  }

  private void noVoidedInvoiceIsPaid() {
    assertThat(
            jdbc.queryForObject(
                """
                SELECT count(*) FROM payment_allocations a
                JOIN payments p ON p.id = a.payment_id JOIN invoices i ON i.id = a.invoice_id
                WHERE p.voided_at IS NULL AND i.voided_at IS NOT NULL
                """,
                Long.class))
        .isZero();
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private static String text(ResultActions answer) {
    try {
      return answer.andReturn().getResponse().getContentAsString();
    } catch (UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String body(ResultActions answer, int status) throws Exception {
    return text(answer.andExpect(status().is(status)));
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

  private long insertCustomer(String name, boolean active) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone, is_active) VALUES (?, '0790000101', ?)"
            + " RETURNING id",
        Long.class,
        name,
        active);
  }

  private long insertInvoice(long customerId, String type, String date, String amount) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (gen_random_uuid(), ?, ?, ?::date, ?::numeric, ?) RETURNING id
        """,
        Long.class,
        customerId,
        type,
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

  /** One piece on a past day, when any price is taken as it is. */
  private ResultActions sellOn(String day, String price) throws Exception {
    return perform(
        post("/api/invoices")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"requestKey": "%s", "customerId": %d, "invoiceDate": "%s", "items": [
                  {"productId": %s, "quantity": 1, "unitPrice": "%s"}]}
                """
                    .formatted(key(), customer, day, aProduct().get("id"), price)),
        admin);
  }

  private Map<String, Object> aProduct() {
    return jdbc.queryForMap(
        """
        SELECT id, default_price::text AS price FROM products
        WHERE is_active AND default_price > 20 ORDER BY id LIMIT 1
        """);
  }

  private ResultActions voidThroughTheApi(long invoice) throws Exception {
    return perform(
        post("/api/invoices/{id}/void", invoice)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\": \"خطأ في السعر\"}"),
        admin);
  }

  private ResultActions correct(long invoice, String key, String customer) throws Exception {
    Map<String, Object> product = aProduct();
    return perform(
        post("/api/invoices/{id}/correct", invoice)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"reason": "خطأ في السعر", "replacement": {"requestKey": "%s", "customerId": %s,
                  "items": [{"productId": %s, "quantity": 1, "unitPrice": "%s"}]}}
                """
                    .formatted(key, customer, product.get("id"), product.get("price"))),
        admin);
  }

  private void voidPayments() {
    jdbc.update(
        """
        UPDATE payments SET voided_at = '2026-12-26T20:55:00Z', voided_by = ?, void_reason = 'خطأ'
        """,
        admin.id());
  }

  private String remaining(long invoice) {
    return text("SELECT remaining::text FROM invoice_balances WHERE invoice_id = ?", invoice);
  }

  private String balance() {
    return text(
        "SELECT sum(remaining)::text FROM invoice_balances WHERE customer_id = ?", customer);
  }

  private long invoiceNo(long id) {
    return jdbc.queryForObject("SELECT invoice_no FROM invoices WHERE id = ?", Long.class, id);
  }

  private long only(String column, String table) {
    return jdbc.queryForObject("SELECT " + column + " FROM " + table, Long.class);
  }

  private long max(String column, String table) {
    return only("max(" + column + ")", table);
  }

  private long count(String table) {
    return only("count(*)", table);
  }

  private String text(String sql, Object... values) {
    return jdbc.queryForObject(sql, String.class, values);
  }

  /** What this user did: nobody can empty the table. */
  private long logs(CurrentUser user) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE user_id = ?", Long.class, user.id());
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
