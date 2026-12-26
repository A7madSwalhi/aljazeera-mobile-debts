package com.aljazeera.debts.payments;

import static com.aljazeera.debts.payments.PaymentReviewIT.accepting;
import static com.aljazeera.debts.payments.PaymentReviewIT.outdated;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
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
import org.hamcrest.Matcher;
import org.hamcrest.Matchers;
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
import org.springframework.transaction.support.TransactionTemplate;

/** Voiding and correcting a payment (FR-10, FR-16, UC-08) on a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentVoidIT {

  /** 23:50 in Amman. */
  private static final Instant NOW = Instant.parse("2026-12-26T20:50:00Z");

  private static final String TODAY = "2026-12-26";
  private static final MovableClock CLOCK = new MovableClock(NOW);

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private CustomerRepository customers;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser admin;
  private CurrentUser editor;
  private long customer;

  /** 40.000 of 01/10, 90.000 of 15/11 and 110.000 of 01/12. */
  private long first;

  private long second;
  private long third;

  static Clock clock() {
    return ClockConfiguration.exactAsTheDatabase(CLOCK);
  }

  @BeforeEach
  void aCustomerWithThreeInvoices() {
    CLOCK.now = NOW;
    admin = insertUser(Role.ADMIN);
    editor = insertUser(Role.CUSTOM, "PAYMENTS:view", "PAYMENTS:edit");
    customer =
        jdbc.queryForObject(
            "INSERT INTO customers (full_name, phone) VALUES ('محمد العلي', '0790000101')"
                + " RETURNING id",
            Long.class);
    first = invoice("2026-10-01", "40");
    second = invoice("2026-11-15", "90");
    third = invoice("2026-12-01", "110");
  }

  @AfterEach
  void removeAll() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
  }

  // ---- voiding

  /** TC-10. Of 150 on three invoices, and of 30 after it on the last one. */
  @Test
  void aVoidedPaymentStaysAndAllItsInvoicesAreOwedAgain() throws Exception {
    long wrong = pay("150");
    long later = pay("30");
    assertThat(remaining()).containsExactly("0.000", "0.000", "60.000");
    String row = content(wrong);
    List<Map<String, Object>> shares = jdbc.queryForList("SELECT * FROM payment_allocations");
    CLOCK.now = NOW.plusSeconds(60);

    voidAs(admin, wrong, "  مبلغ   خاطئ ")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(wrong))
        .andExpect(jsonPath("$.amount").value("150.000"))
        .andExpect(jsonPath("$.customerBalance").value("210.000"))
        .andExpect(jsonPath("$.voided.at").value("2026-12-26T20:51:00Z"))
        .andExpect(jsonPath("$.voided.by").value("سارة"))
        .andExpect(jsonPath("$.voided.reason").value("مبلغ خاطئ"))
        .andExpect(jsonPath("$.voided.replacement").isEmpty());

    // The later payment stays where it was, although older invoices are open again
    assertThat(remaining()).containsExactly("40.000", "90.000", "80.000");
    assertThat(content(wrong)).isEqualTo(row);
    assertThat(jdbc.queryForList("SELECT * FROM payment_allocations")).isEqualTo(shares);
    assertThat(isVoided(later)).isFalse();
    assertLog(
        wrong,
        "VOID",
        "{\"status\": \"ACTIVE\", \"amount\": \"150.000\", \"reason\": null}",
        "{\"status\": \"VOIDED\", \"amount\": null, \"reason\": \"مبلغ خاطئ\"}");
    invoicePage(first)
        .andExpect(jsonPath("$.status").value("UNPAID"))
        .andExpect(jsonPath("$.payments.length()").value(0))
        .andExpect(jsonPath("$.voidedPayments.length()").value(1))
        .andExpect(jsonPath("$.voidedPayments[0].id").value(wrong))
        .andExpect(jsonPath("$.voidedPayments[0].receiptNo").value(receiptNo(wrong)))
        .andExpect(jsonPath("$.voidedPayments[0].amount").value("40.000"))
        .andExpect(jsonPath("$.voidedPayments[0].paidAt").value(TODAY))
        .andExpect(jsonPath("$.voidedPayments[0].method").value("CASH"))
        .andExpect(jsonPath("$.voidedPayments[0].reason").value("مبلغ خاطئ"))
        .andExpect(jsonPath("$.voidedPayments[0].replacementNo").isEmpty());
    invoicePage(third)
        .andExpect(jsonPath("$.status").value("PARTIALLY_PAID"))
        .andExpect(jsonPath("$.payments.length()").value(1))
        .andExpect(jsonPath("$.payments[0].remainingAfter").value("80.000"));
  }

  @Test
  void aVoidNeedsAReason() throws Exception {
    long payment = pay("50");
    for (String reason : List.of("", "   ", "س".repeat(301))) {
      voidAs(admin, payment, reason)
          .andExpect(status().is(422))
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
          .andExpect(jsonPath("$.errors.reason").isNotEmpty());
    }
    send(admin, payment, "void", "{}").andExpect(jsonPath("$.errors.reason").value("اكتب السبب"));
    send(admin, payment, "void", "").andExpect(status().isBadRequest());
    assertUntouched(payment);
  }

  @Test
  void aVoidedPaymentIsRefusedAndKeepsItsReason() throws Exception {
    long payment = pay("50");
    voidAs(admin, payment, "الأول").andExpect(status().isOk());
    alreadyVoided(voidAs(admin, payment, "الثاني"));
    String request = correction("5", "الثاني");
    alreadyVoided(send(admin, payment, "correct/preview", request));
    alreadyVoided(send(admin, payment, "correct", request));
    assertThat(reason(payment)).isEqualTo("الأول");
    assertThat(logs(payment)).isEqualTo(2);
  }

  @Test
  void anUnknownPaymentIsNotFound() throws Exception {
    for (String path : List.of("void", "correct", "correct/preview")) {
      send(admin, 0, path, correction("5", "خطأ"))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    }
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogNothingIsVoided() throws Exception {
    long payment = pay("50");
    withoutLogsOf("VOID", () -> voidAs(admin, payment, "خطأ"));
    assertUntouched(payment);
  }

  // ---- who may do it

  /** As for an invoice: a void of any day, and a correction of today only (BR-17). */
  @Test
  void onlyAnAdminCorrectsAPaymentOfAnotherDay() throws Exception {
    long today = pay("5");
    long past = pay("6", "2026-12-25");
    String request = correction("7", "خطأ");
    for (String path : List.of("correct", "correct/preview")) {
      send(editor, past, path, request)
          .andExpect(status().isForbidden())
          .andExpect(
              jsonPath("$.detail").value("تصحيح دفعة بتاريخ سابق لمن لديه صلاحية كاملة فقط."));
    }
    assertUntouched(past);
    correct(admin, past, "7", "خطأ")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.paidAt").value("2026-12-25"));
    voidAs(editor, pay("8", "2026-12-25"), "خطأ").andExpect(status().isOk());

    // The day ends while the review is open
    String reviewed = correction("4", "خطأ");
    String accepted = accepting(reviewed, send(editor, today, "correct/preview", reviewed));
    CLOCK.now = NOW.plus(Duration.ofMinutes(20));
    send(editor, today, "correct", accepted).andExpect(status().isForbidden());
    assertUntouched(today);
  }

  /** The balance before and after belongs to the operation. The invoices do not. */
  @Test
  void whoEditsPaymentsSeesTheBalanceButNoInvoices() throws Exception {
    long payment = pay("50");
    String request = correction("5", "خطأ");
    ResultActions preview =
        send(editor, payment, "correct/preview", request)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.balanceBefore").value("190.000"))
            .andExpect(jsonPath("$.balanceAfter").value("235.000"))
            .andExpect(jsonPath("$.allocations").isEmpty());
    send(editor, payment, "correct", accepting(request, preview))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.customerBalance").value("235.000"));
    voidAs(editor, lastPayment(), "خطأ").andExpect(jsonPath("$.customerBalance").value("240.000"));
  }

  // ---- correcting

  /** TC-15, with the numbers of the design. */
  @Test
  void aCorrectionVoidsTheWrongPaymentAndSavesTheRightOne() throws Exception {
    pay("40");
    pay("50");
    long wrong = lastPayment();
    String row = content(wrong);
    String request = correction("٥", " خطأ في  المبلغ ");
    ResultActions preview =
        send(admin, wrong, "correct/preview", request)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.customerName").value("محمد العلي"))
            .andExpect(jsonPath("$.amount").value("5.000"))
            .andExpect(jsonPath("$.balanceBefore").value("150.000"))
            .andExpect(jsonPath("$.balanceAfter").value("195.000"))
            .andExpect(jsonPath("$.allocations.length()").value(1))
            .andExpect(jsonPath("$.allocations[0].invoiceId").value(second))
            .andExpect(jsonPath("$.similarPayment").isEmpty());
    // It saved nothing
    assertUntouched(wrong);

    send(admin, wrong, "correct", accepting(request, preview))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.amount").value("5.000"))
        .andExpect(jsonPath("$.method").value("CASH"))
        .andExpect(jsonPath("$.paidAt").value(TODAY))
        .andExpect(jsonPath("$.customerBalance").value("195.000"))
        .andExpect(jsonPath("$.replaces.id").value(wrong))
        .andExpect(jsonPath("$.replaces.receiptNo").value(receiptNo(wrong)))
        .andExpect(jsonPath("$.voided").isEmpty());
    long right = lastPayment();
    assertThat(remaining()).containsExactly("0.000", "85.000", "110.000");
    assertThat(content(wrong)).isEqualTo(row);
    assertThat(reason(wrong)).isEqualTo("خطأ في المبلغ");
    receipt(wrong)
        .andExpect(jsonPath("$.voided.replacement.id").value(right))
        .andExpect(jsonPath("$.voided.replacement.receiptNo").value(receiptNo(right)));
    invoicePage(second)
        .andExpect(jsonPath("$.payments.length()").value(1))
        .andExpect(jsonPath("$.payments[0].replacesNo").value(receiptNo(wrong)))
        .andExpect(jsonPath("$.voidedPayments[0].replacementNo").value(receiptNo(right)));

    String shares = "[{\"invoiceId\": %d, \"invoiceNo\": %d, \"amount\": \"%s\"}]";
    long number = invoiceNo(second);
    assertLog(
        wrong,
        "CORRECT",
        """
        {"amount": "50.000", "allocations": %s, "replacementId": null, "replacementNo": null,
         "reason": null}
        """
            .formatted(shares.formatted(second, number, "50.000")),
        """
        {"amount": "5.000", "allocations": %s, "replacementId": %d, "replacementNo": %d,
         "reason": "خطأ في المبلغ"}
        """
            .formatted(shares.formatted(second, number, "5.000"), right, receiptNo(right)));
    assertLog(
        right,
        "CREATE",
        null,
        """
        {"customerId": %d, "customerName": "محمد العلي", "amount": "5.000", "method": "CASH",
         "paidAt": "2026-12-26", "allocations": %s, "receiptNo": %d, "replacesId": %d,
         "replacesNo": %d}
        """
            .formatted(
                customer,
                shares.formatted(second, number, "5.000"),
                receiptNo(right),
                wrong,
                receiptNo(wrong)));
  }

  /** The room of the wrong payment is free again, and a later payment stays as it was. */
  @Test
  void aLargerAmountReachesTheNextInvoices() throws Exception {
    long wrong = pay("30");
    pay("20");
    long later = lastPayment();
    List<Map<String, Object>> shares = shares(later);
    correct(admin, wrong, "150", "خطأ")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.allocations[*].invoiceId", contains(first, second, third)))
        .andExpect(jsonPath("$.allocations[0].amount").value("30.000"))
        .andExpect(jsonPath("$.allocations[1].amount").value("80.000"))
        .andExpect(jsonPath("$.allocations[2].amount").value("40.000"))
        .andExpect(jsonPath("$.customerBalance").value("70.000"));
    assertThat(shares(later)).isEqualTo(shares);
    assertThat(remaining()).containsExactly("0.000", "0.000", "70.000");
  }

  /** TC-05 and TC-06 for a correction. The invoices are all paid by the wrong payment. */
  @Test
  void theMostIsWhatRemainsWithoutTheWrongPayment() throws Exception {
    pay("10");
    long wrong = pay("230");
    assertThat(remaining()).containsOnly("0.000");
    for (String path : List.of("correct", "correct/preview")) {
      send(admin, wrong, path, correction("230.001", "خطأ"))
          .andExpect(status().is(422))
          .andExpect(jsonPath("$.code").value("AMOUNT_EXCEEDS_BALANCE"))
          .andExpect(
              jsonPath("$.errors.amount")
                  .value("المبلغ أكبر من المتبقي بعد إلغاء الدفعة، وهو 230.000 د.أ"));
    }
    assertUntouched(wrong);
    // The same amount is a correction too
    correct(admin, wrong, "230", "خطأ")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.customerBalance").value("0.000"));
  }

  @ParameterizedTest
  @CsvSource({"0, خطأ, amount", "1.0001, خطأ, amount", "'', خطأ, amount", "5, ' ', reason"})
  void whatIsTypedWrongChangesNothing(String amount, String reason, String field) throws Exception {
    long payment = pay("50");
    for (String path : List.of("correct", "correct/preview")) {
      send(admin, payment, path, correction(amount, reason))
          .andExpect(status().is(422))
          .andExpect(jsonPath("$.errors." + field).isNotEmpty());
      send(admin, payment, path, "{\"amount\": \"5\", \"reason\": \"خطأ\"}")
          .andExpect(status().isBadRequest());
    }
    assertUntouched(payment);
  }

  /** BR-16: at the day of the payment the last invoice did not exist yet. */
  @Test
  void anAmountThatReachesALaterInvoiceIsRefused() throws Exception {
    long payment = pay("30", "2026-11-20");
    send(admin, payment, "correct/preview", correction("130.001", "خطأ"))
        .andExpect(status().is(422))
        .andExpect(
            jsonPath("$.errors.amount")
                .value(
                    "المبلغ يصل إلى الفاتورة %d بتاريخ 01/12/2026، بعد تاريخ الدفعة. ألغِ الدفعة وسجّلها من جديد"
                        .formatted(invoiceNo(third))));
    assertUntouched(payment);
    correct(admin, payment, "130", "خطأ").andExpect(status().isCreated());
    assertThat(remaining()).containsExactly("0.000", "0.000", "110.000");
  }

  /** BR-19: on the last invoice only, and never on the older ones that are open. */
  @Test
  void aCorrectionStaysOnTheChosenInvoices() throws Exception {
    long wrong = payOn("50", second, third);
    assertThat(remaining()).containsExactly("40.000", "40.000", "110.000");
    send(admin, wrong, "correct/preview", correction("200.001", "خطأ"))
        .andExpect(status().is(422))
        .andExpect(
            jsonPath("$.errors.amount")
                .value(
                    "المبلغ أكبر من المتبقي على فواتير هذه الدفعة بعد إلغائها، وهو 200.000 د.أ"));
    correct(admin, wrong, "95", "خطأ").andExpect(status().isCreated());
    assertThat(remaining()).containsExactly("40.000", "0.000", "105.000");
    // The second correction still knows the choice
    correct(admin, lastPayment(), "10", "خطأ").andExpect(status().isCreated());
    assertThat(remaining()).containsExactly("40.000", "80.000", "110.000");
  }

  /** The amount had not reached the last one, so nothing stopped its void. */
  @Test
  void aChosenInvoiceThatWasVoidedSinceIsLeftOut() throws Exception {
    long wrong = payOn("50", second, third);
    voidInvoice(third).andExpect(status().isOk());
    send(admin, wrong, "correct/preview", correction("90.001", "خطأ")).andExpect(status().is(422));
    correct(admin, wrong, "90", "خطأ").andExpect(status().isCreated());
    assertThat(remaining()).containsExactly("40.000", "0.000");
  }

  /** The first payment belongs to its invoice (FR-05), also after two corrections. */
  @Test
  void aFirstPaymentStaysOnItsInvoice() throws Exception {
    long sold = sellWithFirstPayment("6");
    long wrong = lastPayment();
    correct(admin, wrong, "4", "خطأ")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.allocations.length()").value(1))
        .andExpect(jsonPath("$.allocations[0].invoiceId").value(sold));
    correct(admin, lastPayment(), "7", "خطأ")
        .andExpect(jsonPath("$.allocations[0].invoiceId").value(sold));
    assertThat(remaining()).startsWith("40.000", "90.000", "110.000");
    voidAs(admin, lastPayment(), "خطأ").andExpect(status().isOk());
    invoicePage(sold)
        .andExpect(jsonPath("$.status").value("UNPAID"))
        .andExpect(jsonPath("$.voidedPayments.length()").value(3));
  }

  /** A stopped customer with an old debt, whose balance was zero. */
  @Test
  void thePaymentOfAStoppedCustomerIsCorrectedAndVoided() throws Exception {
    long payment = pay("240");
    jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", customer);
    correct(admin, payment, "100", "خطأ").andExpect(status().isCreated());
    voidAs(admin, lastPayment(), "خطأ")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.customerBalance").value("240.000"));
  }

  /** TC-16. The replacement is saved already when its log fails. */
  @ParameterizedTest
  @ValueSource(strings = {"CREATE", "CORRECT"})
  void aFailureInTheMiddleKeepsTheWrongPayment(String step) throws Exception {
    long wrong = pay("50");
    String request = correction("5", "خطأ");
    String accepted = accepting(request, send(admin, wrong, "correct/preview", request));
    withoutLogsOf(step, () -> send(admin, wrong, "correct", accepted));
    assertUntouched(wrong);
    assertThat(balance()).isEqualTo("190.000");
    send(admin, wrong, "correct", accepted).andExpect(status().isCreated());
  }

  // ---- the review and the similar payment

  @Test
  void otherNumbersThanTheReviewedOnesAskAgain() throws Exception {
    long wrong = pay("50");
    String request = correction("5", "خطأ");
    outdated(send(admin, wrong, "correct", request));
    String accepted = accepting(request, send(admin, wrong, "correct/preview", request));
    pay("20");
    outdated(send(admin, wrong, "correct", accepted))
        .andExpect(jsonPath("$.data.preview.balanceBefore").value("170.000"))
        .andExpect(jsonPath("$.data.preview.balanceAfter").value("215.000"));
    assertUntouched(wrong);
  }

  /** BR-11: the payment itself is no second payment, but another one of the right amount is. */
  @Test
  void onlyAnotherPaymentIsASimilarOne() throws Exception {
    long wrong = pay("50");
    send(admin, wrong, "correct/preview", correction("50", "خطأ"))
        .andExpect(jsonPath("$.similarPayment").isEmpty());
    long other = pay("5");
    String request = correction("5", "خطأ");
    ResultActions preview =
        send(admin, wrong, "correct/preview", request)
            .andExpect(jsonPath("$.similarPayment.receiptNo").value(receiptNo(other)));
    String accepted = accepting(request, preview);
    send(admin, wrong, "correct", accepted.replace("SIMILAR_PAYMENT", "PRICE_DIFFERS"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.warning").value("SIMILAR_PAYMENT"));
    assertUntouched(wrong);
    send(admin, wrong, "correct", accepted).andExpect(status().isCreated());
  }

  // ---- the same key again

  /** Its answer has the moment of the entry and that of the void. */
  @Test
  void aVoidedPaymentReadsLaterAsInTheAnswer() throws Exception {
    CLOCK.now = NOW.plusNanos(617_447_895);
    long wrong = pay("50");
    String answer = text(voidAs(admin, wrong, "خطأ").andExpect(status().isOk()));
    assertThat(text(receipt(wrong))).isEqualTo(answer);
  }

  @Test
  void theSameCorrectionAgainReturnsTheFirstReplacement() throws Exception {
    CLOCK.now = NOW.plusNanos(617_447_895);
    long wrong = pay("50");
    String request = correction("5", "خطأ");
    String accepted = accepting(request, send(editor, wrong, "correct/preview", request));
    String saved = text(send(editor, wrong, "correct", accepted).andExpect(status().isCreated()));
    // Also when it could not be saved any more
    CLOCK.now = NOW.plus(Duration.ofDays(1));
    for (String same : List.of(accepted, request, request.replace("خطأ", " خطأ "))) {
      assertThat(text(send(editor, wrong, "correct", same).andExpect(status().isOk())))
          .isEqualTo(saved);
    }
    keyUsed(send(editor, wrong, "correct/preview", request))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "حُفظ هذا التصحيح سابقًا بالإيصال R-%d، ولن يتكرر."
                        .formatted(receiptNo(lastPayment()))));
    assertThat(count("payments")).isEqualTo(2);
    assertThat(logs(wrong)).isEqualTo(2);
  }

  @Test
  void theSameKeyForAnythingElseIsRefused() throws Exception {
    long other = pay("7");
    long wrong = pay("50");
    String request = correction("5", "خطأ");
    String accepted = accepting(request, send(admin, wrong, "correct/preview", request));
    send(admin, wrong, "correct", accepted).andExpect(status().isCreated());

    keyUsed(send(admin, wrong, "correct", accepted.replace("\"5\"", "\"6\"")));
    keyUsed(send(admin, wrong, "correct", accepted.replace("خطأ", "سبب آخر")));
    keyUsed(send(admin, other, "correct", accepted));
    keyUsed(send(editor, wrong, "correct", accepted));
    String key = JsonPath.read(request, "$.requestKey");
    // Not the key of a new payment, although all of it is the same
    keyUsed(sendTo("/api/payments", payment(key, "5", null, "null"), admin));
    // Nor the key of a payment or of an invoice for a correction
    for (String table : List.of("payments WHERE replaces_id IS NULL", "invoices")) {
      String used =
          jdbc.queryForObject(
              "SELECT request_key::text FROM " + table + " ORDER BY id LIMIT 1", String.class);
      keyUsed(send(admin, other, "correct", request.replace(key, used)));
    }
    assertUntouched(other);
    assertThat(count("payments")).isEqualTo(3);
  }

  // ---- with the invoice (BR-06, BR-07)

  @Test
  void onceItsPaymentsAreVoidedAnInvoiceIsVoided() throws Exception {
    long one = pay("60");
    long two = pay("30");
    voidInvoice(second)
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INVOICE_HAS_PAYMENTS"))
        .andExpect(jsonPath("$.data.payments.length()").value(2));
    voidAs(admin, one, "خطأ").andExpect(status().isOk());
    // The replacement holds the invoice as the wrong payment did
    correct(admin, two, "50", "خطأ").andExpect(status().isCreated());
    long right = lastPayment();
    voidInvoice(second).andExpect(status().is(422));
    voidAs(admin, right, "خطأ").andExpect(status().isOk());
    voidInvoice(second)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.customerBalance").value("150.000"));
    invoicePage(second)
        .andExpect(jsonPath("$.status").value("VOIDED"))
        .andExpect(jsonPath("$.voidedPayments.length()").value(3));
    alreadyVoided(voidAs(admin, right, "خطأ"));
  }

  // ---- at the same moment

  @Test
  void ofTwoCorrectionsAtOnceOneIsSaved() throws Exception {
    long wrong = pay("50");
    List<Callable<ResultActions>> requests = new ArrayList<>();
    for (String amount : List.of("5", "6")) {
      String request = correction(amount, "خطأ");
      String accepted = accepting(request, send(admin, wrong, "correct/preview", request));
      requests.add(() -> send(admin, wrong, "correct", accepted));
    }
    assertThat(codes(requests)).containsExactlyInAnyOrder(201, 409);
    assertThat(count("payments")).isEqualTo(2);
    assertThat(count("payments WHERE voided_at IS NULL")).isEqualTo(1);
    assertThat(logs(wrong)).isEqualTo(2);
  }

  @Test
  void theSameCorrectionManyTimesAtOnceIsSavedOnce() throws Exception {
    long wrong = pay("50");
    String request = correction("5", "خطأ");
    String accepted = accepting(request, send(admin, wrong, "correct/preview", request));
    List<Integer> codes =
        codes(Collections.nCopies(6, () -> send(admin, wrong, "correct", accepted)));
    assertThat(codes).containsOnlyOnce(201).containsOnly(200, 201);
    assertThat(count("payments")).isEqualTo(2);
    assertThat(balance()).isEqualTo("235.000");
  }

  @Test
  void ofTwoVoidsAtOnceOneSucceeds() throws Exception {
    long payment = pay("50");
    assertThat(codes(Collections.nCopies(2, () -> voidAs(admin, payment, "خطأ"))))
        .containsExactlyInAnyOrder(200, 409);
    assertThat(logs(payment)).isEqualTo(2);
  }

  @Test
  void ofAVoidAndACorrectionAtOnceOneSucceeds() throws Exception {
    long payment = pay("50");
    String request = correction("5", "خطأ");
    String accepted = accepting(request, send(admin, payment, "correct/preview", request));
    List<Integer> codes =
        codes(
            List.of(
                () -> voidAs(admin, payment, "خطأ"),
                () -> send(admin, payment, "correct", accepted)));
    assertThat(codes).isIn(List.of(200, 409), List.of(409, 201));
    assertThat(balance()).isEqualTo(codes.getFirst() == 200 ? "240.000" : "235.000");
  }

  /** The payment was reviewed with the other balance, so it is asked again or it came first. */
  @Test
  void aPaymentAndAVoidAtOnceBothSeeTheTruth() throws Exception {
    long wrong = pay("50");
    String request = payment(key(), "190", null, "null");
    String accepted = accepting(request, sendTo("/api/payments/preview", request, admin));
    List<Integer> codes =
        codes(
            List.of(
                () -> voidAs(admin, wrong, "خطأ"), () -> sendTo("/api/payments", accepted, admin)));
    assertThat(codes).isIn(List.of(200, 201), List.of(200, 409));
    assertThat(balance()).isEqualTo(codes.getLast() == 201 ? "50.000" : "240.000");
  }

  /** Whoever comes second is refused or asked, and never pays more than is owed (BR-04). */
  @Test
  void aPaymentAndACorrectionAtOnceNeverPayTooMuch() throws Exception {
    long wrong = pay("50");
    String more = correction("240", "خطأ");
    String accepted = accepting(more, send(admin, wrong, "correct/preview", more));
    String request = payment(key(), "190", null, "null");
    String paying = accepting(request, sendTo("/api/payments/preview", request, admin));
    List<Integer> codes =
        codes(
            List.of(
                () -> send(admin, wrong, "correct", accepted),
                () -> sendTo("/api/payments", paying, admin)));
    assertThat(codes).isIn(List.of(201, 422), List.of(422, 201));
    assertThat(balance()).isEqualTo("0.000");
  }

  /** The invoice is voided only if the void of its payment came first. */
  @Test
  void aVoidOfThePaymentAndOfItsInvoiceAtOnce() throws Exception {
    long payment = pay("20");
    List<Integer> codes =
        codes(List.of(() -> voidAs(admin, payment, "خطأ"), () -> voidInvoice(first)));
    assertThat(codes).isIn(List.of(200, 200), List.of(200, 422));
    assertThat(paidOnVoided()).isZero();
  }

  /** Every operation at once, many times. A deadlock would answer with a 500. */
  @Test
  void theOperationsNeverBlockEachOther() throws Exception {
    List<Callable<ResultActions>> work = new ArrayList<>();
    for (int i = 0; i < 15; i++) {
      long payment = pay("1." + (100 + i));
      long invoice = i % 2 == 0 ? first : second;
      String request = correction("2." + (100 + i), "خطأ");
      work.add(() ->
          send(
              admin,
              payment,
              "correct",
              accepting(request, send(admin, payment, "correct/preview", request))));
      work.add(() -> voidAs(admin, payment, "خطأ"));
      work.add(() -> voidInvoice(invoice));
      String paying = payment(key(), "3." + (100 + i), null, "null");
      work.add(() ->
          sendTo(
              "/api/payments",
              accepting(paying, sendTo("/api/payments/preview", paying, admin)),
              admin));
    }
    try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
      for (Future<ResultActions> answer : threads.invokeAll(work, 60, TimeUnit.SECONDS)) {
        assertThat(code(answer.get())).isIn(200, 201, 409, 422);
      }
    }
    assertThat(paidOnVoided()).isZero();
    assertThat(count("invoice_balances WHERE remaining < 0")).isZero();
    assertThat(count("payments p JOIN payments w ON w.id = p.replaces_id AND w.voided_at IS NULL"))
        .isZero();
  }

  // ---- helpers

  private static Matcher<Iterable<? extends Integer>> contains(Long... ids) {
    return Matchers.contains(List.of(ids).stream().map(Long::intValue).toArray(Integer[]::new));
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private static String correction(String amount, String reason) {
    return "{\"requestKey\": \"%s\", \"amount\": \"%s\", \"reason\": \"%s\"}"
        .formatted(key(), amount, reason);
  }

  private String payment(String key, String amount, String day, String invoiceIds) {
    return """
    {"requestKey": "%s", "customerId": %d, "amount": "%s", "method": "CASH", "paidAt": %s,
     "invoiceIds": %s}
    """
        .formatted(key, customer, amount, day == null ? null : "\"" + day + "\"", invoiceIds);
  }

  /** Reviewed and saved by the API. */
  private long pay(String amount) throws Exception {
    return send(payment(key(), amount, null, "null"));
  }

  private long pay(String amount, String day) throws Exception {
    return send(payment(key(), amount, day, "null"));
  }

  private long payOn(String amount, Long... invoices) throws Exception {
    return send(payment(key(), amount, null, List.of(invoices).toString()));
  }

  private long send(String request) throws Exception {
    ResultActions preview = sendTo("/api/payments/preview", request, admin);
    sendTo("/api/payments", accepting(request, preview), admin).andExpect(status().isCreated());
    return lastPayment();
  }

  private ResultActions voidAs(CurrentUser user, long payment, String reason) throws Exception {
    return send(user, payment, "void", "{\"reason\": \"%s\"}".formatted(reason));
  }

  private ResultActions voidInvoice(long invoice) throws Exception {
    return sendTo("/api/invoices/" + invoice + "/void", "{\"reason\": \"خطأ\"}", admin);
  }

  /** Reviewed and saved. */
  private ResultActions correct(CurrentUser user, long payment, String amount, String reason)
      throws Exception {
    String request = correction(amount, reason);
    return send(
        user,
        payment,
        "correct",
        accepting(request, send(user, payment, "correct/preview", request)));
  }

  private ResultActions send(CurrentUser user, long payment, String path, String body)
      throws Exception {
    return sendTo("/api/payments/%d/%s".formatted(payment, path), body, user);
  }

  private ResultActions sendTo(String path, String body, CurrentUser user) throws Exception {
    return mvc.perform(
        post(path)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()))));
  }

  private ResultActions read(String path) throws Exception {
    return mvc.perform(
            get(path)
                .with(
                    authentication(
                        UsernamePasswordAuthenticationToken.authenticated(admin, null, List.of()))))
        .andExpect(status().isOk());
  }

  private ResultActions invoicePage(long invoice) throws Exception {
    return read("/api/invoices/" + invoice);
  }

  private ResultActions receipt(long payment) throws Exception {
    return read("/api/payments/" + payment);
  }

  /** Sends all of them while the customer is locked, so that they really meet. */
  private List<Integer> codes(List<Callable<ResultActions>> requests) throws Exception {
    List<Future<ResultActions>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
      tx.executeWithoutResult(status -> {
        customers.findByIdForUpdate(customer);
        requests.forEach(request -> answers.add(threads.submit(request)));
        waitUntilBlocked(requests.size());
      });
      List<Integer> codes = new ArrayList<>();
      for (Future<ResultActions> answer : answers) {
        codes.add(code(answer.get(20, TimeUnit.SECONDS)));
      }
      return codes;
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

  private void withoutLogsOf(String action, Callable<ResultActions> request) {
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> '%s') NOT VALID"
            .formatted(action));
    try {
      assertThat(catchThrowable(request::call)).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private static String text(ResultActions answer) {
    return new String(
        answer.andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
  }

  private static ResultActions alreadyVoided(ResultActions answer) throws Exception {
    return answer
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PAYMENT_ALREADY_VOIDED"));
  }

  private static ResultActions keyUsed(ResultActions answer) throws Exception {
    return answer
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"));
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

  private long invoice(String date, String amount) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (gen_random_uuid(), ?, 'SALE', ?::date, ?::numeric, ?) RETURNING id
        """,
        Long.class,
        customer,
        date,
        amount,
        admin.id());
  }

  /** The invoice of today, sold by the API. */
  private long sellWithFirstPayment(String amount) throws Exception {
    Map<String, Object> product =
        jdbc.queryForMap(
            """
            SELECT id, default_price::text AS price FROM products
            WHERE is_active AND default_price > 20 ORDER BY id LIMIT 1
            """);
    ResultActions sold =
        sendTo(
                "/api/invoices",
                """
                {"requestKey": "%s", "customerId": %d, "firstPayment": {"amount": "%s", "method": "CASH"},
                 "items": [{"productId": %s, "quantity": 1, "unitPrice": "%s"}]}
                """
                    .formatted(key(), customer, amount, product.get("id"), product.get("price")),
                admin)
            .andExpect(status().isCreated());
    return ((Number) JsonPath.read(text(sold), "$.id")).longValue();
  }

  private void assertUntouched(long payment) {
    assertThat(isVoided(payment)).isFalse();
    assertThat(count("payments WHERE replaces_id = " + payment)).isZero();
    // Only that it was saved
    assertThat(logs(payment)).isEqualTo(1);
  }

  private void assertLog(long payment, String action, String before, String after) {
    Map<String, Object> log =
        jdbc.queryForMap(
            """
            SELECT user_id, old_values IS NOT DISTINCT FROM ?::jsonb AS old_ok,
              new_values = ?::jsonb AS new_ok, concat(old_values, new_values) AS found
            FROM audit_logs WHERE entity_type = 'PAYMENT' AND entity_id = ? AND action = ?
            """,
            before,
            after,
            payment,
            action);
    assertThat(log.get("old_ok")).as("" + log.get("found")).isEqualTo(true);
    assertThat(log.get("new_ok")).as("" + log.get("found")).isEqualTo(true);
    assertThat(log.get("user_id")).isEqualTo(admin.id());
  }

  /** Everything in the row but the void columns. */
  private String content(long payment) {
    return jdbc.queryForObject(
        """
        SELECT (to_jsonb(p) - 'voided_at' - 'voided_by' - 'void_reason')::text
        FROM payments p WHERE id = ?
        """,
        String.class,
        payment);
  }

  private List<Map<String, Object>> shares(long payment) {
    return jdbc.queryForList(
        "SELECT * FROM payment_allocations WHERE payment_id = ? ORDER BY id", payment);
  }

  /** On each invoice that counts, the oldest first. */
  private List<String> remaining() {
    return jdbc.queryForList(
        "SELECT remaining::text FROM invoice_balances ORDER BY invoice_date, invoice_no",
        String.class);
  }

  private String balance() {
    return jdbc.queryForObject("SELECT sum(remaining)::text FROM invoice_balances", String.class);
  }

  private long paidOnVoided() {
    return count(
        """
        payment_allocations a JOIN payments p ON p.id = a.payment_id AND p.voided_at IS NULL
        JOIN invoices i ON i.id = a.invoice_id AND i.voided_at IS NOT NULL
        """);
  }

  private boolean isVoided(long payment) {
    return reason(payment) != null;
  }

  private String reason(long payment) {
    return jdbc.queryForObject(
        "SELECT void_reason FROM payments WHERE id = ?", String.class, payment);
  }

  private long receiptNo(long payment) {
    return jdbc.queryForObject("SELECT receipt_no FROM payments WHERE id = ?", Long.class, payment);
  }

  private long invoiceNo(long invoice) {
    return jdbc.queryForObject("SELECT invoice_no FROM invoices WHERE id = ?", Long.class, invoice);
  }

  private long lastPayment() {
    return jdbc.queryForObject("SELECT max(id) FROM payments", Long.class);
  }

  private long count(String from) {
    return jdbc.queryForObject("SELECT count(*) FROM " + from, Long.class);
  }

  private long logs(long payment) {
    return count("audit_logs WHERE entity_type = 'PAYMENT' AND entity_id = " + payment);
  }
}
