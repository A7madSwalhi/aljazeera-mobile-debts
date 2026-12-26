package com.aljazeera.debts.debtors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.users.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** The home page: who owes and who is late (FR-08, UC-07, BR-21). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DebtorsIT {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 25);

  /** 23:59 in Amman, when the day of the server in UTC is still far from its end. */
  private static final Instant NOW = Instant.parse("2026-12-25T20:59:00Z");

  private static final MovableClock CLOCK = new MovableClock(NOW);
  private static final CurrentUser OWNER = user(Role.ADMIN);

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private long seller;

  static Clock clock() {
    return CLOCK;
  }

  /** In a transaction that is rolled back, so the other tests see only the seed. */
  @BeforeEach
  void aSeller() {
    CLOCK.now = NOW;
    seller =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('debtors', '-', 'سارة', 'VIEWER') RETURNING id
            """,
            Long.class);
  }

  // ---- the page

  /** The names, days and amounts of design/screens/desktop/Main.png. */
  @Test
  void thePageOfTheDesign() throws Exception {
    long layth = customer("ليث قاسم", "0790000104");
    pay(invoice(layth, 40, "62.250"), 15, "20");
    long rana = customer("رنا عودة", "0770000105");
    invoice(rana, 35, "70");
    long sara = customer("سارة حداد", "0780000102");
    pay(invoice(sara, 60, "100.500"), 7, "15");
    long khaled = customer("خالد النمر", "0790000103");
    pay(invoice(khaled, 90, "400"), 53, "80");
    long mohammad = customer("محمد العلي", "0790000101");
    pay(invoice(mohammad, 40, "200"), 0, "50");

    search("")
        .andExpect(
            content()
                .json(
                    """
                    {"totals": {"debt": "667.750", "lateDebt": "390.000",
                                "collectedToday": "50.000", "debtors": 5},
                     "items": [
                       {"id": %d, "fullName": "خالد النمر", "phone": "0790000103",
                        "lastPayment": "2026-11-02", "late": true, "remaining": "320.000"},
                       {"id": %d, "fullName": "محمد العلي", "phone": "0790000101",
                        "lastPayment": "2026-12-25", "late": false, "remaining": "150.000"},
                       {"id": %d, "fullName": "سارة حداد", "phone": "0780000102",
                        "lastPayment": "2026-12-18", "late": false, "remaining": "85.500"},
                       {"id": %d, "fullName": "رنا عودة", "phone": "0770000105",
                        "lastPayment": null, "late": true, "remaining": "70.000"},
                       {"id": %d, "fullName": "ليث قاسم", "phone": "0790000104",
                        "lastPayment": "2026-12-10", "late": false, "remaining": "42.250"}],
                     "page": 0, "size": 20, "total": 5}
                    """
                        .formatted(khaled, mohammad, sara, rana, layth),
                    JsonCompareMode.STRICT));
  }

  @Test
  void aShopWithoutDebts() throws Exception {
    pay(invoice(customer("ليث قاسم", "0790000104"), 40, "30"), 10, "30");
    customer("هبة ناصر", "0790000105");

    search("")
        .andExpect(
            content()
                .json(
                    """
                    {"totals": {"debt": "0.000", "lateDebt": "0.000", "collectedToday": "0.000",
                                "debtors": 0},
                     "items": [], "page": 0, "size": 20, "total": 0}
                    """,
                    JsonCompareMode.STRICT));
  }

  /** BR-01: an old debt counts, a voided invoice does not, and a voided payment is owed again. */
  @Test
  void theDebtIsWhatTheMovementsLeave() throws Exception {
    long customer = customer("محمد العلي", "0790000101");
    invoice(customer, 10, "0.001");
    jdbc.update(
        "UPDATE invoices SET type = 'OPENING_BALANCE' WHERE id = ?",
        invoice(customer, 400, "40.500"));
    voidRow("invoices", invoice(customer, 5, "99"));
    long sale = invoice(customer, 3, "100");
    pay(sale, 2, "25");
    voidRow("payments", pay(sale, 1, "30"));

    search("")
        .andExpect(jsonPath("$.items[0].remaining").value("115.501"))
        .andExpect(jsonPath("$.items[0].lastPayment").value("2026-12-23"))
        .andExpect(jsonPath("$.totals.debt").value("115.501"));
  }

  /** The owner's decision: a stopped customer may owe an old debt. */
  @Test
  void aStoppedCustomerWhoOwesIsCounted() throws Exception {
    long stopped = customer("عمر زيدان", "0770000107");
    invoice(stopped, 400, "12.5");
    jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", stopped);

    search("")
        .andExpect(jsonPath("$.items[0].fullName").value("عمر زيدان"))
        .andExpect(jsonPath("$.items[0].late").value(true))
        .andExpect(jsonPath("$.totals.debt").value("12.500"))
        .andExpect(jsonPath("$.totals.lateDebt").value("12.500"))
        .andExpect(jsonPath("$.totals.debtors").value(1));
  }

  // ---- collected today

  /** By the day of the payment (BR-22), whoever paid and whenever it was typed. */
  @Test
  void collectedTodayIsThePaymentsOfToday() throws Exception {
    long owes = invoice(customer("محمد العلي", "0790000101"), 0, "200");
    // Also a first payment: it has the day of its invoice
    pay(owes, 0, "50");
    pay(owes, 1, "7");
    long settled = invoice(customer("ليث قاسم", "0790000104"), 9, "30.250");
    pay(settled, 0, "30.250");
    voidRow("payments", pay(owes, 0, "11"));
    // Typed today with a past date
    long past = pay(owes, 20, "13");
    jdbc.update("UPDATE payments SET created_at = '2026-12-25T10:00:00Z' WHERE id = ?", past);

    search("").andExpect(jsonPath("$.totals.collectedToday").value("80.250"));
  }

  @Test
  void theDayChangesAtMidnightInAmman() throws Exception {
    long rana = customer("رنا عودة", "0770000105");
    invoice(rana, 30, "70");
    long due = customer("خالد النمر", "0790000103");
    long sale = invoice(due, 5, "10");
    jdbc.update("UPDATE invoices SET due_date = ? WHERE id = ?", TODAY, sale);
    pay(sale, 0, "2");
    search("")
        .andExpect(jsonPath("$.totals.lateDebt").value("0.000"))
        .andExpect(jsonPath("$.totals.collectedToday").value("2.000"));

    // Still 25/12 in UTC
    CLOCK.now = Instant.parse("2026-12-25T21:00:00Z");
    search("")
        .andExpect(jsonPath("$.totals.lateDebt").value("78.000"))
        .andExpect(jsonPath("$.totals.collectedToday").value("0.000"));
  }

  // ---- late (BR-21)

  /** TC-31. The invoice is much older: only the last payment counts. */
  @ParameterizedTest
  @CsvSource({"0, false", "30, false", "31, true", "365, true"})
  void lateByTheLastPayment(int days, boolean late) throws Exception {
    long sale = invoice(customer("محمد العلي", "0790000101"), 500, "60");
    pay(sale, 400, "20");
    pay(sale, days, "30");
    expectLate(late);
  }

  @ParameterizedTest
  @CsvSource({"0, false", "30, false", "31, true"})
  void lateByTheOldestInvoiceOfWhoNeverPaid(int days, boolean late) throws Exception {
    long customer = customer("رنا عودة", "0770000105");
    invoice(customer, days, "60");
    invoice(customer, 0, "10");
    expectLate(late);
  }

  /** The due day itself is still in time. The payment of today does not help. */
  @ParameterizedTest
  @CsvSource({"-1, false", "0, false", "1, true"})
  void lateByTheDueDateOfAnOpenInvoice(int daysAgo, boolean late) throws Exception {
    long customer = customer("محمد العلي", "0790000101");
    long sale = invoice(customer, 10, "60");
    setDue(sale, daysAgo);
    invoice(customer, 2, "5");
    pay(sale, 0, "1");
    expectLate(late);
  }

  @Test
  void aSettledOrVoidedInvoiceIsNeverOverdue() throws Exception {
    long customer = customer("محمد العلي", "0790000101");
    long settled = invoice(customer, 20, "60");
    setDue(settled, 5);
    pay(settled, 4, "60");
    long voided = invoice(customer, 90, "60");
    setDue(voided, 80);
    voidRow("invoices", voided);
    invoice(customer, 1, "5");
    expectLate(false);
  }

  @Test
  void aVoidedLastPaymentLeavesTheOneBeforeIt() throws Exception {
    long sale = invoice(customer("محمد العلي", "0790000101"), 60, "60");
    pay(sale, 31, "20");
    long last = pay(sale, 3, "10");
    expectLate(false);
    voidRow("payments", last);
    expectLate(true).andExpect(jsonPath("$.items[0].lastPayment").value("2026-11-24"));
  }

  @ParameterizedTest
  @CsvSource({"30, false", "31, true"})
  void aVoidedOnlyPaymentMeansNeverPaid(int days, boolean late) throws Exception {
    long sale = invoice(customer("محمد العلي", "0790000101"), days, "60");
    voidRow("payments", pay(sale, 3, "10"));
    expectLate(late).andExpect(jsonPath("$.items[0].lastPayment").value(nullValue()));
  }

  /** Paid in full long ago, and past the due date: nothing is owed, so nothing is late. */
  @Test
  void aBalanceOfZeroIsNotLate() throws Exception {
    long sale = invoice(customer("ليث قاسم", "0790000104"), 400, "60");
    setDue(sale, 390);
    pay(sale, 300, "60");
    search("", "late", "true")
        .andExpect(jsonPath("$.total").value(0))
        .andExpect(jsonPath("$.totals.lateDebt").value("0.000"));
  }

  /** The days come from the settings at the time of the request. */
  @Test
  void theDaysOfTheSettingsCountAtOnce() throws Exception {
    pay(invoice(customer("محمد العلي", "0790000101"), 60, "60"), 11, "20");
    expectLate(false);
    jdbc.update("UPDATE settings SET late_days = 10");
    expectLate(true);
    jdbc.update("UPDATE settings SET late_days = 11");
    expectLate(false);
    jdbc.update("UPDATE settings SET late_days = 2147483647");
    expectLate(false);
  }

  // ---- finding

  /** As in the customers list. The totals stay those of the whole shop. */
  @Test
  void theSearchIsThatOfTheCustomers() throws Exception {
    invoice(customer("أحمد النمر", "0790000103"), 1, "40");
    invoice(customer("فاطمة 100%", "0770000107"), 1, "30");
    customer("أحمد حداد", "0790000108");

    for (String q : List.of("احمد", " إحمد   النمر ", "0103", "٠٧٩ ٠٠٠ ٠١٠٣")) {
      expectNames(search(q), "أحمد النمر").andExpect(jsonPath("$.totals.debt").value("70.000"));
    }
    expectNames(search("فاطمه"), "فاطمة 100%");
    expectNames(search("%"), "فاطمة 100%");
    expectNames(search("_"));
    expectNames(search("حداد")).andExpect(jsonPath("$.totals.debtors").value(2));
  }

  @Test
  void onlyTheLateOnes() throws Exception {
    invoice(customer("أحمد النمر", "0790000103"), 40, "40");
    invoice(customer("أحمد حداد", "0790000108"), 1, "50");
    invoice(customer("رنا عودة", "0770000105"), 50, "60");

    expectNames(search("", "late", "true"), "رنا عودة", "أحمد النمر")
        .andExpect(jsonPath("$.total").value(2))
        .andExpect(jsonPath("$.totals.debt").value("150.000"));
    expectNames(search("احمد", "late", "true"), "أحمد النمر");
    expectNames(search("احمد", "late", "false"), "أحمد حداد", "أحمد النمر");
    mvc.perform(as(OWNER).param("late", "maybe")).andExpect(status().isBadRequest());
  }

  /** The largest debt first, then the name, then the one who was added first. */
  @Test
  void theOrderIsTheSameOnEveryPage() throws Exception {
    invoice(customer("ب", "0790000001"), 1, "10");
    long first = customer("أ", "0790000002");
    long second = customer("أ", "0790000003");
    invoice(second, 1, "10");
    invoice(first, 1, "10");
    invoice(customer("ي", "0790000004"), 1, "10.001");

    ResultActions firstPage = search("", "size", "3");
    expectNames(firstPage, "ي", "أ", "أ")
        .andExpect(jsonPath("$.items[1].id").value(first))
        .andExpect(jsonPath("$.items[2].id").value(second))
        .andExpect(jsonPath("$.total").value(4));
    expectNames(search("", "size", "3", "page", "1"), "ب").andExpect(jsonPath("$.page").value(1));
    // After the last page, the number and the totals are still true
    expectNames(search("", "size", "3", "page", "9"))
        .andExpect(jsonPath("$.total").value(4))
        .andExpect(jsonPath("$.totals.debt").value("40.001"));
  }

  // ---- permissions

  /** What was paid and when belongs to the payments. The debt is in the customers list too. */
  @Test
  void whoMayNotSeePaymentsGetsNoneOfThem() throws Exception {
    pay(invoice(customer("محمد العلي", "0790000101"), 60, "60"), 31, "20");
    pay(invoice(customer("ليث قاسم", "0790000104"), 9, "30"), 0, "30");

    CurrentUser customersOnly = user(Role.CUSTOM, "CUSTOMERS:view", "INVOICES:view");
    mvc.perform(as(customersOnly))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].lastPayment").value(nullValue()))
        .andExpect(jsonPath("$.items[0].late").value(true))
        .andExpect(jsonPath("$.items[0].remaining").value("40.000"))
        .andExpect(jsonPath("$.totals.collectedToday").value(nullValue()))
        .andExpect(jsonPath("$.totals.debt").value("40.000"));

    for (CurrentUser reader :
        List.of(user(Role.VIEWER), user(Role.CUSTOM, "CUSTOMERS:view", "PAYMENTS:view"))) {
      mvc.perform(as(reader))
          .andExpect(jsonPath("$.items[0].lastPayment").value("2026-11-24"))
          .andExpect(jsonPath("$.totals.collectedToday").value("30.000"));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"PAYMENTS:view", "INVOICES:view", "REPORTS:view"})
  void anotherSectionDoesNotOpenIt(String permission) throws Exception {
    mvc.perform(as(user(Role.CUSTOM, permission)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
  }

  // ---- helpers

  private ResultActions search(String q, String... parameters) throws Exception {
    MockHttpServletRequestBuilder request = as(OWNER).param("q", q);
    for (int i = 0; i < parameters.length; i += 2) {
      request.param(parameters[i], parameters[i + 1]);
    }
    return mvc.perform(request).andExpect(status().isOk());
  }

  private static MockHttpServletRequestBuilder as(CurrentUser reader) {
    return get("/api/debtors")
        .with(
            authentication(
                UsernamePasswordAuthenticationToken.authenticated(reader, null, List.of())));
  }

  /** The one debtor, in the line, in the filter and in the sum. */
  private ResultActions expectLate(boolean late) throws Exception {
    search("", "late", "true").andExpect(jsonPath("$.total").value(late ? 1 : 0));
    String debt = jdbc.queryForObject("SELECT sum(remaining) FROM invoice_balances", String.class);
    return search("")
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].late").value(late))
        .andExpect(jsonPath("$.totals.lateDebt").value(late ? debt : "0.000"));
  }

  private static ResultActions expectNames(ResultActions answer, String... names) throws Exception {
    return answer.andExpect(result ->
        assertThat(
                com.jayway.jsonpath.JsonPath.<List<String>>read(
                    result.getResponse().getContentAsString(), "$.items[*].fullName"))
            .containsExactly(names));
  }

  private static CurrentUser user(Role role, String... permissions) {
    return new CurrentUser(1L, "reader", "سارة", role, false, List.of(permissions));
  }

  private long customer(String name, String phone) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, ?) RETURNING id",
        Long.class,
        name,
        phone);
  }

  private long invoice(long customer, int daysAgo, String total) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (gen_random_uuid(), ?, 'SALE', ?, ?::numeric, ?) RETURNING id
        """,
        Long.class,
        customer,
        TODAY.minusDays(daysAgo),
        total,
        seller);
  }

  private void setDue(long invoice, int daysAgo) {
    jdbc.update("UPDATE invoices SET due_date = ? WHERE id = ?", TODAY.minusDays(daysAgo), invoice);
  }

  private long pay(long invoice, int daysAgo, String amount) {
    return jdbc.queryForObject(
        """
        WITH p AS (
          INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
          SELECT gen_random_uuid(), customer_id, ?::numeric, 'CASH', ?, ? FROM invoices WHERE id = ?
          RETURNING id, amount)
        INSERT INTO payment_allocations (payment_id, invoice_id, amount)
        SELECT id, ?, amount FROM p RETURNING payment_id
        """,
        Long.class,
        amount,
        TODAY.minusDays(daysAgo),
        seller,
        invoice,
        invoice);
  }

  private void voidRow(String table, long id) {
    jdbc.update(
        "UPDATE "
            + table
            + " SET voided_at = now(), voided_by = ?, void_reason = 'خطأ' WHERE id = ?",
        seller,
        id);
  }
}
