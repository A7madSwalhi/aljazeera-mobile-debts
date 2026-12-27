package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.users.Role;
import java.sql.Timestamp;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** Old debts from the notebook (FR-12, UC-05), with a new customer and for one who is saved. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpeningBalanceIT {

  /** 11:00 in Amman. */
  private static final Instant NOW = Instant.parse("2026-12-26T08:00:00Z");

  private static final MovableClock CLOCK = new MovableClock(NOW);
  private static final String TODAY = "2026-12-26";
  private static final String PHONE = "0790000101";
  private static final String AMOUNT_ERROR = "أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى";
  private static final String FUTURE = "تاريخ الدين لا يمكن أن يكون في المستقبل";
  private static final String STOPPED = "هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا";

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private CustomerRepository customers;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser admin;
  private long customer;

  static Clock clock() {
    return CLOCK;
  }

  @BeforeEach
  void oneCustomer() {
    CLOCK.now = NOW;
    admin = insertAdmin();
    customer = insertCustomer("محمد العلي");
  }

  @AfterEach
  void removeAll() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
  }

  // ---- a customer who is saved already

  /** TC-35, BR-25 */
  @Test
  void anOldDebtRaisesTheBalanceAndNotTheNumberOfInvoices() throws Exception {
    insertSale(customer, "2026-12-01", "150");

    add(customer, debt(key(), "٤٠", "2025-03-10", "  صفحة  12 "))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$").value(aMapWithSize(3)))
        .andExpect(jsonPath("$.id").value(debtColumn("id", Long.class)))
        .andExpect(jsonPath("$.invoiceNo").value(debtColumn("invoice_no", Long.class)))
        .andExpect(jsonPath("$.totalAmount").value("40.000"));

    inList(customer, true, 1, "190.000");
    assertThat(
            jdbc.queryForObject(
                """
                SELECT concat_ws('|', customer_id, invoice_date, coalesce(due_date::text, '-'),
                  total_amount, notes, created_by)
                FROM invoices WHERE type = 'OPENING_BALANCE'
                """,
                String.class))
        .isEqualTo("%d|2025-03-10|-|40.000|صفحة 12|%d".formatted(customer, admin.id()));
    // BR-15: the day of the debt is not the moment of the entry
    assertThat(debtColumn("created_at", Timestamp.class).toInstant()).isEqualTo(NOW);
    assertThat(count("invoice_items")).isZero();
  }

  @Test
  void anOldDebtIsLoggedWithItsType() throws Exception {
    add(customer, debt(key(), "40.5", "2025-03-10", "صفحة 12")).andExpect(status().isCreated());

    Map<String, Object> log =
        jdbc.queryForMap(
            """
            SELECT user_id, action, old_values, new_values = ?::jsonb AS as_expected,
              new_values::text AS found
            FROM audit_logs WHERE entity_type = 'INVOICE' AND entity_id = ?
            """,
            """
            {"invoiceNo": %d, "type": "OPENING_BALANCE", "customerId": %d,
             "customerName": "محمد العلي", "invoiceDate": "2025-03-10", "totalAmount": "40.500",
             "notes": "صفحة 12"}
            """
                .formatted(debtColumn("invoice_no", Long.class), customer),
            debtColumn("id", Long.class));
    assertThat(log.get("as_expected")).as("" + log.get("found")).isEqualTo(true);
    assertThat(log.get("user_id")).isEqualTo(admin.id());
    assertThat(log.get("action")).isEqualTo("CREATE");
    assertThat(log.get("old_values")).isNull();
  }

  /** What S-26 needs to pay the oldest first: the view gives the debt its place by its date. */
  @Test
  void anOldDebtStandsBeforeTheInvoicesAfterItAndTakesPayments() throws Exception {
    long sale = insertSale(customer, "2026-12-01", "150");
    long earlierSale = insertSale(customer, "2025-01-01", "20");
    add(customer, debt(key(), "40", "2025-03-10", null)).andExpect(status().isCreated());
    long debt = debtColumn("id", Long.class);

    assertThat(
            jdbc.queryForList(
                "SELECT invoice_id FROM invoice_balances ORDER BY invoice_date, invoice_no",
                Long.class))
        .containsExactly(earlierSale, debt, sale);

    pay(customer, debt, "15");
    inList(customer, true, 2, "195.000");
  }

  @Test
  void aCustomerMayHaveManyOldDebts() throws Exception {
    add(customer, debt(key(), "40", "2025-03-10", null)).andExpect(status().isCreated());
    add(customer, debt(key(), "40", "2025-03-10", null)).andExpect(status().isCreated());
    inList(customer, true, 0, "80.000");
  }

  @Test
  void anUnknownCustomerIsNotFound() throws Exception {
    add(-1, debt(key(), "40", "2025-03-10", null))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
  }

  // ---- a stopped customer

  /** The owner, 2026-12-26: only a debt of today is new. The day is the one in Amman. */
  @ParameterizedTest
  @CsvSource({
    "2026-12-26T20:59:59Z, 2026-12-25, 2026-12-26, 2026-12-27",
    "2026-12-26T21:00:00Z, 2026-12-26, 2026-12-27, 2026-12-28"
  })
  void aStoppedCustomerGetsOnlyADebtFromBeforeToday(
      Instant now, String yesterday, String today, String tomorrow) throws Exception {
    CLOCK.now = now;
    setActive(customer, false).andExpect(status().isNoContent());

    refused(add(customer, debt(key(), "40", tomorrow, null)), Map.of("date", FUTURE));
    refused(add(customer, debt(key(), "40", today, null)), Map.of("date", STOPPED));
    assertThat(count("invoices")).isZero();

    add(customer, debt(key(), "40", yesterday, null)).andExpect(status().isCreated());
    inList(customer, false, 0, "40.000");
  }

  /** BR-09 is about stopping, so whoever is stopped with a debt can come back, and then stays. */
  @Test
  void aStoppedCustomerWithAnOldDebtIsActivatedAndNotStoppedAgain() throws Exception {
    setActive(customer, false).andExpect(status().isNoContent());
    add(customer, debt(key(), "40", "2025-03-10", null)).andExpect(status().isCreated());

    setActive(customer, false).andExpect(status().isNoContent());
    setActive(customer, true).andExpect(status().isNoContent());
    setActive(customer, false)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CUSTOMER_HAS_BALANCE"));
  }

  @Test
  void aCustomerStoppedWhileTheDebtWaitsIsJudgedAsStopped() throws Exception {
    List<Integer> answers =
        together(
            () -> {
              customers.findByIdForUpdate(customer);
              jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", customer);
            },
            List.of(
                () -> code(add(customer, debt(key(), "40", TODAY, null))),
                () -> code(add(customer, debt(key(), "40", "2026-12-25", null)))));
    assertThat(answers).containsExactly(422, 201);
    inList(customer, false, 0, "40.000");
  }

  /** The debt was of today when it was sent, and is of yesterday once its turn comes. */
  @Test
  void theDayIsReadAfterTheWait() throws Exception {
    CLOCK.now = Instant.parse("2026-12-26T20:59:59Z");
    List<Integer> answers =
        together(
            () -> {
              customers.findByIdForUpdate(customer);
              jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", customer);
            },
            () -> CLOCK.now = Instant.parse("2026-12-26T21:00:00Z"),
            List.of(() -> code(add(customer, debt(key(), "40", TODAY, null)))));
    assertThat(answers).containsExactly(201);
  }

  @ParameterizedTest
  @ValueSource(strings = {TODAY, "2025-03-10"})
  void aDebtAndAStopAtOnceFollowTheRulesInEitherOrder(String date) throws Exception {
    for (int i = 0; i < 10; i++) {
      long next = insertCustomer("زبون " + i);
      List<Integer> answers =
          together(
              () -> customers.findByIdForUpdate(next),
              List.of(
                  () -> code(add(next, debt(key(), "40", date, null))),
                  () -> code(setActive(next, false))));
      // The debt first, so BR-09 refuses the stop. Or the stop first, which only today minds
      assertThat(answers)
          .isIn(List.of(201, 422), date.equals(TODAY) ? List.of(422, 204) : List.of(201, 204));
    }
  }

  // ---- with a new customer

  @Test
  void aNewCustomerAndTheOldDebtAreSavedTogether() throws Exception {
    long id = createdId(create("سارة", "0780000102", debt(key(), "85.5", "2025-03-10", "دفتر 2")));

    inList(id, true, 0, "85.500");
    assertThat(debtColumn("customer_id", Long.class)).isEqualTo(id);
    assertThat(debtColumn("notes", String.class)).isEqualTo("دفتر 2");
    assertThat(customerLogs(id)).isEqualTo(1);
    assertThat(debtLogs()).isEqualTo(1);
  }

  @Test
  void withoutAnOldDebtACustomerIsAddedAsBefore() throws Exception {
    long id = createdId(create("سارة", "0780000102", "null"));
    inList(id, true, 0, "0.000");
    assertThat(count("invoices")).isZero();
  }

  @Test
  void everyWrongFieldIsReportedAtOnce() throws Exception {
    refused(
        create(" ", "0780000102", debt(key(), "0", "2026-12-27", "ص".repeat(501))),
        Map.of(
            "fullName",
            "اكتب اسم الزبون",
            "openingBalance.amount",
            AMOUNT_ERROR,
            "openingBalance.date",
            FUTURE,
            "openingBalance.notes",
            "الملاحظة 500 حرف على الأكثر"));
    refused(
        add(customer, "{\"requestKey\": \"%s\"}".formatted(key())),
        Map.of("amount", AMOUNT_ERROR, "date", "اختر تاريخ الدين"));
    assertThat(count("customers")).isEqualTo(1);
    assertThat(count("invoices")).isZero();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"amount\": \"40\", \"date\": \"2025-03-10\"}",
        "{\"requestKey\": \"1\", \"amount\": \"40\", \"date\": \"2025-03-10\"}",
        "{\"requestKey\": \"0b8f7c1e-5d0a-4c55-9d5e-2f1f6b1f7a10\", \"amount\": \"40\","
            + " \"date\": \"10/03/2025\"}"
      })
  void aDebtThatNoFormSendsIsMalformed(String debt) throws Exception {
    for (ResultActions answer : List.of(add(customer, debt), create("سارة", "0780000102", debt))) {
      answer
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
    assertThat(count("customers")).isEqualTo(1);
  }

  /** The question comes before anything is saved, and the key is still free after it. */
  @Test
  void aRepeatedPhoneIsAskedAboutBeforeTheDebtIsSaved() throws Exception {
    String debt = debt(key(), "40", "2025-03-10", null);
    create("سارة", PHONE, debt)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.warning").value("DUPLICATE_PHONE"));
    assertThat(count("invoices")).isZero();

    long id = createdId(create("سارة", PHONE, debt, "\"DUPLICATE_PHONE\""));
    inList(id, true, 0, "40.000");
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @ParameterizedTest
  @ValueSource(strings = {"CUSTOMER", "INVOICE"})
  void ifEitherLogFailsNothingIsSavedAndTheKeyStaysFree(String entityType) throws Exception {
    String debt = debt(key(), "40", "2025-03-10", null);
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (entity_type <> '%s') NOT VALID"
            .formatted(entityType));
    try {
      assertThat(catchThrowable(() -> create("سارة", "0780000102", debt))).isNotNull();
      if (entityType.equals("INVOICE")) {
        assertThat(catchThrowable(() -> add(customer, debt))).isNotNull();
      }
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    assertThat(count("customers")).isEqualTo(1);
    assertThat(count("invoices")).isZero();

    create("سارة", "0780000102", debt).andExpect(status().isCreated());
  }

  // ---- who

  /** BR-17. AccessIT tries the other endpoint as every role. */
  @Test
  void onlyAnAdminBringsAnOldDebtWithANewCustomer() throws Exception {
    CurrentUser clerk =
        new CurrentUser(
            admin.id(),
            "clerk",
            "موظف",
            Role.CUSTOM,
            false,
            List.of("CUSTOMERS:view", "CUSTOMERS:create", "INVOICES:create", "PAYMENTS:create"));
    // Refused before the content is checked
    for (String debt :
        List.of(debt(key(), "40", "2025-03-10", null), debt(key(), "0", null, null))) {
      perform(post("/api/customers").content(customerBody("سارة", "0780000102", debt, "")), clerk)
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
    perform(post(address(customer)).content(debt(key(), "40", "2025-03-10", null)), clerk)
        .andExpect(status().isForbidden());
    assertThat(count("customers")).isEqualTo(1);
    assertThat(count("invoices")).isZero();

    perform(post("/api/customers").content(customerBody("سارة", "0780000102", "null", "")), clerk)
        .andExpect(status().isCreated());
  }

  @Test
  void anEditNeverSavesADebt() throws Exception {
    String body = customerBody("محمد", PHONE, debt(key(), "40", "2025-03-10", null), "");
    perform(put("/api/customers/{id}", customer).content(edit(body)), admin)
        .andExpect(status().isNoContent());
    assertThat(count("invoices")).isZero();
  }

  // ---- the day

  /** BR-15. The day changes in Amman three hours before it does in UTC. */
  @ParameterizedTest
  @CsvSource({
    "2026-12-26T20:59:59Z, 2026-12-26, 2026-12-27",
    "2026-12-26T21:00:00Z, 2026-12-27, 2026-12-28"
  })
  void theDebtIsNeverAfterTodayInAmman(Instant now, String today, String tomorrow)
      throws Exception {
    CLOCK.now = now;
    refused(add(customer, debt(key(), "40", tomorrow, null)), Map.of("date", FUTURE));
    refused(
        create("سارة", "0780000102", debt(key(), "40", tomorrow, null)),
        Map.of("openingBalance.date", FUTURE));

    add(customer, debt(key(), "40", today, null)).andExpect(status().isCreated());
    assertThat(debtColumn("invoice_date::text", String.class)).isEqualTo(today);
    assertThat(debtColumn("created_at", Timestamp.class).toInstant()).isEqualTo(now);
  }

  // ---- the same key again

  /** NFR-08. The answer was lost, and the customer was stopped before the user tries again. */
  @Test
  void theSameDebtAgainReturnsTheFirstOne() throws Exception {
    String key = key();
    String first = body(add(customer, debt(key, "40", TODAY, "صفحة 12")), 201);
    jdbc.update("UPDATE customers SET is_active = false");

    // The same values, typed in another way
    String again = body(add(customer, debt(key, "٤٠٫٠", TODAY, " صفحة 12 ")), 200);
    assertThat(again).isEqualTo(first);
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(debtLogs()).isEqualTo(1);
  }

  @Test
  void theSameNewCustomerAgainIsNotAddedTwice() throws Exception {
    String debt = debt(key(), "40", "2025-03-10", null);
    long id = createdId(create("سارة", "0780000102", debt));

    // Without a question about the phone, which is that of the customer itself
    create(" سارة ", "٠٧٨ ٠٠٠ ٠١٠٢", debt)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", is(Map.of("id", (int) id))));
    assertThat(count("customers")).isEqualTo(2);
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(customerLogs(id)).isEqualTo(1);
    assertThat(debtLogs()).isEqualTo(1);
  }

  @Test
  void theSameKeyWithOtherContentIsRefused() throws Exception {
    String key = key();
    long second = insertCustomer("خالد النمر");
    String debt = debt(key, "40", "2025-03-10", "صفحة 12");
    add(customer, debt).andExpect(status().isCreated());

    keyUsed(add(customer, debt(key, "40.001", "2025-03-10", "صفحة 12")));
    keyUsed(add(customer, debt(key, "40", "2025-03-11", "صفحة 12")));
    keyUsed(add(customer, debt(key, "40", "2025-03-10", null)));
    keyUsed(add(second, debt));
    keyUsed(create("محمد العلي", "0780000102", debt));
    keyUsed(create("سارة", PHONE, debt));
    admin = insertAdmin();
    keyUsed(add(customer, debt));
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(count("customers")).isEqualTo(2);
  }

  @Test
  void theKeyOfASaleIsRefused() throws Exception {
    insertSale(customer, "2025-03-10", "40");
    String key = jdbc.queryForObject("SELECT request_key::text FROM invoices", String.class);
    keyUsed(add(customer, debt(key, "40", "2025-03-10", null)));
  }

  @Test
  void theKeyOfAPaymentIsRefused() throws Exception {
    pay(customer, insertSale(customer, "2026-12-01", "150"), "15");
    Map<String, Object> payment =
        jdbc.queryForMap("SELECT request_key::text AS key, receipt_no FROM payments");
    String debt = debt((String) payment.get("key"), "40", "2025-03-10", null);
    for (ResultActions answer : List.of(add(customer, debt), create("سارة", "0780000102", debt))) {
      answer
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"))
          .andExpect(
              jsonPath("$.detail")
                  .value(
                      "حُفظت بهذا الطلب دفعة سابقًا بالإيصال R-%d، ولم يُحفظ الدين القديم."
                          .formatted(payment.get("receipt_no"))));
    }
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(count("customers")).isEqualTo(1);
  }

  /** S-24 on a debt saved by this story: voided, or kept as it was. */
  @Test
  void anOldDebtIsVoidedAndNeverCorrected() throws Exception {
    add(customer, debt(key(), "40", "2025-03-10", null)).andExpect(status().isCreated());
    long debt = debtColumn("id", Long.class);
    String correction =
        """
        {"reason": "المبلغ خطأ", "replacement": {"requestKey": "%s", "customerId": %d, "items": [
          {"productId": 1, "quantity": 1, "unitPrice": "30"}]}}
        """
            .formatted(key(), customer);
    perform(post("/api/invoices/{id}/correct", debt).content(correction), admin)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("OPENING_BALANCE_NOT_CORRECTABLE"));
    inList(customer, true, 0, "40.000");

    perform(post("/api/invoices/{id}/void", debt).content("{\"reason\": \"المبلغ خطأ\"}"), admin)
        .andExpect(status().isOk());
    inList(customer, true, 0, "0.000");
  }

  @Test
  void aSaleWithTheKeyOfAnOldDebtIsRefused() throws Exception {
    String key = key();
    add(customer, debt(key, "40", TODAY, null)).andExpect(status().isCreated());
    String sale =
        """
        {"requestKey": "%s", "customerId": %d, "items": [
          {"productId": %d, "quantity": 1, "unitPrice": "40"}]}
        """
            .formatted(
                key, customer, jdbc.queryForObject("SELECT min(id) FROM products", Long.class));
    perform(post("/api/invoices").content(sale), admin)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"));
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(count("invoice_items")).isZero();
  }

  // ---- at the same moment

  @Test
  void theSameDebtManyTimesAtOnceIsSavedOnce() throws Exception {
    String debt = debt(key(), "40", "2025-03-10", null);
    Callable<Integer> request = () -> code(add(customer, debt));
    List<Integer> answers =
        together(
            () -> customers.findByIdForUpdate(customer),
            List.of(request, request, request, request));

    assertThat(answers).containsExactlyInAnyOrder(201, 200, 200, 200);
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(debtLogs()).isEqualTo(1);
  }

  @Test
  void theSameNewCustomerManyTimesAtOnceIsSavedOnce() throws Exception {
    String debt = debt(key(), "40", "2025-03-10", null);
    Callable<String> request =
        () -> {
          var response = create("سارة", "0780000102", debt).andReturn().getResponse();
          return response.getStatus() + response.getContentAsString();
        };
    List<String> answers =
        together(customers::lockTable, List.of(request, request, request, request));

    assertThat(answers.stream().map(answer -> answer.substring(0, 3)))
        .containsExactlyInAnyOrder("201", "200", "200", "200");
    assertThat(answers.stream().map(answer -> answer.substring(3)).distinct()).hasSize(1);
    assertThat(count("customers")).isEqualTo(2);
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(debtLogs()).isEqualTo(1);
  }

  /** Every order of the locks at once, many times. A deadlock would answer with a 500. */
  @Test
  void debtsNewCustomersAndEditsNeverBlockEachOther() throws Exception {
    String edit = customerBody("محمد", PHONE, "null", "\"DUPLICATE_PHONE\"");
    List<Callable<Integer>> work = new ArrayList<>();
    for (int i = 0; i < 25; i++) {
      String shared = debt(key(), "40", "2025-03-10", null);
      String phone = "07800001%02d".formatted(i);
      work.add(() -> code(add(customer, shared)));
      work.add(() -> code(create("سارة", phone, shared)));
      work.add(() -> code(create("سارة", phone, shared)));
      work.add(
          () -> code(perform(put("/api/customers/{id}", customer).content(edit(edit)), admin)));
      work.add(() -> code(setActive(customer, false)));
    }
    List<Integer> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
      for (Future<Integer> answer : threads.invokeAll(work, 60, TimeUnit.SECONDS)) {
        answers.add(answer.get());
      }
    }
    assertThat(answers).allSatisfy(answer -> assertThat(answer).isIn(200, 201, 204, 409, 422));
    // One debt for every key, whoever came first with it
    assertThat(count("invoices")).isEqualTo(25);
  }

  // ---- helpers

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private static String address(long customerId) {
    return "/api/customers/" + customerId + "/opening-balances";
  }

  private static String debt(String key, String amount, String date, String notes) {
    return "{\"requestKey\": \"%s\", \"amount\": \"%s\", \"date\": %s, \"notes\": %s}"
        .formatted(key, amount, quoted(date), quoted(notes));
  }

  private static String quoted(String text) {
    return text == null ? null : "\"" + text + "\"";
  }

  private static String customerBody(String name, String phone, String debt, String confirmed) {
    return "{\"fullName\": \"%s\", \"phone\": \"%s\", \"openingBalance\": %s, \"confirmed\": [%s]}"
        .formatted(name, phone, debt, confirmed);
  }

  /** The body with the moment of the values as they are now. */
  private String edit(String body) {
    Instant seen =
        jdbc.queryForObject(
                "SELECT updated_at FROM customers WHERE id = ?", Timestamp.class, customer)
            .toInstant();
    return body.replaceFirst("\\{", "{\"updatedAt\": \"" + seen + "\", ");
  }

  private ResultActions add(long customerId, String debt) throws Exception {
    return perform(post(address(customerId)).content(debt), admin);
  }

  private ResultActions create(String name, String phone, String debt) throws Exception {
    return create(name, phone, debt, "");
  }

  private ResultActions create(String name, String phone, String debt, String confirmed)
      throws Exception {
    return perform(
        post("/api/customers").content(customerBody(name, phone, debt, confirmed)), admin);
  }

  private ResultActions setActive(long id, boolean active) throws Exception {
    return perform(
        post("/api/customers/{id}/status", id).content("{\"active\": %s}".formatted(active)),
        admin);
  }

  private ResultActions perform(MockHttpServletRequestBuilder request, CurrentUser user)
      throws Exception {
    return mvc.perform(
        request
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(user, null, List.of())))
            .contentType(MediaType.APPLICATION_JSON));
  }

  private void inList(long id, boolean active, int invoiceCount, String remaining)
      throws Exception {
    String line = "$.items[?(@.id == %d)].".formatted(id);
    perform(get("/api/customers"), admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath(line + "active").value(active))
        .andExpect(jsonPath(line + "invoiceCount").value(invoiceCount))
        .andExpect(jsonPath(line + "remaining").value(remaining));
  }

  private static void refused(ResultActions answer, Map<String, String> errors) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors", is(errors)));
  }

  private static void keyUsed(ResultActions answer) throws Exception {
    answer
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "حُفظت هذه العملية سابقًا للزبون محمد العلي بقيمة 40.000 د.أ وبمحتوى مختلف،"
                        + " ولم يُحفظ التعديل."));
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private static String body(ResultActions answer, int status) throws Exception {
    return answer.andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
  }

  private long createdId(ResultActions answer) throws Exception {
    long id = jdbc.queryForObject("SELECT max(id) FROM customers", Long.class);
    answer.andExpect(status().isCreated()).andExpect(jsonPath("$", is(Map.of("id", (int) id))));
    return id;
  }

  private CurrentUser insertAdmin() {
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES (?, '-', 'سارة', 'ADMIN', false) RETURNING id
            """,
            Long.class,
            UUID.randomUUID().toString().substring(0, 30));
    return new CurrentUser(id, "user", "سارة", Role.ADMIN, false, List.of());
  }

  private long insertCustomer(String name) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, ?) RETURNING id",
        Long.class,
        name,
        PHONE);
  }

  private long insertSale(long customerId, String date, String amount) {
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

  private void pay(long customerId, long invoiceId, String amount) {
    jdbc.update(
        """
        WITH p AS (
          INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
          VALUES (gen_random_uuid(), ?, ?::numeric, 'CASH', '2026-12-26', ?) RETURNING id, amount)
        INSERT INTO payment_allocations (payment_id, invoice_id, amount)
        SELECT id, ?, amount FROM p
        """,
        customerId,
        amount,
        admin.id(),
        invoiceId);
  }

  private <T> T debtColumn(String column, Class<T> type) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM invoices WHERE type = 'OPENING_BALANCE'", type);
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  private long customerLogs(long id) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE entity_type = 'CUSTOMER' AND entity_id = ?",
        Long.class,
        id);
  }

  /** The logs of the debts of this test: nobody can empty the table. */
  private long debtLogs() {
    return jdbc.queryForObject(
        """
        SELECT count(*) FROM audit_logs
        WHERE entity_type = 'INVOICE' AND entity_id IN (SELECT id FROM invoices)
        """,
        Long.class);
  }

  private <T> List<T> together(Runnable first, List<Callable<T>> requests) throws Exception {
    return together(first, () -> {}, requests);
  }

  /**
   * @param first runs in a transaction that ends only when all the requests wait for it
   * @param last runs in it while they wait
   */
  private <T> List<T> together(Runnable first, Runnable last, List<Callable<T>> requests)
      throws Exception {
    List<Future<T>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
      tx.executeWithoutResult(status -> {
        first.run();
        requests.forEach(request -> answers.add(threads.submit(request)));
        waitUntilBlocked(requests.size());
        last.run();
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
