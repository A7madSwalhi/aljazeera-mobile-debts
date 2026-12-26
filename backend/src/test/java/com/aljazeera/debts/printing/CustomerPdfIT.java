package com.aljazeera.debts.printing;

import static com.aljazeera.debts.printing.PdfText.keep;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.ContentDisposition;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.transaction.annotation.Transactional;

/** The invoice and the receipt that the customer takes along (FR-15). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class CustomerPdfIT {

  /** 16:40 on 25/12 in Amman. */
  private static final MovableClock CLOCK = new MovableClock(Instant.parse("2026-12-25T13:40:00Z"));

  private static final CurrentUser OWNER = user(Role.ADMIN);

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private long seller;
  private long mohammad;

  static Clock clock() {
    return CLOCK;
  }

  /** In a transaction that is rolled back, so the other tests see only the seed. */
  @BeforeEach
  void aCustomer() {
    seller =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('pdf', '-', 'سارة', 'VIEWER') RETURNING id
            """,
            Long.class);
    jdbc.update(
        "UPDATE settings SET shop_name = 'محل الاختبار', shop_phone = '0790000100',"
            + " shop_address = 'شارع مخترع'");
    mohammad = customer("محمد العلي", "0790000101");
  }

  // ---- the invoice

  @Test
  void anInvoicePaidInPart() throws Exception {
    long sale = invoice(9042, mohammad, "2026-12-01", "260");
    item(sale, "Tecno Camon 40 Pro 5G", 1, "235", "235");
    // Sold above the original price: only the page of the shop could tell
    item(sale, "شاحن سريع", 1, "25", "20");
    pay(8061, "2026-12-01", "150.5", "CASH", sale);
    byte[] pdf = keep("invoice", invoicePdf(sale));
    assertThat(PdfText.pages(pdf)).hasSize(1);
    assertThat(PdfText.pages(pdf).getFirst())
        .startsWith("محل الاختبار", "هاتف المحل: 0790000100", "العنوان: شارع مخترع");
    assertThat(PdfText.of(pdf))
        .contains("تاريخ الفاتورة 01/12/2026 9042 فاتورة الزبون: محمد العلي")
        .contains("المجموع (د.أ) 260.000 المدفوع 150.500 المتبقي 109.500")
        .contains(
            "السلعة Tecno Camon 40 Pro 5G شاحن سريع المجموع الكمية 1 1"
                + " السعر (د.أ) 235.000 25.000 المجموع (د.أ) 235.000 25.000 260.000",
            "المدفوع والمتبقي على هذه الفاتورة حتى وقت الإصدار.",
            "أصدره: صاحب المحل، 25/12/2026 الساعة 16:40",
            "فاتورة 9042، صفحة 1 من 1")
        .doesNotContain("خصم", "الأصلي", "20.000", "الاستحقاق", "بدل", "null");
  }

  @Test
  void anInvoiceWithADiscountAndADueDate() throws Exception {
    long sale = invoice(9036, mohammad, "2026-11-15", "70");
    jdbc.update("UPDATE invoices SET due_date = '2027-01-15' WHERE id = ?", sale);
    item(sale, "شاحن سريع", 2, "23", "25");
    item(sale, "سماعات سلكية", 2, "12", "12");
    byte[] pdf = keep("invoice-discount", invoicePdf(sale));
    assertThat(PdfText.of(pdf))
        .contains("الزبون: محمد العلي، تاريخ الاستحقاق 15/01/2027")
        .contains("المجموع بعد الخصم (د.أ) 70.000 الخصم 4.000 المدفوع 0.000 المتبقي 70.000")
        .contains(
            "الكمية 2 2 السعر الأصلي 25.000 السعر (د.أ) 23.000 12.000"
                + " المجموع (د.أ) 46.000 24.000 70.000");
  }

  @Test
  void anOldDebt() throws Exception {
    long debt = invoice(9043, mohammad, "2025-06-01", "90");
    jdbc.update(
        "UPDATE invoices SET type = 'OPENING_BALANCE', notes = 'ملاحظة للمحل' WHERE id = ?", debt);
    pay(8070, "2026-12-20", "40", "CLIQ", debt);
    byte[] pdf = keep("old-debt", invoicePdf(debt));
    assertThat(PdfText.of(pdf))
        .contains("تاريخ الدين 01/06/2025 9043 دين قديم الزبون: محمد العلي")
        .contains("المجموع (د.أ) 90.000 المدفوع 40.000 المتبقي 50.000")
        .contains(
            "دين سابق من دفتر المحل، دون تفصيل سلع.",
            "المدفوع والمتبقي على هذا الدين حتى وقت الإصدار.")
        .doesNotContain("فاتورة", "السلعة", "ملاحظة");
    getInvoice(OWNER, debt).andExpect(fileName("دين-قديم-9043-2026-12-25.pdf"));
  }

  /** Each page has the header again, and the sum is on the last one. */
  @Test
  void aLongInvoice() throws Exception {
    long sale = invoice(9001, mohammad, "2026-12-01", "120");
    for (int i = 1; i <= 80; i++) {
      item(sale, "سلعة رقم " + i, 1, "1.5", "1.5");
    }
    List<List<String>> pages = PdfText.pages(keep("invoice-long", invoicePdf(sale)));
    assertThat(pages).hasSizeGreaterThan(2);
    List<String> items = new ArrayList<>();
    for (int i = 0; i < pages.size(); i++) {
      List<String> page = pages.get(i);
      assertThat(page).contains("السلعة", "الكمية", "السعر (د.أ)");
      assertThat(String.join(" ", page))
          .contains("فاتورة 9001، صفحة " + (i + 1) + " من " + pages.size());
      List<String> found = page.stream().filter(line -> line.startsWith("سلعة رقم")).toList();
      assertThat(page.stream().filter("1"::equals)).hasSameSizeAs(found);
      items.addAll(found);
    }
    assertThat(items)
        .containsExactlyElementsOf(
            IntStream.rangeClosed(1, 80).mapToObj(i -> "سلعة رقم " + i).toList());
    assertThat(pages.getLast()).contains("120.000");
  }

  @Test
  void longNamesAndTheLargestAmounts() throws Exception {
    String name = "عبد الرحمن محمد مصطفى " + "الحسيني ".repeat(9).strip();
    long customer = customer(name, "0790000102");
    long sale = invoice(9002, customer, "2026-12-01", "999999999.999");
    item(sale, "هاتف " + "بذاكرة كبيرة ".repeat(14).strip(), 1, "999999989.999", "999999999.999");
    item(sale, "م".repeat(150), 1000, "0.01", "0.01");
    pay(8001, "2026-12-02", "0.001", "OTHER", sale);
    String text = PdfText.of(keep("invoice-extreme", invoicePdf(sale)));
    assertThat(text.split("الحسيني", -1)).hasSize(10);
    assertThat(text.split("كبيرة", -1)).hasSize(15);
    assertThat(text)
        .contains(
            "المجموع بعد الخصم (د.أ) 999999999.999 الخصم 10.000 المدفوع 0.001"
                + " المتبقي 999999999.998")
        .contains("السعر (د.أ) 999999989.999 0.010");
    assertThat(PdfText.of(keep("receipt-extreme", receiptPdf(receiptId(8001)))))
        .contains("0.001", "أخرى", "999999999.998");
  }

  // ---- the receipt

  /** TC-52: the balance is of all the invoices, and as it is now. */
  @Test
  void aReceiptForTwoInvoices() throws Exception {
    long first = invoice(9036, mohammad, "2026-11-15", "40");
    long second = invoice(9042, mohammad, "2026-12-01", "260");
    long debt = invoice(9043, mohammad, "2026-12-02", "15");
    jdbc.update("UPDATE invoices SET type = 'OPENING_BALANCE' WHERE id = ?", debt);
    long payment = pay(8096, "2026-12-20", "70", "CLIQ", first, second);
    pay(8097, "2026-12-21", "5", "CASH", debt);
    // Of someone else, who must not be in it
    long sara = customer("سارة حداد", "0790000103");
    pay(8098, "2026-12-20", "33", "CASH", invoice(9050, sara, "2026-12-01", "77"));
    byte[] pdf = keep("receipt", receiptPdf(payment));
    assertThat(PdfText.pages(pdf)).hasSize(1);
    assertThat(PdfText.of(pdf))
        .startsWith("محل الاختبار هاتف المحل: 0790000100 العنوان: شارع مخترع")
        .contains("تاريخ الدفع 20/12/2026", "إيصال", "R-8096", "الزبون: محمد العلي")
        .contains(
            "المبلغ المدفوع (د.أ) 70.000 طريقة الدفع كليك المتبقي على الزبون (د.أ) 240.000",
            "دُفعت على فاتورة 9036 فاتورة 9042 المجموع القيمة (د.أ) 40.000 30.000 70.000",
            "المتبقي على الزبون من كل فواتيره وديونه، حتى وقت الإصدار.")
        .doesNotContain("سارة", "77.000", "33.000", "الاستحقاق", "بدل", "null");
    assertThat(PdfText.of(receiptPdf(receiptId(8097)))).contains("دُفعت على دين قديم 9043");
    getReceipt(OWNER, payment).andExpect(fileName("إيصال-R-8096-2026-12-25.pdf"));
  }

  // ---- the same as the pages

  @Test
  void theNumbersAreTheOnesOfThePages() throws Exception {
    long sale = invoice(9036, mohammad, "2026-11-15", "46.75");
    item(sale, "شاحن سريع", 2, "23.375", "25.125");
    long payment = pay(8096, "2026-12-20", "20.005", "CASH", sale);
    String text = PdfText.of(invoicePdf(sale));
    String page = body("/api/invoices/" + sale);
    for (String field :
        List.of("totalAmount", "paid", "remaining", "discountTotal", "items[0].unitPrice")) {
      assertThat(text).contains(JsonPath.<String>read(page, "$." + field));
    }
    text = PdfText.of(receiptPdf(payment));
    page = body("/api/payments/" + payment);
    for (String field : List.of("amount", "customerBalance", "allocations[0].amount")) {
      assertThat(text).contains(JsonPath.<String>read(page, "$." + field));
    }
  }

  // ---- what stays in the shop

  /** The words for the staff, the phone, and the payments that do not count. */
  @Test
  void nothingInternal() throws Exception {
    long wrong = invoice(9041, mohammad, "2026-12-01", "99");
    voidRow("invoices", wrong, "سبب داخلي");
    long sale = invoice(9042, mohammad, "2026-12-01", "260");
    item(sale, "هاتف", 1, "260", "260");
    jdbc.update(
        "UPDATE invoices SET notes = 'ملاحظة داخلية', replaces_id = ? WHERE id = ?", wrong, sale);
    long wrongPayment = pay(8094, "2026-12-20", "50", "CASH", sale);
    voidRow("payments", wrongPayment, "سبب داخلي");
    long right = pay(8095, "2026-12-20", "5", "CASH", sale);
    jdbc.update(
        "UPDATE payments SET notes = 'ملاحظة داخلية', replaces_id = ? WHERE id = ?",
        wrongPayment,
        right);
    String invoice = PdfText.of(keep("invoice-corrected", invoicePdf(sale)));
    String receipt = PdfText.of(keep("receipt-corrected", receiptPdf(right)));
    assertThat(invoice)
        .contains("الزبون: محمد العلي، بدل الفاتورة الملغاة 9041", "المدفوع 5.000 المتبقي 255.000");
    assertThat(receipt).contains("الزبون: محمد العلي، بدل الإيصال الملغى", "R-8094", "255.000");
    for (String text : List.of(invoice, receipt)) {
      assertThat(text).doesNotContain("داخلي", "0790000101", "50.000", "99.000");
    }
  }

  // ---- refusals

  /** TC-53 */
  @Test
  void aVoidedOneIsNotPrinted() throws Exception {
    long sale = invoice(9042, mohammad, "2026-12-01", "260");
    long payment = pay(8094, "2026-12-20", "50", "CASH", sale);
    voidRow("payments", payment, "خطأ");
    voidRow("invoices", sale, "خطأ");
    long debt = invoice(9043, mohammad, "2026-12-01", "20");
    jdbc.update("UPDATE invoices SET type = 'OPENING_BALANCE' WHERE id = ?", debt);
    voidRow("invoices", debt, "خطأ");
    refused(getInvoice(OWNER, sale), 409, "INVOICE_ALREADY_VOIDED")
        .andExpect(jsonPath("$.detail").value("هذه الفاتورة ملغاة، فلا تُطبع للزبون."));
    refused(getInvoice(OWNER, debt), 409, "INVOICE_ALREADY_VOIDED")
        .andExpect(jsonPath("$.detail").value("هذا الدين القديم ملغى، فلا يُطبع للزبون."));
    refused(getReceipt(OWNER, payment), 409, "PAYMENT_ALREADY_VOIDED")
        .andExpect(jsonPath("$.detail").value("هذه الدفعة ملغاة، فلا يُطبع إيصالها."));
    refused(getInvoice(OWNER, 0), 404, "INVOICE_NOT_FOUND");
    refused(getReceipt(OWNER, 0), 404, "PAYMENT_NOT_FOUND");
    // Each of them gave its turn back
    receiptPdf(pay(8099, "2026-12-20", "5", "CASH", invoice(9044, mohammad, "2026-12-01", "9")));
  }

  /** AccessIT tries every role. Here the page and its file are asked for by the same users. */
  @Test
  void theSamePermissionsAsThePage() throws Exception {
    long sale = invoice(9042, mohammad, "2026-12-01", "260");
    long payment = pay(8094, "2026-12-20", "50", "CASH", sale);
    CurrentUser invoicesOnly = user(Role.CUSTOM, "INVOICES:view");
    CurrentUser paymentsOnly = user(Role.CUSTOM, "PAYMENTS:view");
    CurrentUser others = user(Role.CUSTOM, "CUSTOMERS:view", "REPORTS:view");
    getInvoice(invoicesOnly, sale).andExpect(status().isOk());
    refused(getReceipt(invoicesOnly, payment), 403, "ACCESS_DENIED");
    refused(getInvoice(paymentsOnly, sale), 403, "ACCESS_DENIED");
    refused(getInvoice(others, sale), 403, "ACCESS_DENIED");
    refused(getReceipt(others, payment), 403, "ACCESS_DENIED");
    mvc.perform(get("/api/invoices/" + sale + "/pdf")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/payments/" + payment + "/pdf")).andExpect(status().isUnauthorized());

    // Without the balance, which the page of this user does not have either
    assertThat(PdfText.of(bytes(getReceipt(paymentsOnly, payment))))
        .contains("50.000", "فاتورة 9042")
        .doesNotContain("المتبقي", "210.000", "null");
    assertThat(PdfText.of(bytes(getReceipt(user(Role.VIEWER), payment)))).contains("210.000");
  }

  // ---- the answer

  @Test
  void theFileNameSaysNothingAboutTheCustomer() throws Exception {
    long sale = invoice(9042, mohammad, "2026-12-01", "260");
    getInvoice(OWNER, sale)
        .andExpect(header().string("Content-Type", "application/pdf"))
        .andExpect(header().string("Cache-Control", containsString("no-store")))
        .andExpect(fileName("فاتورة-9042-2026-12-25.pdf"));
  }

  // ---- helpers

  private byte[] invoicePdf(long id) throws Exception {
    return bytes(getInvoice(OWNER, id));
  }

  private byte[] receiptPdf(long id) throws Exception {
    return bytes(getReceipt(OWNER, id));
  }

  private ResultActions getInvoice(CurrentUser reader, long id) throws Exception {
    return open(reader, "/api/invoices/" + id + "/pdf");
  }

  private ResultActions getReceipt(CurrentUser reader, long id) throws Exception {
    return open(reader, "/api/payments/" + id + "/pdf");
  }

  private ResultActions open(CurrentUser reader, String path) throws Exception {
    return mvc.perform(
        get(path)
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(reader, null, List.of()))));
  }

  private static byte[] bytes(ResultActions answer) throws Exception {
    return answer.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
  }

  private String body(String path) throws Exception {
    return new String(bytes(open(OWNER, path)), StandardCharsets.UTF_8);
  }

  private static ResultActions refused(ResultActions answer, int status, String code)
      throws Exception {
    return answer.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
  }

  private static ResultMatcher fileName(String name) {
    return result ->
        assertThat(
                ContentDisposition.parse(result.getResponse().getHeader("Content-Disposition"))
                    .getFilename())
            .isEqualTo(name);
  }

  private static CurrentUser user(Role role, String... permissions) {
    return new CurrentUser(1L, "reader", "صاحب المحل", role, false, List.of(permissions));
  }

  private long customer(String name, String phone) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, ?) RETURNING id",
        Long.class,
        name,
        phone);
  }

  private long invoice(int number, long customer, String day, String total) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices
          (request_key, invoice_no, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (gen_random_uuid(), ?, ?, 'SALE', ?::date, ?::numeric, ?) RETURNING id
        """,
        Long.class,
        number,
        customer,
        day,
        total,
        seller);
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

  /** On these invoices of one customer, each one paid in full before the next. */
  private long pay(int receipt, String day, String amount, String method, long... invoices) {
    long payment =
        jdbc.queryForObject(
            """
            INSERT INTO payments
              (request_key, receipt_no, customer_id, amount, method, paid_at, created_by)
            SELECT gen_random_uuid(), ?, customer_id, ?::numeric, ?, ?::date, ?
            FROM invoices WHERE id = ? RETURNING id
            """,
            Long.class,
            receipt,
            amount,
            method,
            day,
            seller,
            invoices[0]);
    for (long invoice : invoices) {
      jdbc.update(
          """
          INSERT INTO payment_allocations (payment_id, invoice_id, amount)
          SELECT p.id, i.id, least(i.total_amount, p.amount - coalesce(
            (SELECT sum(a.amount) FROM payment_allocations a WHERE a.payment_id = p.id), 0))
          FROM payments p, invoices i WHERE p.id = ? AND i.id = ?
          """,
          payment,
          invoice);
    }
    return payment;
  }

  private long receiptId(int receipt) {
    return jdbc.queryForObject("SELECT id FROM payments WHERE receipt_no = ?", Long.class, receipt);
  }

  private void voidRow(String table, long id, String reason) {
    jdbc.update(
        "UPDATE " + table + " SET voided_at = now(), voided_by = ?, void_reason = ? WHERE id = ?",
        seller,
        reason,
        id);
  }
}
