package com.aljazeera.debts.reports;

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
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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

/** All the reports (FR-14, UC-10). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ReportsIT {

  /** 23:59 on 25/12 in Amman, when the day of the server in UTC is still far from its end. */
  private static final Instant NOW = Instant.parse("2026-12-25T20:59:00Z");

  private static final MovableClock CLOCK = new MovableClock(NOW);
  private static final CurrentUser OWNER = user(Role.ADMIN);
  private static final String CUSTOMERS = "customers";
  private static final String INVOICES = "invoices";
  private static final String COLLECTION = "collection";
  private static final String AGEING = "ageing";
  private static final String DETAILS = "customer-details";

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private long seller;
  private int phones;

  static Clock clock() {
    return CLOCK;
  }

  private static final List<String> AGES = List.of("upTo30", "from31To60", "over60");

  /** In a transaction that is rolled back, so the other tests see only the seed. */
  @BeforeEach
  void aSeller() {
    CLOCK.now = NOW;
    phones = 0;
    seller =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('reports', '-', 'سارة', 'VIEWER') RETURNING id
            """,
            Long.class);
  }

  // ---- the reports of the design

  /** The names, days and amounts of design/screens/desktop/Reports.png. */
  @Test
  void theCustomersOfTheDesign() throws Exception {
    Design design = new Design();
    report(CUSTOMERS)
        .andExpect(
            content()
                .json(
                    """
                    {"filters": ["كل الفترات"], "customer": null,
                     "totals": {"invoiceCount": 7, "totalAmount": "992.750", "paid": "325.000",
                                "remaining": "667.750"},
                     "items": [
                       {"id": %d, "fullName": "خالد النمر", "phone": "0790000001",
                        "invoiceCount": 1,
                        "totalAmount": "360.000", "paid": "40.000", "remaining": "320.000",
                        "lastPayment": "2026-11-02", "late": true},
                       {"id": %d, "fullName": "محمد العلي", "phone": "0790000002",
                        "invoiceCount": 3,
                        "totalAmount": "385.000", "paid": "235.000", "remaining": "150.000",
                        "lastPayment": "2026-12-25", "late": false},
                       {"id": %d, "fullName": "سارة حداد", "phone": "0790000003",
                        "invoiceCount": 1,
                        "totalAmount": "115.500", "paid": "30.000", "remaining": "85.500",
                        "lastPayment": "2026-12-18", "late": false},
                       {"id": %d, "fullName": "رنا عودة", "phone": "0790000004",
                        "invoiceCount": 1,
                        "totalAmount": "70.000", "paid": "0.000", "remaining": "70.000",
                        "lastPayment": null, "late": true},
                       {"id": %d, "fullName": "ليث قاسم", "phone": "0790000005",
                        "invoiceCount": 1,
                        "totalAmount": "62.250", "paid": "20.000", "remaining": "42.250",
                        "lastPayment": "2026-12-10", "late": false}],
                     "page": 0, "size": 20, "total": 5}
                    """
                        .formatted(
                            design.khaled, design.mohammad, design.sara, design.rana, design.layth),
                    JsonCompareMode.STRICT));

    // design/screens/states/report-customers-filtered.png
    expect(report(CUSTOMERS, "amount", "100"), "fullName", "خالد النمر", "محمد العلي")
        .andExpect(jsonPath("$.filters[1]").value("المتبقي أكثر من 100 د.أ"))
        .andExpect(jsonPath("$.totals.totalAmount").value("745.000"))
        .andExpect(jsonPath("$.totals.paid").value("275.000"))
        .andExpect(jsonPath("$.totals.remaining").value("470.000"));
  }

  /** design/screens/states/report-invoices-between-dates.png */
  @Test
  void theInvoicesOfTheDesign() throws Exception {
    Design design = new Design();
    between(INVOICES, "2026-11-01", "2026-11-30")
        .andExpect(
            content()
                .json(
                    """
                    {"filters": ["من 01/11/2026 إلى 30/11/2026"], "customer": null,
                     "totals": {"invoiceCount": 4, "totalAmount": "337.750", "discount": "4.000",
                                "paid": "100.000", "remaining": "237.750"},
                     "items": [
                       {"id": %d, "invoiceNo": 9041, "type": "SALE", "invoiceDate": "2026-11-28",
                        "customerId": %d, "customerName": "ليث قاسم", "discount": "0.000", "totalAmount": "62.250",
                        "paid": "20.000", "remaining": "42.250"},
                       {"id": %d, "invoiceNo": 9040, "type": "SALE", "invoiceDate": "2026-11-27",
                        "customerId": %d, "customerName": "سارة حداد", "discount": "0.000",
                        "totalAmount": "115.500", "paid": "30.000", "remaining": "85.500"},
                       {"id": %d, "invoiceNo": 9036, "type": "SALE", "invoiceDate": "2026-11-15",
                        "customerId": %d, "customerName": "محمد العلي", "discount": "4.000",
                        "totalAmount": "90.000", "paid": "50.000", "remaining": "40.000"},
                       {"id": %d, "invoiceNo": 9035, "type": "SALE", "invoiceDate": "2026-11-12",
                        "customerId": %d, "customerName": "رنا عودة", "discount": "0.000", "totalAmount": "70.000",
                        "paid": "0.000", "remaining": "70.000"}],
                     "page": 0, "size": 20, "total": 4}
                    """
                        .formatted(
                            design.i1041,
                            design.layth,
                            design.i1040,
                            design.sara,
                            design.i1036,
                            design.mohammad,
                            design.i1035,
                            design.rana),
                    JsonCompareMode.STRICT));
  }

  /** design/screens/states/report-collection.png */
  @Test
  void theCollectionOfTheDesign() throws Exception {
    Design design = new Design();
    ResultActions all = report(COLLECTION);
    expect(
        all,
        "paidAt",
        "2026-12-25",
        "2026-12-18",
        "2026-12-10",
        "2026-12-01",
        "2026-11-20",
        "2026-11-05",
        "2026-11-02");
    all.andExpect(
            content()
                .json(
                    """
                    {"totals": {"amount": "325.000", "cash": "290.000", "cliq": "35.000",
                                "other": "0.000"}}
                    """))
        .andExpect(jsonPath("$.total").value(7))
        .andExpect(jsonPath("$.items[2].customerId").value(design.layth))
        .andExpect(jsonPath("$.items[2].customerName").value("ليث قاسم"))
        .andExpect(jsonPath("$.items[2].method").value("CLIQ"))
        .andExpect(jsonPath("$.items[2].amount").value("20.000"))
        .andExpect(jsonPath("$.items[2].invoices.length()").value(1))
        .andExpect(jsonPath("$.items[2].invoices[0].id").value(design.i1041))
        .andExpect(jsonPath("$.items[2].invoices[0].invoiceNo").value(9041))
        .andExpect(jsonPath("$.items[2].invoices[0].type").value("SALE"));
  }

  /** design/screens/states/report-ageing.png */
  @Test
  void theAgesOfTheDesign() throws Exception {
    Design design = new Design();
    report(AGEING)
        .andExpect(
            content()
                .json(
                    """
                    {"filters": ["حتى اليوم"], "customer": null,
                     "totals": {"upTo30": "237.750", "from31To60": "110.000",
                                "over60": "320.000", "remaining": "667.750"},
                     "items": [
                       {"id": %d, "fullName": "خالد النمر", "phone": "0790000001",
                        "upTo30": "0.000",
                        "from31To60": "0.000", "over60": "320.000", "remaining": "320.000",
                        "late": true},
                       {"id": %d, "fullName": "محمد العلي", "phone": "0790000002",
                        "upTo30": "110.000",
                        "from31To60": "40.000", "over60": "0.000", "remaining": "150.000",
                        "late": false},
                       {"id": %d, "fullName": "سارة حداد", "phone": "0790000003",
                        "upTo30": "85.500",
                        "from31To60": "0.000", "over60": "0.000", "remaining": "85.500",
                        "late": false},
                       {"id": %d, "fullName": "رنا عودة", "phone": "0790000004",
                        "upTo30": "0.000",
                        "from31To60": "70.000", "over60": "0.000", "remaining": "70.000",
                        "late": true},
                       {"id": %d, "fullName": "ليث قاسم", "phone": "0790000005",
                        "upTo30": "42.250",
                        "from31To60": "0.000", "over60": "0.000", "remaining": "42.250",
                        "late": false}],
                     "page": 0, "size": 20, "total": 5}
                    """
                        .formatted(
                            design.khaled, design.mohammad, design.sara, design.rana, design.layth),
                    JsonCompareMode.STRICT));
  }

  /** design/screens/states/report-customer-details.png */
  @Test
  void theDetailsOfTheDesign() throws Exception {
    Design design = new Design();
    ResultActions details = details(design.mohammad);
    details
        .andExpect(jsonPath("$.filters.length()").value(2))
        .andExpect(jsonPath("$.filters[0]").value("كل الفترات"))
        .andExpect(jsonPath("$.filters[1]").value("الزبون محمد العلي"))
        .andExpect(jsonPath("$.customer.phone").value("0790000002"))
        .andExpect(jsonPath("$.totals.invoiceCount").value(3))
        .andExpect(jsonPath("$.totals.totalAmount").value("385.000"))
        .andExpect(jsonPath("$.totals.paid").value("235.000"))
        .andExpect(jsonPath("$.totals.remaining").value("150.000"))
        .andExpect(jsonPath("$.items[1].invoice.id").value(design.i1036))
        .andExpect(jsonPath("$.items[1].invoice.type").value("SALE"));
    assertThat(sheets(details))
        .containsExactly(
            "9042 2026-12-01 260.000 150.000 110.000",
            "Tecno Camon 40 Pro 5G 1 235.000 235.000",
            "شاحن سريع 1 25.000 25.000",
            "CASH 2026-12-01 150.000",
            "9036 2026-11-15 90.000 50.000 40.000",
            "شاحن سريع 2 23.000 46.000",
            "سماعات سلكية 2 12.000 24.000",
            "لاصقة حماية للشاشة 4 5.000 20.000",
            "CASH 2026-12-25 50.000",
            "9018 2026-10-10 35.000 35.000 0.000",
            "سماعات سلكية 1 12.000 12.000",
            "شاحن سريع 1 23.000 23.000",
            "CLIQ 2026-11-05 15.000",
            "CASH 2026-11-20 20.000");
  }

  @Test
  void aReportWithoutResults() throws Exception {
    long customer = customer("هبة ناصر");
    for (String type : List.of(CUSTOMERS, INVOICES, COLLECTION, AGEING)) {
      report(type).andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty());
    }
    details(customer)
        .andExpect(jsonPath("$.items").isEmpty())
        .andExpect(jsonPath("$.totals.remaining").value("0.000"));
    report(AGEING).andExpect(jsonPath("$.totals.over60").value("0.000"));
    report(INVOICES)
        .andExpect(jsonPath("$.totals.invoiceCount").value(0))
        .andExpect(jsonPath("$.totals.remaining").value("0.000"));
  }

  // ---- the same numbers as the home page (TC-33)

  @Test
  void withoutFiltersTheDebtIsThatOfTheHomePage() throws Exception {
    new Design();
    long stopped = customer("عمر زيدان");
    pay(oldDebt(stopped, "2020-01-01", "80.125"), "2020-02-01", "0.001");
    jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", stopped);
    long settled = customer("هبة ناصر");
    pay(invoice(settled, "2026-03-01", "33.300"), "2026-03-02", "33.300");
    long mixed = customer("باسل شاهين");
    voidRow("invoices", invoice(mixed, "2026-10-01", "999"));
    voidRow("payments", pay(invoice(mixed, "2026-10-02", "10"), "2026-10-03", "4"));
    voidRow("invoices", invoice(customer("لينا بركات"), "2026-10-01", "50"));

    String home = body(mvc.perform(as(OWNER, "/api/debtors")));
    String debt = JsonPath.read(home, "$.totals.debt");
    assertThat(debt).isEqualTo("757.874");

    String customers = body(report(CUSTOMERS));
    assertThat(JsonPath.<String>read(customers, "$.totals.remaining")).isEqualTo(debt);
    // Who paid everything is in the report and not on the home page
    assertThat(JsonPath.<List<String>>read(customers, "$.items[*].fullName"))
        .contains("عمر زيدان", "هبة ناصر", "باسل شاهين")
        .doesNotContain("لينا بركات")
        .hasSize(JsonPath.<Integer>read(home, "$.totals.debtors") + 1);
    assertThat(JsonPath.<String>read(body(report(INVOICES)), "$.totals.remaining")).isEqualTo(debt);

    // The ages have the same customers and debts as the home page, in the same order
    String ageing = body(report(AGEING));
    for (String field : List.of("fullName", "remaining", "late")) {
      assertThat(JsonPath.<List<Object>>read(ageing, "$.items[*]." + field))
          .isEqualTo(JsonPath.<List<Object>>read(home, "$.items[*]." + field));
    }
    assertThat(JsonPath.<String>read(ageing, "$.totals.remaining")).isEqualTo(debt);
    assertThat(agesOf(JsonPath.read(ageing, "$.totals"))).isEqualByComparingTo(debt);
    List<Map<String, Object>> debtors = JsonPath.read(ageing, "$.items");
    assertThat(debtors)
        .allSatisfy(debtor ->
            assertThat(agesOf(debtor)).isEqualByComparingTo((String) debtor.get("remaining")));
    for (String age : AGES) {
      assertThat(debtors.stream().map(debtor -> amount(debtor, age)).reduce(BigDecimal::add))
          .hasValueSatisfying(sum ->
              assertThat(sum)
                  .isEqualByComparingTo(JsonPath.<String>read(ageing, "$.totals." + age)));
    }

    // The same customers are late, by the same rule
    for (List<String> debtor : List.of(names(home, true), names(home, false))) {
      assertThat(debtor).isNotEmpty();
    }
    assertThat(names(body(report(CUSTOMERS, "status", "LATE")), true))
        .containsExactlyInAnyOrderElementsOf(names(home, true));
    assertThat(names(body(report(CUSTOMERS, "status", "OPEN")), false))
        .containsExactlyInAnyOrderElementsOf(names(home, false));
  }

  private static BigDecimal amount(Map<String, Object> line, String field) {
    return new BigDecimal((String) line.get(field));
  }

  private static BigDecimal agesOf(Map<String, Object> line) {
    return AGES.stream().map(age -> amount(line, age)).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private static List<String> names(String json, boolean late) {
    return JsonPath.read(json, "$.items[?(@.late == " + late + ")].fullName");
  }

  @Test
  void aStoppedCustomerStaysInEveryReport() throws Exception {
    long stopped = customer("عمر زيدان");
    pay(invoice(stopped, "2026-05-01", "20"), "2026-05-02", "7");
    jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", stopped);

    expect(report(CUSTOMERS), "remaining", "13.000");
    String id = String.valueOf(stopped);
    expect(report(INVOICES, "customerId", id), "remaining", "13.000")
        .andExpect(jsonPath("$.customer.fullName").value("عمر زيدان"));
    expect(report(COLLECTION, "customerId", id), "amount", "7.000");
    expect(report(AGEING, "customerId", id), "over60", "13.000")
        .andExpect(jsonPath("$.filters[1]").value("الزبون عمر زيدان"));
    details(stopped)
        .andExpect(jsonPath("$.customer.fullName").value("عمر زيدان"))
        .andExpect(jsonPath("$.items[0].invoice.remaining").value("13.000"))
        .andExpect(jsonPath("$.items[0].payments[0].amount").value("7.000"));
  }

  /** BR-01, BR-25: an old debt is in the amounts and not in the number of invoices. */
  @Test
  void anOldDebtIsNotAnInvoice() throws Exception {
    long customer = customer("محمد العلي");
    pay(oldDebt(customer, "2025-01-01", "40"), "2026-01-05", "15");
    report(CUSTOMERS)
        .andExpect(jsonPath("$.items[0].invoiceCount").value(0))
        .andExpect(jsonPath("$.items[0].totalAmount").value("40.000"))
        .andExpect(jsonPath("$.totals.remaining").value("25.000"));
    invoice(customer, "2026-01-02", "5");

    report(CUSTOMERS)
        .andExpect(jsonPath("$.items[0].invoiceCount").value(1))
        .andExpect(jsonPath("$.totals.remaining").value("30.000"));
    expect(report(INVOICES), "type", "SALE", "OPENING_BALANCE")
        .andExpect(jsonPath("$.totals.invoiceCount").value(1))
        .andExpect(jsonPath("$.total").value(2))
        .andExpect(jsonPath("$.totals.remaining").value("30.000"));
    report(COLLECTION).andExpect(jsonPath("$.items[0].invoices[0].type").value("OPENING_BALANCE"));
    // TC-32: with one invoice and one old debt there is no second invoice
    expect(report(CUSTOMERS, "count", "1"), "fullName");
  }

  @Test
  void whatIsVoidedIsInNoReport() throws Exception {
    long customer = customer("محمد العلي");
    voidRow("invoices", invoice(customer, "2026-12-01", "99"));
    long sale = invoice(customer, "2026-12-02", "60");
    pay(sale, "2026-12-03", "10");
    voidRow("payments", pay(sale, "2026-12-04", "20"));

    expect(report(CUSTOMERS), "remaining", "50.000")
        .andExpect(jsonPath("$.items[0].invoiceCount").value(1))
        .andExpect(jsonPath("$.items[0].lastPayment").value("2026-12-03"));
    expect(report(INVOICES), "paid", "10.000");
    expect(report(COLLECTION), "amount", "10.000")
        .andExpect(jsonPath("$.totals.amount").value("10.000"));
  }

  // ---- the ages

  /** On both sides of the two borders. 25/11 is 30 days before 25/12, and 26/10 is 60. */
  @Test
  void theAgeIsInDaysFromTheInvoice() throws Exception {
    long customer = customer("محمد العلي");
    invoice(customer, "2026-12-25", "1");
    invoice(customer, "2026-11-25", "2");
    invoice(customer, "2026-11-24", "4");
    invoice(customer, "2026-10-26", "8");
    invoice(customer, "2026-10-25", "16");
    oldDebt(customer, "2020-01-01", "32");
    ages("3.000", "12.000", "48.000");

    // 24:00 in Amman, and still 25/12 in UTC
    CLOCK.now = Instant.parse("2026-12-25T21:00:00Z");
    ages("1.000", "6.000", "56.000");
  }

  private void ages(String upTo30, String from31To60, String over60) throws Exception {
    report(AGEING)
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].upTo30").value(upTo30))
        .andExpect(jsonPath("$.items[0].from31To60").value(from31To60))
        .andExpect(jsonPath("$.items[0].over60").value(over60))
        .andExpect(jsonPath("$.items[0].remaining").value("63.000"));
  }

  /** Only what remains has an age, and a payment does not make the debt newer. */
  @Test
  void onlyWhatRemainsHasAnAge() throws Exception {
    long customer = customer("محمد العلي");
    pay(oldDebt(customer, "2026-01-01", "40"), "2026-12-24", "15.001");
    pay(invoice(customer, "2026-11-10", "10"), "2026-12-24", "10");
    long sale = invoice(customer, "2026-12-20", "5");
    voidRow("payments", pay(sale, "2026-12-21", "5"));
    voidRow("invoices", invoice(customer, "2026-11-11", "99"));

    expect(report(AGEING), "over60", "24.999")
        .andExpect(jsonPath("$.items[0].from31To60").value("0.000"))
        .andExpect(jsonPath("$.items[0].upTo30").value("5.000"))
        .andExpect(jsonPath("$.items[0].remaining").value("29.999"))
        // BR-21 counts from the last payment, so an old debt is not always late
        .andExpect(jsonPath("$.items[0].late").value(false));
  }

  @Test
  void theFiltersOfTheAgesWorkTogether() throws Exception {
    long customer = customer("محمد العلي");
    invoice(customer, "2026-12-01", "30");
    invoice(customer, "2026-10-01", "30.001");
    invoice(customer("سارة حداد"), "2026-12-01", "70");
    invoice(customer("رنا عودة"), "2026-12-01", "60");

    // The whole debt is measured, and not each age
    expect(report(AGEING, "amount", "60"), "fullName", "سارة حداد", "محمد العلي")
        .andExpect(jsonPath("$.filters[1]").value("المتبقي أكثر من 60 د.أ"))
        .andExpect(jsonPath("$.totals.over60").value("30.001"))
        .andExpect(jsonPath("$.totals.remaining").value("130.001"));
    String id = String.valueOf(customer);
    expect(report(AGEING, "amount", "60", "customerId", id), "fullName", "محمد العلي")
        .andExpect(jsonPath("$.filters.length()").value(3))
        .andExpect(jsonPath("$.totals.remaining").value("60.001"));
    expect(report(AGEING, "amount", "60.001", "customerId", id), "fullName");
    // It has no period, no basis and no status
    expect(
        report(AGEING, "period", "TODAY", "basis", "TOTAL", "status", "LATE", "count", "5"),
        "fullName",
        "سارة حداد",
        "محمد العلي",
        "رنا عودة");
    refused("amount", "اكتب المبلغ رقمًا، بثلاث منازل عشرية كحد أقصى", AGEING, "amount", "-1");
  }

  // ---- the details of a customer

  /** A payment on many invoices is under each of them, with only what went to it. */
  @Test
  void eachInvoiceHasItsPartOfThePayment() throws Exception {
    long customer = customer("محمد العلي");
    long debt = numbered(oldDebt(customer, "2026-10-01", "40"), 9001);
    long sale = numbered(invoice(customer, "2026-12-02", "100"), 9002);
    item(sale, 4, "25", "25");
    long payment = pay(sale, "2026-12-05", "70");
    jdbc.update("UPDATE payment_allocations SET amount = 30 WHERE payment_id = ?", payment);
    jdbc.update(
        "INSERT INTO payment_allocations (payment_id, invoice_id, amount) VALUES (?, ?, 40)",
        payment,
        debt);
    voidRow("payments", pay(sale, "2026-12-06", "9"));
    voidRow("invoices", invoice(customer, "2026-12-07", "99"));
    pay(invoice(customer("سارة حداد"), "2026-12-01", "20"), "2026-12-01", "3");

    ResultActions details = details(customer);
    assertThat(sheets(details))
        .containsExactly(
            "9002 2026-12-02 100.000 30.000 70.000",
            "سلعة 4 25.000 100.000",
            "CASH 2026-12-05 30.000",
            "9001 2026-10-01 40.000 40.000 0.000",
            "CASH 2026-12-05 40.000");
    details
        .andExpect(jsonPath("$.items[0].payments[0].id").value(payment))
        .andExpect(jsonPath("$.items[1].payments[0].id").value(payment))
        .andExpect(jsonPath("$.items[1].invoice.type").value("OPENING_BALANCE"))
        .andExpect(jsonPath("$.items[1].items").isEmpty())
        // BR-25
        .andExpect(jsonPath("$.totals.invoiceCount").value(1))
        .andExpect(jsonPath("$.total").value(2))
        .andExpect(jsonPath("$.totals.paid").value("70.000"));
  }

  /** BR-22: the period is of the invoice, and a later payment still counts. */
  @Test
  void theDetailsOfAPeriod() throws Exception {
    long customer = customer("محمد العلي");
    invoice(customer, "2026-10-31", "1");
    pay(numbered(invoice(customer, "2026-11-01", "2"), 9001), "2026-12-20", "0.5");
    numbered(invoice(customer, "2026-11-30", "4"), 9002);
    invoice(customer, "2026-12-01", "8");
    String id = String.valueOf(customer);

    ResultActions november =
        report(
            DETAILS,
            "customerId",
            id,
            "period",
            "BETWEEN",
            "from",
            "2026-11-01",
            "to",
            "2026-11-30");
    assertThat(sheets(november))
        .containsExactly(
            "9002 2026-11-30 4.000 0.000 4.000",
            "9001 2026-11-01 2.000 0.500 1.500",
            "CASH 2026-12-20 0.500");
    november
        .andExpect(jsonPath("$.filters[0]").value("من 01/11/2026 إلى 30/11/2026"))
        .andExpect(jsonPath("$.totals.remaining").value("5.500"));
    // The amount and the status are not filters of this report
    report(DETAILS, "customerId", id, "amount", "99", "status", "LATE")
        .andExpect(jsonPath("$.total").value(4))
        .andExpect(jsonPath("$.filters.length()").value(2));
    refused(
        "from",
        "اختر تاريخ بداية قبل تاريخ النهاية",
        DETAILS,
        "customerId",
        id,
        "period",
        "BETWEEN",
        "from",
        "2026-12-02",
        "to",
        "2026-12-01");
  }

  @Test
  void theDetailsNeedACustomer() throws Exception {
    refused("customerId", "اختر الزبون", DETAILS);
  }

  @Test
  void thePagesOfTheDetails() throws Exception {
    long customer = customer("محمد العلي");
    for (int i = 1; i <= 3; i++) {
      long sale = numbered(invoice(customer, "2026-12-0" + i, "10"), 9000 + i);
      item(sale, 2, "5", "5");
      pay(sale, "2026-12-10", String.valueOf(i));
    }
    String id = String.valueOf(customer);
    ResultActions second = report(DETAILS, "customerId", id, "size", "2", "page", "1");
    assertThat(sheets(second))
        .containsExactly(
            "9001 2026-12-01 10.000 1.000 9.000", "سلعة 2 5.000 10.000", "CASH 2026-12-10 1.000");
    second
        .andExpect(jsonPath("$.total").value(3))
        .andExpect(jsonPath("$.totals.remaining").value("24.000"));
    report(DETAILS, "customerId", id, "page", "9")
        .andExpect(jsonPath("$.items").isEmpty())
        .andExpect(jsonPath("$.totals.remaining").value("24.000"));
  }

  /** Each invoice in one line, and under it each item, and then each payment. */
  private static List<String> sheets(ResultActions answer) throws Exception {
    List<Map<String, Object>> sheets = JsonPath.read(body(answer), "$.items");
    List<String> lines = new ArrayList<>();
    for (Map<String, Object> sheet : sheets) {
      lines.add(
          line(
              sheet.get("invoice"),
              "invoiceNo",
              "invoiceDate",
              "totalAmount",
              "paid",
              "remaining"));
      for (Object item : (List<?>) sheet.get("items")) {
        lines.add(line(item, "description", "quantity", "unitPrice", "lineTotal"));
      }
      for (Object payment : (List<?>) sheet.get("payments")) {
        lines.add(line(payment, "method", "paidAt", "amount"));
      }
    }
    return lines;
  }

  private static String line(Object values, String... names) {
    return Stream.of(names)
        .map(name -> String.valueOf(((Map<?, ?>) values).get(name)))
        .collect(Collectors.joining(" "));
  }

  // ---- the period (BR-22)

  /** On the day of the invoice, and what was paid later still counts. */
  @Test
  void theFirstAndTheLastDayAreInThePeriod() throws Exception {
    long customer = customer("محمد العلي");
    invoice(customer, "2026-10-31", "1");
    pay(invoice(customer, "2026-11-01", "2"), "2026-12-20", "0.5");
    invoice(customer, "2026-11-30", "4");
    invoice(customer, "2026-12-01", "8");

    expect(between(INVOICES, "2026-11-01", "2026-11-30"), "totalAmount", "4.000", "2.000");
    between(CUSTOMERS, "2026-11-01", "2026-11-30")
        .andExpect(jsonPath("$.items[0].invoiceCount").value(2))
        .andExpect(jsonPath("$.items[0].totalAmount").value("6.000"))
        .andExpect(jsonPath("$.items[0].paid").value("0.500"))
        .andExpect(jsonPath("$.items[0].lastPayment").value("2026-12-20"))
        .andExpect(jsonPath("$.totals.remaining").value("5.500"));
    expect(between(INVOICES, "2026-11-30", "2026-11-30"), "totalAmount", "4.000")
        .andExpect(jsonPath("$.filters[0]").value("يوم 30/11/2026"));
    expect(between(CUSTOMERS, "2026-11-02", "2026-11-29"), "fullName");
  }

  @Test
  void theCollectionIsByTheDayOfThePayment() throws Exception {
    long sale = invoice(customer("محمد العلي"), "2026-10-01", "100");
    pay(sale, "2026-10-31", "1");
    pay(sale, "2026-11-01", "2");
    pay(sale, "2026-11-30", "4");
    pay(sale, "2026-12-01", "8");

    expect(between(COLLECTION, "2026-11-01", "2026-11-30"), "amount", "4.000", "2.000")
        .andExpect(jsonPath("$.totals.amount").value("6.000"));
    expect(between(COLLECTION, "2026-10-01", "2026-10-30"), "amount");
  }

  @ParameterizedTest
  @CsvSource({
    "TODAY, 2026-12-25, 2026-12-24, يوم 25/12/2026",
    "MONTH, 2026-12-01, 2026-11-30, من 01/12/2026 إلى 25/12/2026",
    "YEAR, 2026-01-01, 2025-12-31, من 01/01/2026 إلى 25/12/2026"
  })
  void theReadyPeriodsStartOnTheirFirstDay(String period, String in, String out, String words)
      throws Exception {
    long customer = customer("محمد العلي");
    pay(invoice(customer, in, "2"), in, "2");
    pay(invoice(customer, out, "1"), out, "1");

    expect(report(INVOICES, "period", period), "totalAmount", "2.000")
        .andExpect(jsonPath("$.filters[0]").value(words));
    expect(report(CUSTOMERS, "period", period), "totalAmount", "2.000");
    expect(report(COLLECTION, "period", period), "amount", "2.000");
    expect(report(INVOICES, "period", "ALL"), "totalAmount", "2.000", "1.000");
  }

  /** Today is the day of the shop, and not that of UTC. */
  @Test
  void theDayChangesAtMidnightInAmman() throws Exception {
    long sale = invoice(customer("محمد العلي"), "2026-12-25", "9");
    pay(sale, "2026-12-26", "3");
    expect(report(INVOICES, "period", "TODAY"), "remaining", "6.000");
    expect(report(COLLECTION, "period", "TODAY"), "amount");

    // Still 25/12 in UTC
    CLOCK.now = Instant.parse("2026-12-25T21:00:00Z");
    expect(report(INVOICES, "period", "TODAY"), "remaining");
    expect(report(COLLECTION, "period", "TODAY"), "amount", "3.000")
        .andExpect(jsonPath("$.filters[0]").value("يوم 26/12/2026"));

    CLOCK.now = Instant.parse("2026-12-31T21:00:00Z");
    expect(report(INVOICES, "period", "MONTH"), "remaining")
        .andExpect(jsonPath("$.filters[0]").value("يوم 01/01/2027"));
    expect(report(INVOICES, "period", "YEAR"), "remaining");
  }

  @ParameterizedTest
  @CsvSource({
    "2026-12-02, 2026-12-01, from, اختر تاريخ بداية قبل تاريخ النهاية",
    "'', 2026-12-01, from, اختر تاريخ البداية",
    "2026-12-01, '', to, اختر تاريخ النهاية",
    "+999999999-01-01, 2026-12-01, from, اختر تاريخ البداية",
    "2026-12-01, +10000-01-01, to, اختر تاريخ النهاية"
  })
  void aWrongPeriodIsAnErrorAndNotAnEmptyReport(
      String from, String to, String field, String message) throws Exception {
    for (String type : List.of(CUSTOMERS, INVOICES, COLLECTION)) {
      refused(field, message, type, "period", "BETWEEN", "from", from, "to", to);
    }
  }

  /** The days are left alone with another period. */
  @Test
  void theDaysCountOnlyBetweenTwoDays() throws Exception {
    invoice(customer("محمد العلي"), "2020-01-01", "9");
    expect(report(INVOICES, "from", "2026-12-02", "to", "2026-12-01"), "totalAmount", "9.000");
  }

  // ---- more than (BR-23)

  /** TC-32 */
  @Test
  void moreInvoicesThanTheNumber() throws Exception {
    long two = customer("محمد العلي");
    invoice(two, "2026-11-01", "1");
    invoice(two, "2026-12-01", "1");
    invoice(customer("سارة حداد"), "2026-12-01", "9");
    oldDebt(customer("رنا عودة"), "2026-12-01", "10");

    expect(report(CUSTOMERS, "count", "2"), "fullName");
    expect(report(CUSTOMERS, "count", "1"), "fullName", "محمد العلي")
        .andExpect(jsonPath("$.filters[1]").value("أكثر من فاتورة واحدة"));
    expect(report(CUSTOMERS, "count", "٠"), "fullName", "سارة حداد", "محمد العلي")
        .andExpect(jsonPath("$.filters[1]").value("عدد الفواتير أكثر من 0"));
    expect(report(CUSTOMERS, "count", " "), "fullName", "رنا عودة", "سارة حداد", "محمد العلي");
    // Only the invoices of the period are counted
    expect(report(CUSTOMERS, "count", "1", "period", "MONTH"), "fullName");
  }

  @Test
  void moreThanTheAmount() throws Exception {
    long customer = customer("محمد العلي");
    pay(invoice(customer, "2026-12-01", "100"), "2026-12-02", "40");
    long other = customer("سارة حداد");
    pay(invoice(other, "2026-12-03", "60.001"), "2026-12-04", "40.001");

    // 60.000 and 20.000 remain
    for (String type : List.of(CUSTOMERS, INVOICES)) {
      expect(report(type, "amount", "60"), "remaining");
      expect(report(type, "amount", "59.999"), "remaining", "60.000")
          .andExpect(jsonPath("$.filters[1]").value("المتبقي أكثر من 59.999 د.أ"));
      expect(report(type, "amount", "٥٩٫٩٩٩"), "remaining", "60.000");
      expect(report(type, "amount", "100", "basis", "TOTAL"), "remaining");
      expect(report(type, "amount", "60.001", "basis", "TOTAL"), "totalAmount", "100.000");
      report(type, "amount", "60", "basis", "TOTAL")
          .andExpect(jsonPath("$.total").value(2))
          .andExpect(jsonPath("$.filters[1]").value("المجموع أكثر من 60 د.أ"));
    }
    expect(report(COLLECTION, "amount", "40.001"), "amount");
    expect(report(COLLECTION, "amount", "40"), "amount", "40.001")
        .andExpect(jsonPath("$.filters[1]").value("الدفعة أكثر من 40 د.أ"));
  }

  /** For a customer, the sum of the period is measured and not each invoice. */
  @Test
  void theAmountOfACustomerIsTheSum() throws Exception {
    long customer = customer("محمد العلي");
    invoice(customer, "2026-12-01", "30");
    invoice(customer, "2026-11-01", "30");
    expect(report(CUSTOMERS, "amount", "59.999"), "remaining", "60.000");
    expect(report(INVOICES, "amount", "30"), "remaining");
    expect(report(CUSTOMERS, "amount", "30", "period", "MONTH"), "remaining");
  }

  @ParameterizedTest
  @CsvSource({
    "amount, -1",
    "amount, 1.2345",
    "amount, abc",
    "amount, 1e3",
    "amount, 1234567890",
    "count, -1",
    "count, 1.5",
    "count, abc",
    "count, 1234567890"
  })
  void aWrongNumberIsAnErrorAtItsField(String field, String typed) throws Exception {
    String message =
        field.equals("count")
            ? "اكتب عدد الفواتير رقمًا صحيحًا"
            : "اكتب المبلغ رقمًا، بثلاث منازل عشرية كحد أقصى";
    refused(field, message, CUSTOMERS, field, typed);
  }

  // ---- status

  @Test
  void withSomethingRemaining() throws Exception {
    long customer = customer("محمد العلي");
    pay(invoice(customer, "2026-12-01", "10"), "2026-12-01", "9.999");
    pay(invoice(customer("سارة حداد"), "2026-12-01", "10"), "2026-12-01", "10");
    for (String type : List.of(CUSTOMERS, INVOICES)) {
      expect(report(type, "status", "OPEN"), "remaining", "0.001")
          .andExpect(jsonPath("$.filters[1]").value("عليها متبقٍ"));
    }
  }

  /** BR-21 on its border: 30 days are not late, 31 are. */
  @Test
  void onlyWhatIsOwedByALateCustomer() throws Exception {
    invoice(customer("ليث قاسم"), "2026-11-25", "5");
    long late = customer("رنا عودة");
    invoice(late, "2026-11-24", "7");
    long settled = invoice(late, "2020-01-01", "3");
    pay(settled, "2020-01-01", "3");
    jdbc.update("UPDATE payments SET paid_at = '2026-11-24'");

    expect(report(CUSTOMERS, "status", "LATE"), "fullName", "رنا عودة")
        .andExpect(jsonPath("$.items[0].late").value(true))
        .andExpect(jsonPath("$.filters[1]").value("متأخرة"));
    expect(report(INVOICES, "status", "LATE"), "remaining", "7.000");
    // Late, but nothing of what was bought then remains
    between(CUSTOMERS, "2020-01-01", "2020-12-31")
        .andExpect(jsonPath("$.items[0].late").value(true));
    expect(
        report(
            CUSTOMERS,
            "status",
            "LATE",
            "period",
            "BETWEEN",
            "from",
            "2020-01-01",
            "to",
            "2020-12-31"),
        "fullName");
    jdbc.update("UPDATE settings SET late_days = 31");
    expect(report(INVOICES, "status", "LATE"), "remaining");
  }

  /** BR-20: only what was sold below its original price, for every piece. */
  @Test
  void withADiscount() throws Exception {
    long customer = customer("محمد العلي");
    long discounted = invoice(customer, "2026-12-05", "46");
    item(discounted, 2, "23", "25");
    item(discounted, 1, "5", "4");
    item(discounted, 1, "5", null);
    long full = invoice(customer("سارة حداد"), "2026-12-04", "10");
    item(full, 2, "5", "5");

    expect(report(INVOICES), "discount", "4.000", "0.000")
        .andExpect(jsonPath("$.totals.discount").value("4.000"))
        .andExpect(jsonPath("$.totals.totalAmount").value("56.000"));
    expect(report(INVOICES, "status", "DISCOUNTED"), "discount", "4.000")
        .andExpect(jsonPath("$.filters[1]").value("فيها خصم"));
    expect(report(CUSTOMERS, "status", "DISCOUNTED"), "fullName", "محمد العلي")
        // The items do not multiply the amounts
        .andExpect(jsonPath("$.items[0].totalAmount").value("46.000"));
  }

  // ---- customer and method

  @Test
  void onlyOneCustomer() throws Exception {
    long customer = customer("محمد العلي");
    pay(invoice(customer, "2026-12-01", "10"), "2026-12-01", "2");
    pay(invoice(customer("سارة حداد"), "2026-12-01", "20"), "2026-12-01", "3");
    String id = String.valueOf(customer);

    expect(report(INVOICES, "customerId", id), "totalAmount", "10.000")
        .andExpect(jsonPath("$.filters[1]").value("الزبون محمد العلي"))
        .andExpect(jsonPath("$.customer.id").value(customer))
        .andExpect(jsonPath("$.customer.phone").value("0790000001"));
    expect(report(COLLECTION, "customerId", id), "amount", "2.000");
    for (String type : List.of(INVOICES, COLLECTION, AGEING, DETAILS)) {
      refused("customerId", "هذا الزبون غير موجود. اختر زبونًا آخر.", type, "customerId", "0");
    }
  }

  @Test
  void theMethodOfThePayment() throws Exception {
    long sale = invoice(customer("محمد العلي"), "2026-12-01", "100");
    pay(sale, "2026-12-01", "1");
    method(pay(sale, "2026-12-02", "2"), "CLIQ");
    method(pay(sale, "2026-12-03", "4"), "OTHER");

    report(COLLECTION)
        .andExpect(jsonPath("$.totals.amount").value("7.000"))
        .andExpect(jsonPath("$.totals.cash").value("1.000"))
        .andExpect(jsonPath("$.totals.cliq").value("2.000"))
        .andExpect(jsonPath("$.totals.other").value("4.000"));
    expect(report(COLLECTION, "method", "CASH"), "amount", "1.000")
        .andExpect(jsonPath("$.filters[1]").value("نقدًا"));
    expect(report(COLLECTION, "method", "CLIQ"), "amount", "2.000")
        .andExpect(jsonPath("$.filters[1]").value("كليك"))
        .andExpect(jsonPath("$.totals.cash").value("0.000"));
    expect(report(COLLECTION, "method", "OTHER"), "amount", "4.000")
        .andExpect(jsonPath("$.filters[1]").value("طريقة دفع أخرى"));
  }

  /** One line and one amount, with every invoice that it paid from the oldest. */
  @Test
  void aPaymentOnManyInvoicesIsThereOnce() throws Exception {
    long customer = customer("محمد العلي");
    long newer = invoice(customer, "2026-12-02", "100");
    long older = invoice(customer, "2026-12-01", "40");
    long payment = pay(newer, "2026-12-05", "70");
    jdbc.update("UPDATE payment_allocations SET amount = 30 WHERE payment_id = ?", payment);
    jdbc.update(
        "INSERT INTO payment_allocations (payment_id, invoice_id, amount) VALUES (?, ?, 40)",
        payment,
        older);

    expect(report(COLLECTION), "amount", "70.000")
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.totals.amount").value("70.000"))
        .andExpect(jsonPath("$.items[0].invoices.length()").value(2))
        .andExpect(jsonPath("$.items[0].invoices[0].id").value(older))
        .andExpect(jsonPath("$.items[0].invoices[1].id").value(newer));
  }

  // ---- together

  /** Each of the other customers misses exactly one filter. */
  @Test
  void allTheFiltersOfTheCustomersWorkTogether() throws Exception {
    // Two late invoices of 30 in November, each with a discount
    String[] filters = {
      "period",
      "BETWEEN",
      "from",
      "2026-11-01",
      "to",
      "2026-11-20",
      "count",
      "1",
      "amount",
      "59.999",
      "basis",
      "TOTAL",
      "status",
      "DISCOUNTED"
    };
    sales("الأول", "2026-11-01", "2026-11-20", "30", "31");
    sales("خارج الفترة", "2026-11-01", "2026-11-21", "30", "31");
    sales("فاتورة واحدة", "2026-11-01", null, "60", "61");
    sales("مبلغ أقل", "2026-11-01", "2026-11-20", "29.999", "31");
    sales("دون خصم", "2026-11-01", "2026-11-20", "30", "30");

    expect(report(CUSTOMERS, filters), "fullName", "الأول")
        .andExpect(jsonPath("$.totals.totalAmount").value("60.000"))
        .andExpect(
            content()
                .json(
                    """
                    {"filters": ["من 01/11/2026 إلى 20/11/2026", "أكثر من فاتورة واحدة",
                                 "المجموع أكثر من 59.999 د.أ", "فيها خصم"]}
                    """,
                    JsonCompareMode.LENIENT));
  }

  @Test
  void allTheFiltersOfTheInvoicesWorkTogether() throws Exception {
    long customer = customer("محمد العلي");
    invoice(customer, "2026-10-01", "30");
    invoice(customer, "2026-10-02", "30.001");
    invoice(customer, "2026-10-03", "30.001");
    pay(invoice(customer, "2026-10-01", "90"), "2026-10-01", "90");
    // A payment 31 days ago leaves the customer late
    jdbc.update("UPDATE payments SET paid_at = '2026-11-24'");
    invoice(customer("سارة حداد"), "2026-10-01", "40");

    expect(
            report(
                INVOICES,
                "period",
                "BETWEEN",
                "from",
                "2026-10-01",
                "to",
                "2026-10-02",
                "customerId",
                String.valueOf(customer),
                "amount",
                "30",
                "status",
                "LATE"),
            "remaining",
            "30.001")
        .andExpect(jsonPath("$.items[0].invoiceDate").value("2026-10-02"))
        .andExpect(jsonPath("$.filters.length()").value(4));
  }

  @Test
  void allTheFiltersOfTheCollectionWorkTogether() throws Exception {
    long customer = customer("محمد العلي");
    long sale = invoice(customer, "2026-10-01", "500");
    method(pay(sale, "2026-11-30", "20.001"), "CLIQ");
    method(pay(sale, "2026-11-29", "20"), "CLIQ");
    method(pay(sale, "2026-12-01", "21"), "CLIQ");
    pay(sale, "2026-11-30", "22");
    long other = invoice(customer("سارة حداد"), "2026-10-01", "500");
    method(pay(other, "2026-11-30", "23"), "CLIQ");

    expect(
            report(
                COLLECTION,
                "period",
                "BETWEEN",
                "from",
                "2026-11-01",
                "to",
                "2026-11-30",
                "customerId",
                String.valueOf(customer),
                "amount",
                "20",
                "method",
                "CLIQ"),
            "amount",
            "20.001")
        .andExpect(jsonPath("$.totals.amount").value("20.001"));
  }

  // ---- order and pages

  @Test
  void theTotalsAreOfTheWholeReport() throws Exception {
    long first = customer("أ");
    invoice(first, "2026-12-01", "10");
    invoice(customer("ب"), "2026-12-01", "10");
    long third = customer("ج");
    pay(invoice(third, "2026-12-03", "10.001"), "2026-12-04", "0.001");
    pay(invoice(first, "2026-12-02", "0.5"), "2026-12-04", "0.4");

    expect(report(CUSTOMERS, "size", "2"), "fullName", "أ", "ب")
        .andExpect(jsonPath("$.total").value(3))
        .andExpect(jsonPath("$.totals.remaining").value("30.100"));
    expect(report(CUSTOMERS, "size", "2", "page", "1"), "fullName", "ج")
        .andExpect(jsonPath("$.totals.remaining").value("30.100"));
    // Newest first, and on one day the last number first
    expect(report(INVOICES, "size", "3"), "customerName", "ج", "أ", "ب")
        .andExpect(jsonPath("$.totals.totalAmount").value("30.501"));
    expect(report(COLLECTION, "size", "1"), "customerName", "أ")
        .andExpect(jsonPath("$.totals.amount").value("0.401"));
    // After the last page, the number and the totals are still true
    for (String type : List.of(CUSTOMERS, INVOICES, COLLECTION)) {
      report(type, "page", "9")
          .andExpect(jsonPath("$.items").isEmpty())
          .andExpect(
              jsonPath("$.total")
                  .value(type.equals(INVOICES) ? 4 : type.equals(COLLECTION) ? 2 : 3));
    }
  }

  // ---- permissions

  /** What is closed to a CUSTOM user in its own section is not opened by a report. */
  @ParameterizedTest
  @CsvSource({
    "customers, CUSTOMERS:view",
    "invoices, INVOICES:view",
    "collection, PAYMENTS:view",
    "ageing, CUSTOMERS:view"
  })
  void eachReportNeedsTheSectionThatItLists(String type, String section) throws Exception {
    List<String> others =
        List.of("CUSTOMERS:view", "INVOICES:view", "PAYMENTS:view", "PRODUCTS:view").stream()
            .filter(permission -> !permission.equals(section))
            .toList();
    String path = "/api/reports/" + type;
    CurrentUser without = user(Role.CUSTOM, with(others, "REPORTS:view"));
    CurrentUser withoutReports = user(Role.CUSTOM, with(others, section));
    for (CurrentUser reader : List.of(without, withoutReports)) {
      mvc.perform(as(reader, path))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
    for (CurrentUser reader :
        List.of(user(Role.CUSTOM, "REPORTS:view", section), user(Role.VIEWER))) {
      mvc.perform(as(reader, path)).andExpect(status().isOk());
    }
  }

  /** The day of the last payment belongs to the payments, as on the home page. */
  @Test
  void theLastPaymentIsHiddenWithThePayments() throws Exception {
    pay(invoice(customer("محمد العلي"), "2026-12-01", "10"), "2026-12-02", "4");
    CurrentUser reader = user(Role.CUSTOM, "REPORTS:view", "CUSTOMERS:view");
    mvc.perform(as(reader, "/api/reports/customers"))
        .andExpect(jsonPath("$.items[0].lastPayment").value(nullValue()))
        .andExpect(jsonPath("$.items[0].remaining").value("6.000"));
  }

  /** They list the invoices, and are found by a customer. */
  @Test
  void theDetailsNeedTheCustomersAndTheInvoices() throws Exception {
    long customer = customer("محمد العلي");
    pay(invoice(customer, "2026-12-01", "10"), "2026-12-02", "4");
    String id = String.valueOf(customer);
    String[] all = {"REPORTS:view", "CUSTOMERS:view", "INVOICES:view"};
    for (String missing : all) {
      String[] others =
          Stream.concat(Stream.of(all), Stream.of("PAYMENTS:view", "PRODUCTS:view"))
              .filter(permission -> !permission.equals(missing))
              .toArray(String[]::new);
      mvc.perform(
              as(user(Role.CUSTOM, others), "/api/reports/customer-details")
                  .param("customerId", id))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
    mvc.perform(as(user(Role.CUSTOM, all), "/api/reports/customer-details").param("customerId", id))
        .andExpect(status().isOk())
        // Hidden, and not as if nothing was paid. The page of the invoice does the same
        .andExpect(jsonPath("$.items[0].payments").value(nullValue()))
        .andExpect(jsonPath("$.items[0].invoice.paid").value("4.000"));
    mvc.perform(as(user(Role.VIEWER), "/api/reports/customer-details").param("customerId", id))
        .andExpect(jsonPath("$.items[0].payments[0].amount").value("4.000"));
  }

  /** Its answer has a name and a phone, also of who is in no report. */
  @ParameterizedTest
  @ValueSource(strings = {INVOICES, COLLECTION})
  void theFilterOfACustomerNeedsTheCustomers(String type) throws Exception {
    String path = "/api/reports/" + type;
    String id = String.valueOf(customer("محمد العلي"));
    CurrentUser reader = user(Role.CUSTOM, "REPORTS:view", "INVOICES:view", "PAYMENTS:view");
    mvc.perform(as(reader, path)).andExpect(status().isOk());
    mvc.perform(as(reader, path).param("customerId", id)).andExpect(status().isForbidden());
  }

  @ParameterizedTest
  @CsvSource({"period, SOON", "status, PAID", "basis, PAID", "method, CARD", "customerId, x"})
  void anUnknownChoiceIsABadRequest(String name, String value) throws Exception {
    mvc.perform(as(OWNER, "/api/reports/invoices").param(name, value))
        .andExpect(status().isBadRequest());
  }

  // ---- helpers

  /** What design/prototype/Reports.dc.html shows, with numbers that no other test uses. */
  private final class Design {
    final long khaled = customer("خالد النمر");
    final long mohammad = customer("محمد العلي");
    final long sara = customer("سارة حداد");
    final long rana = customer("رنا عودة");
    final long layth = customer("ليث قاسم");
    final long i1035 = numbered(invoice(rana, "2026-11-12", "70"), 9035);
    final long i1036 = numbered(invoice(mohammad, "2026-11-15", "90"), 9036);
    final long i1040 = numbered(invoice(sara, "2026-11-27", "115.5"), 9040);
    final long i1041 = numbered(invoice(layth, "2026-11-28", "62.25"), 9041);

    Design() {
      long i1018 = numbered(invoice(mohammad, "2026-10-10", "35"), 9018);
      long i1019 = numbered(invoice(khaled, "2026-10-11", "360"), 9019);
      long i1042 = numbered(invoice(mohammad, "2026-12-01", "260"), 9042);
      item(i1042, "Tecno Camon 40 Pro 5G", 1, "235", "235");
      item(i1042, "شاحن سريع", 1, "25", "25");
      item(i1036, "شاحن سريع", 2, "23", "25");
      item(i1036, "سماعات سلكية", 2, "12", "12");
      item(i1036, "لاصقة حماية للشاشة", 4, "5", "5");
      item(i1018, "سماعات سلكية", 1, "12", "12");
      item(i1018, "شاحن سريع", 1, "23", "23");
      pay(i1019, "2026-11-02", "40");
      method(pay(i1018, "2026-11-05", "15"), "CLIQ");
      pay(i1018, "2026-11-20", "20");
      pay(i1042, "2026-12-01", "150");
      method(pay(i1041, "2026-12-10", "20"), "CLIQ");
      pay(i1040, "2026-12-18", "30");
      pay(i1036, "2026-12-25", "50");
    }
  }

  private long numbered(long invoice, int number) {
    jdbc.update("UPDATE invoices SET invoice_no = ? WHERE id = ?", number, invoice);
    return invoice;
  }

  private ResultActions details(long customer) throws Exception {
    return report(DETAILS, "customerId", String.valueOf(customer));
  }

  private ResultActions report(String type, String... parameters) throws Exception {
    return mvc.perform(with(as(OWNER, "/api/reports/" + type), parameters))
        .andExpect(status().isOk());
  }

  private ResultActions between(String type, String from, String to) throws Exception {
    return report(type, "period", "BETWEEN", "from", from, "to", to);
  }

  private void refused(String field, String message, String type, String... parameters)
      throws Exception {
    mvc.perform(with(as(OWNER, "/api/reports/" + type), parameters))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors.length()").value(1))
        .andExpect(jsonPath("$.errors." + field).value(message));
  }

  private static MockHttpServletRequestBuilder with(
      MockHttpServletRequestBuilder request, String... parameters) {
    for (int i = 0; i < parameters.length; i += 2) {
      request.param(parameters[i], parameters[i + 1]);
    }
    return request;
  }

  private static String[] with(List<String> permissions, String another) {
    return Stream.concat(permissions.stream(), Stream.of(another)).toArray(String[]::new);
  }

  private static MockHttpServletRequestBuilder as(CurrentUser reader, String path) {
    return get(path)
        .with(
            authentication(
                UsernamePasswordAuthenticationToken.authenticated(reader, null, List.of())));
  }

  private static String body(ResultActions answer) throws Exception {
    return answer
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  /** The lines of the page by one of their fields, in their order. */
  private static ResultActions expect(ResultActions answer, String field, String... values)
      throws Exception {
    assertThat(JsonPath.<List<String>>read(body(answer), "$.items[*]." + field))
        .containsExactly(values);
    return answer;
  }

  private static CurrentUser user(Role role, String... permissions) {
    return new CurrentUser(1L, "reader", "سارة", role, false, List.of(permissions));
  }

  private long customer(String name) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, ?) RETURNING id",
        Long.class,
        name,
        "079000%04d".formatted(++phones));
  }

  /** One or two invoices, each with one item. */
  private void sales(String name, String first, String second, String price, String listPrice) {
    long customer = customer(name);
    item(invoice(customer, first, price), 1, price, listPrice);
    if (second != null) {
      item(invoice(customer, second, price), 1, price, listPrice);
    }
  }

  private long invoice(long customer, String day, String total) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (gen_random_uuid(), ?, 'SALE', ?::date, ?::numeric, ?) RETURNING id
        """,
        Long.class,
        customer,
        day,
        total,
        seller);
  }

  private long oldDebt(long customer, String day, String total) {
    long id = invoice(customer, day, total);
    jdbc.update("UPDATE invoices SET type = 'OPENING_BALANCE' WHERE id = ?", id);
    return id;
  }

  private void item(long invoice, int quantity, String price, String listPrice) {
    item(invoice, "سلعة", quantity, price, listPrice);
  }

  private void item(long invoice, String name, int quantity, String price, String listPrice) {
    jdbc.update(
        """
        INSERT INTO invoice_items
          (invoice_id, product_id, description, quantity, unit_price, list_price, line_total)
        SELECT ?, min(id), ?, ?, ?::numeric, ?::numeric, ? * ?::numeric FROM products
        """,
        invoice,
        name,
        quantity,
        price,
        listPrice,
        quantity,
        price);
  }

  private long pay(long invoice, String day, String amount) {
    return jdbc.queryForObject(
        """
        WITH p AS (
          INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
          SELECT gen_random_uuid(), customer_id, ?::numeric, 'CASH', ?::date, ?
          FROM invoices WHERE id = ?
          RETURNING id, amount)
        INSERT INTO payment_allocations (payment_id, invoice_id, amount)
        SELECT id, ?, amount FROM p RETURNING payment_id
        """,
        Long.class,
        amount,
        day,
        seller,
        invoice,
        invoice);
  }

  private void method(long payment, String method) {
    jdbc.update("UPDATE payments SET method = ? WHERE id = ?", method, payment);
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
