package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** FR-22: the list of the invoices, its search and its filters. AccessIT tries the permission. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InvoiceSearchIT {

  private static final CurrentUser OWNER = user(Role.ADMIN);
  private static final CurrentUser VIEWER = user(Role.VIEWER);
  private static final CurrentUser INVOICES_ONLY =
      user(Role.CUSTOM, "INVOICES:view", "INVOICES:create", "INVOICES:edit", "PAYMENTS:view");

  private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");
  private static final MovableClock CLOCK = new MovableClock(NOW);

  @TestBean private Clock clock;
  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private long seller;
  private long mohammad;
  private long sara;

  static Clock clock() {
    return CLOCK;
  }

  /** The invoices are named by their numbers, whose digits also are in other fields. */
  @BeforeEach
  void aShop() {
    CLOCK.now = NOW;
    seller =
        insert(
            "INSERT INTO users (username, password_hash, full_name, role, is_active)"
                + " VALUES (?, '-', 'سارة', 'ADMIN', false) RETURNING id",
            UUID.randomUUID().toString().substring(0, 30));
    mohammad = customer("محمد أبو العلي", "0791234567", true);
    sara = customer("سارة حداد", "0785550042", false);
    invoice(5042, mohammad, "2026-10-01", "300");
    invoice(5043, mohammad, "2026-12-01", "42");
    invoice(5090, sara, "2026-11-15", "1250.5");
    invoice(6001, sara, "2026-11-15", "150");
    invoice(6002, mohammad, "2026-11-20", "90");
  }

  @AfterEach
  void onlyTheSeedStays() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
  }

  // ---- the list

  @Test
  void everythingIsListedTheNewestFirst() throws Exception {
    assertThat(numbers("")).containsExactly(5043, 6002, 6001, 5090, 5042);
    assertThat(numbers("   ")).hasSize(5);
  }

  @Test
  void aLineHasWhatWasPaidAndWhatRemains() throws Exception {
    pay(5042, "100.250", false);
    pay(5042, "50", true);
    search(OWNER, "q", "5042")
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0]", aMapWithSize(11)))
        .andExpect(jsonPath("$.items[0].id").value(id(5042)))
        .andExpect(jsonPath("$.items[0].invoiceNo").value(5042))
        .andExpect(jsonPath("$.items[0].type").value("SALE"))
        .andExpect(jsonPath("$.items[0].status").value("PARTIALLY_PAID"))
        .andExpect(jsonPath("$.items[0].customerId").value(mohammad))
        .andExpect(jsonPath("$.items[0].customerName").value("محمد أبو العلي"))
        .andExpect(jsonPath("$.items[0].invoiceDate").value("2026-10-01"))
        .andExpect(jsonPath("$.items[0].totalAmount").value("300.000"))
        .andExpect(jsonPath("$.items[0].paid").value("100.250"))
        .andExpect(jsonPath("$.items[0].remaining").value("199.750"));
  }

  @Test
  void aVoidedInvoiceAndAnOldDebtAreListedAndMarked() throws Exception {
    voidInvoice(6002);
    jdbc.update("UPDATE invoices SET type = 'OPENING_BALANCE' WHERE invoice_no = 6001");
    assertThat(numbers("")).containsExactly(5043, 6002, 6001, 5090, 5042);
    // By its total, because nothing remains to be paid on it
    search(OWNER, "q", "90.000")
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].status").value("VOIDED"))
        .andExpect(jsonPath("$.items[0].totalAmount").value("90.000"))
        .andExpect(jsonPath("$.items[0].paid").isEmpty())
        .andExpect(jsonPath("$.items[0].remaining").isEmpty())
        .andExpect(jsonPath("$.items[0].replacementNo").isEmpty());
    search(OWNER, "q", "6001")
        .andExpect(jsonPath("$.items[0].type").value("OPENING_BALANCE"))
        .andExpect(jsonPath("$.items[0].status").value("UNPAID"));
  }

  @Test
  void aCorrectedInvoiceTellsTheNumberOfItsReplacement() throws Exception {
    voidInvoice(6002);
    jdbc.update("UPDATE invoices SET replaces_id = ? WHERE invoice_no = 5043", id(6002));
    search(OWNER, "q", "6002")
        .andExpect(jsonPath("$.items[0].status").value("VOIDED"))
        .andExpect(jsonPath("$.items[0].replacementNo").value(5043));
    // The other end of the link is not marked
    search(OWNER, "q", "5043").andExpect(jsonPath("$.items[0].replacementNo").isEmpty());
  }

  @Test
  void thePagesFollowEachOtherAndCountAll() throws Exception {
    search(OWNER, "size", "2", "page", "1")
        .andExpect(jsonPath("$.items[0].invoiceNo").value(6001))
        .andExpect(jsonPath("$.items[1].invoiceNo").value(5090))
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.size").value(2))
        .andExpect(jsonPath("$.total").value(5));
    // After the last one
    search(OWNER, "size", "2", "page", "9")
        .andExpect(jsonPath("$.items").isEmpty())
        .andExpect(jsonPath("$.total").value(5));
  }

  // ---- the search

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        // The name, as in the list of the customers
        "محمد               | 5043 6002 5042",
        "محمد  ابو العلى    | ",
        "محمد  ابو العلي    | 5043 6002 5042",
        "ساره               | 6001 5090",
        // The number itself is first, then the amount, then the newest
        "5042               | 5042",
        "٥٠٤٢               | 5042",
        "42                 | 5043 5042",
        "90                 | 6002 5090",
        "50                 | 5043 5090 5042",
        "6001               | 6001",
        // The phone, from four digits on
        "0791234567         | 5043 6002 5042",
        "079 123 4567       | 5043 6002 5042",
        "٠٧٩١٢٣٤٥٦٧         | 5043 6002 5042",
        "0785               | 6001 5090",
        "078                | ",
        "0042               | 6001 5090",
        // An amount with a point or a comma is nothing else
        "90.000             | 6002",
        "٩٠٫٠               | 6002",
        "1250.5             | 5090",
        "1,250.5            | 5090",
        "١٬٢٥٠٫٥٠٠          | 5090",
        "1250               | ",
        "50.4               | ",
        // Letters like any other
        "%                  | ",
        "_                  | ",
        "''''               | ",
        "محمد 5042          | "
      })
  void oneFieldFindsByNumberNamePhoneOrAmount(String typed, String found) throws Exception {
    List<Integer> expected =
        found == null
            ? List.of()
            : List.of(found.split(" ")).stream().map(Integer::valueOf).toList();
    assertThat(numbers(typed)).isEqualTo(expected);
    assertThat(numbers(VIEWER, "q", typed)).isEqualTo(expected);
  }

  /** The same digits as a number, as a total, as what remains and as a part of others. */
  @Test
  void theOrderIsTheNumberThenTheAmountThenTheRest() throws Exception {
    invoice(700, sara, "2026-01-01", "11");
    invoice(8001, sara, "2026-02-01", "700");
    invoice(8002, sara, "2026-03-01", "800");
    invoice(17005, sara, "2026-12-20", "12");
    pay(8002, "100", false);
    assertThat(numbers("700")).containsExactly(700, 8002, 8001, 17005);
    // Also across the pages
    assertThat(numbers(OWNER, "q", "700", "size", "2", "page", "1")).containsExactly(8001, 17005);
  }

  @Test
  void whatRemainsIsFoundOnlyWhileItRemains() throws Exception {
    long payment = pay(5042, "120.750", false);
    assertThat(numbers("179.25")).containsExactly(5042);
    jdbc.update(
        "UPDATE payments SET voided_at = now(), voided_by = ?, void_reason = 'خطأ' WHERE id = ?",
        seller,
        payment);
    assertThat(numbers("179.25")).isEmpty();
    assertThat(numbers("300.0")).containsExactly(5042);
  }

  /** Nothing remains on many invoices. The filter by status finds them. */
  @Test
  void zeroIsNotAnAmountToFind() throws Exception {
    pay(6002, "90", false);
    assertThat(numbers("0.000")).isEmpty();
  }

  // ---- the filters

  @ParameterizedTest
  @EnumSource(InvoiceStatus.class)
  void theFilterAndTheLineAgreeOnTheStatus(InvoiceStatus status) throws Exception {
    pay(5043, "42", false);
    pay(5090, "0.001", false);
    pay(6001, "149.999", false);
    pay(5042, "300", true);
    voidInvoice(6002);
    String all = body(search(OWNER));
    List<Integer> expected =
        JsonPath.read(all, "$.items[?(@.status == '" + status + "')].invoiceNo");
    assertThat(expected).isNotEmpty();
    assertThat(numbers(OWNER, "status", status.name())).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({
    "2026-11-15, 2026-11-20, 6002 6001 5090",
    "2026-11-15, 2026-11-15, 6001 5090",
    "0001-01-01, 2026-11-14, 5042"
  })
  void bothEndsAreInThePeriod(String from, String to, String found) throws Exception {
    assertThat(numbers(OWNER, "period", "BETWEEN", "from", from, "to", to))
        .isEqualTo(Stream.of(found.split(" ")).map(Integer::valueOf).toList());
  }

  /** The clock is at 22:30 UTC, when the next day has begun in Amman. */
  @ParameterizedTest
  @CsvSource({
    "2026-11-30T22:30:00Z, TODAY, 5043",
    "2026-11-30T22:30:00Z, MONTH, 5043",
    "2026-11-30T20:30:00Z, TODAY, ",
    "2026-11-30T20:30:00Z, MONTH, 6002 6001 5090",
    "2026-12-31T20:30:00Z, YEAR, 5043 6002 6001 5090 5042",
    "2026-12-31T22:30:00Z, YEAR, ",
    "2026-12-31T22:30:00Z, ALL, 5043 6002 6001 5090 5042"
  })
  void thePeriodFollowsTheDayOfTheShop(Instant now, String period, String found) throws Exception {
    CLOCK.now = now;
    assertThat(numbers(OWNER, "period", period))
        .isEqualTo(
            found == null ? List.of() : Stream.of(found.split(" ")).map(Integer::valueOf).toList());
  }

  @Test
  void theDaysAreOnlyForThePeriodBetweenThem() throws Exception {
    assertThat(numbers(OWNER, "from", "2026-12-02", "to", "2026-12-01")).hasSize(5);
  }

  @Test
  void theFiltersWorkTogetherWithTheSearch() throws Exception {
    pay(5043, "10", false);
    assertThat(
            numbers(
                OWNER,
                "q",
                "محمد",
                "status",
                "UNPAID",
                "period",
                "BETWEEN",
                "from",
                "2026-11-01",
                "to",
                "2026-12-31"))
        .containsExactly(6002);
    assertThat(numbers(OWNER, "q", "حداد", "status", "PARTIALLY_PAID")).isEmpty();
  }

  @Test
  void aPeriodThatEndsBeforeItStartsIsRefused() throws Exception {
    search(OWNER, "period", "BETWEEN", "from", "2026-12-02", "to", "2026-12-01")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors.from").value("اختر تاريخ بداية قبل تاريخ النهاية"));
    search(OWNER, "period", "BETWEEN", "from", "2026-12-01", "to", "+999999999-01-01")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors.to").value("اختر تاريخ النهاية"));
    search(OWNER, "period", "BETWEEN")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors.from").value("اختر تاريخ البداية"))
        .andExpect(jsonPath("$.errors.to").value("اختر تاريخ النهاية"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"status=LATE", "period=WEEK", "from=2026-13-01", "to=01/12/2026"})
  void anUnknownFilterIsMalformed(String filter) throws Exception {
    String[] parts = filter.split("=");
    search(OWNER, parts[0], parts[1]).andExpect(status().isBadRequest());
  }

  // ---- who sees what

  /** A match would tell whose phone it is, and the list of customers is closed to this user. */
  @Test
  void aPhoneFindsNothingForAReaderWhoMayNotSeeCustomers() throws Exception {
    assertThat(numbers(INVOICES_ONLY, "q", "0791234567")).isEmpty();
    assertThat(numbers(INVOICES_ONLY, "q", "1234")).isEmpty();
    // The invoice itself shows the name
    assertThat(numbers(INVOICES_ONLY, "q", "محمد")).containsExactly(5043, 6002, 5042);
    assertThat(numbers(INVOICES_ONLY, "q", "90")).containsExactly(6002, 5090);
    assertThat(body(search(INVOICES_ONLY))).doesNotContain("079", "0785550042");
  }

  // ---- helpers

  private static CurrentUser user(Role role, String... permissions) {
    return new CurrentUser(1L, "user", "سارة", role, false, List.of(permissions));
  }

  private List<Integer> numbers(String q) throws Exception {
    return numbers(OWNER, "q", q);
  }

  private List<Integer> numbers(CurrentUser reader, String... parameters) throws Exception {
    return JsonPath.read(
        body(search(reader, parameters).andExpect(status().isOk())), "$.items[*].invoiceNo");
  }

  private static String body(ResultActions answer) throws Exception {
    return answer.andReturn().getResponse().getContentAsString();
  }

  private ResultActions search(CurrentUser reader, String... parameters) throws Exception {
    MockHttpServletRequestBuilder request =
        get("/api/invoices")
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(reader, null, List.of())));
    for (int i = 0; i < parameters.length; i += 2) {
      request.param(parameters[i], parameters[i + 1]);
    }
    return mvc.perform(request);
  }

  private long insert(String sql, Object... values) {
    return jdbc.queryForObject(sql, Long.class, values);
  }

  private long customer(String name, String phone, boolean active) {
    return insert(
        "INSERT INTO customers (full_name, phone, is_active) VALUES (?, ?, ?) RETURNING id",
        name,
        phone,
        active);
  }

  private void invoice(long number, long customer, String date, String total) {
    insert(
        """
        INSERT INTO invoices (invoice_no, request_key, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (?, gen_random_uuid(), ?, 'SALE', ?::date, ?::numeric, ?) RETURNING id
        """,
        number,
        customer,
        date,
        total,
        seller);
  }

  private long id(long number) {
    return insert("SELECT id FROM invoices WHERE invoice_no = ?", number);
  }

  private void voidInvoice(long number) {
    jdbc.update(
        """
        UPDATE invoices SET voided_at = now(), voided_by = ?, void_reason = 'خطأ' WHERE invoice_no = ?
        """,
        seller,
        number);
  }

  private long pay(long number, String amount, boolean voided) {
    long payment =
        insert(
            """
            INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
            SELECT gen_random_uuid(), customer_id, ?::numeric, 'CASH', '2026-12-05', ?
            FROM invoices WHERE invoice_no = ? RETURNING id
            """,
            amount,
            seller,
            number);
    insert(
        """
        INSERT INTO payment_allocations (payment_id, invoice_id, amount)
        VALUES (?, ?, ?::numeric) RETURNING id
        """,
        payment,
        id(number),
        amount);
    if (voided) {
      jdbc.update(
          "UPDATE payments SET voided_at = now(), voided_by = ?, void_reason = 'خطأ' WHERE id = ?",
          seller,
          payment);
    }
    return payment;
  }
}
