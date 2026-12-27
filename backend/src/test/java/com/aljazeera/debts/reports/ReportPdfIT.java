package com.aljazeera.debts.reports;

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
import com.aljazeera.debts.printing.PdfText;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** The reports as PDF (FR-20). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ReportPdfIT {

  /** 16:40 on 25/12 in Amman, as in design/pdf/report-samples.pdf. */
  private static final MovableClock CLOCK = new MovableClock(Instant.parse("2026-12-25T13:40:00Z"));

  private static final String DETAILS = "customer-details";
  private static final CurrentUser OWNER = user(Role.ADMIN);

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private long seller;
  private int phones;

  static Clock clock() {
    return CLOCK;
  }

  /** In a transaction that is rolled back, so the other tests see only the seed. */
  @BeforeEach
  void aSeller() {
    seller =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('pdf', '-', 'سارة', 'VIEWER') RETURNING id
            """,
            Long.class);
  }

  // ---- the design

  /** design/pdf/report-samples.pdf, column by column. The shop has its own test. */
  @Test
  void theCustomersOfTheDesign() throws Exception {
    design();
    byte[] pdf = keep("customers", pdf("customers", "amount", "50"));
    assertThat(PdfText.pages(pdf)).hasSize(1);
    assertThat(PdfText.of(pdf))
        .contains("تقرير الزبائن", "كل الفترات", "الفلاتر: المتبقي أكثر من 50 د.أ")
        .contains(
            "عدد الزبائن 4 مجموع الفواتير (د.أ) 930.500 المدفوع 305.000 المتبقي 625.500",
            "الزبون خالد النمر (متأخر) محمد العلي سارة حداد رنا عودة (متأخر) المجموع",
            "الهاتف 0790000001 0790000002 0790000003 0790000004",
            "عدد الفواتير 1 3 1 1 6",
            "المجموع 360.000 385.000 115.500 70.000 930.500",
            "المدفوع 40.000 235.000 30.000 0.000 305.000",
            "المتبقي (د.أ) 320.000 150.000 85.500 70.000 625.500",
            "الفترة محسوبة على تاريخ الفاتورة، والمدفوع والمتبقي حتى يوم الإصدار.")
        .contains("أصدره: صاحب المحل، 25/12/2026 الساعة 16:40", "صفحة 1 من 1");
  }

  @Test
  void theInvoicesOfTheDesign() throws Exception {
    design();
    byte[] pdf =
        keep(
            "invoices",
            pdf("invoices", "period", "BETWEEN", "from", "2026-11-01", "to", "2026-11-30"));
    assertThat(PdfText.of(pdf))
        .contains("تقرير الفواتير", "من 01/11/2026 إلى 30/11/2026", "الفلاتر: كل الزبائن")
        .contains(
            "عدد الفواتير 4 المجموع (د.أ) 337.750 الخصم 4.000 المتبقي 237.750",
            "الفاتورة 9041 9040 9036 9035 المجموع",
            "التاريخ 28/11/2026 27/11/2026 15/11/2026 12/11/2026",
            "الزبون ليث قاسم سارة حداد محمد العلي رنا عودة",
            "الخصم 0.000 0.000 4.000 0.000 4.000",
            "المجموع 62.250 115.500 90.000 70.000 337.750",
            "المدفوع 20.000 30.000 50.000 0.000 100.000",
            "المتبقي 42.250 85.500 40.000 70.000 237.750")
        .doesNotContain("ديون قديمة");
  }

  @Test
  void theCollectionOfTheDesign() throws Exception {
    design();
    byte[] pdf = keep("collection", pdf("collection", "period", "MONTH"));
    assertThat(PdfText.of(pdf))
        .contains("تقرير التحصيل", "من 01/12/2026 إلى 25/12/2026")
        .contains(
            "مجموع التحصيل (د.أ) 250.000 نقدًا 230.000 كليك 20.000 عدد الدفعات 4",
            "الإيصال R-8094 R-8088 R-8079 R-8061 المجموع",
            "التاريخ 25/12/2026 18/12/2026 10/12/2026 01/12/2026",
            "الزبون محمد العلي سارة حداد ليث قاسم محمد العلي",
            "الفاتورة 9036 9040 9041 9042",
            "الطريقة نقدًا نقدًا كليك نقدًا",
            "القيمة (د.أ) 50.000 30.000 20.000 150.000 250.000",
            "الفترة محسوبة على تاريخ الدفع. لا يشمل الدفعات الملغاة.")
        .doesNotContain("أخرى");
  }

  @Test
  void theAgeingOfTheDesign() throws Exception {
    design();
    byte[] pdf = keep("ageing", pdf("ageing"));
    assertThat(PdfText.of(pdf))
        .contains("تقرير أعمار الديون", "حتى تاريخ 25/12/2026", "الفلاتر: كل الزبائن")
        .contains(
            "مجموع الديون (د.أ) 667.750 حتى 30 يومًا 237.750"
                + " 31 إلى 60 يومًا 110.000 أكثر من 60 يومًا 320.000",
            "حتى 30 يومًا 0.000 110.000 85.500 0.000 42.250 237.750",
            "31 إلى 60 0.000 40.000 0.000 70.000 0.000 110.000",
            "أكثر من 60 320.000 0.000 0.000 0.000 0.000 320.000",
            "المجموع (د.أ) 320.000 150.000 85.500 70.000 42.250 667.750",
            "العمر محسوب من تاريخ الفاتورة، على المتبقي منها فقط.");
  }

  @Test
  void theDetailsOfTheDesign() throws Exception {
    long mohammad = design();
    byte[] pdf = keep("customer-details", pdf(DETAILS, "customerId", String.valueOf(mohammad)));
    assertThat(PdfText.pages(pdf)).hasSize(1);
    assertThat(PdfText.of(pdf))
        .contains(
            "محمد العلي",
            "تفاصيل حساب الزبون، الهاتف 0790000002، جبل الحسين",
            "عدد الفواتير 3 المجموع (د.أ) 385.000 المدفوع 235.000 المتبقي 150.000",
            "فاتورة 9042",
            "السلعة Tecno Camon 40 Pro 5G شاحن سريع الكمية 1 1"
                + " السعر (د.أ) 235.000 25.000 المجموع (د.أ) 235.000 25.000"
                + " الدفعة R-8061 الطريقة نقدًا التاريخ 01/12/2026 القيمة (د.أ) 150.000",
            "فاتورة 9036",
            "السلعة شاحن سريع سماعات سلكية لاصقة حماية للشاشة الكمية 2 2 4"
                + " السعر (د.أ) 23.000 12.000 5.000 المجموع (د.أ) 46.000 24.000 20.000",
            "فاتورة 9018",
            "الدفعة R-8010 R-8038 الطريقة كليك نقدًا"
                + " التاريخ 05/11/2026 20/11/2026 القيمة (د.أ) 15.000 20.000")
        .doesNotContain("(تابع)");
  }

  // ---- the same as the page

  /** Whatever the filters are, the rows and the sums are the ones that the page gets (S-34). */
  @Test
  void theNumbersAreTheOnesOfThePage() throws Exception {
    String mohammad = String.valueOf(design());
    for (String[] filters :
        new String[][] {
          {},
          {"period", "MONTH"},
          {"period", "BETWEEN", "from", "2026-10-11", "to", "2026-11-27"},
          {"amount", "80"},
          {"amount", "80", "basis", "TOTAL"},
          {"status", "LATE"},
          {"status", "DISCOUNTED"},
          {"method", "CLIQ"},
          {"count", "2"}
        }) {
      same("customers", filters, "المتبقي (د.أ)", "remaining", "remaining");
      same("customers", filters, "عدد الفواتير", "invoiceCount", "invoiceCount");
      same("invoices", filters, "المدفوع", "paid", "paid");
      same("invoices", filters, "الخصم", "discount", "discount");
      same("collection", filters, "القيمة (د.أ)", "amount", "amount");
      same("ageing", filters, "31 إلى 60", "from31To60", "from31To60");
      same("ageing", filters, "المجموع (د.أ)", "remaining", "remaining");
    }
    same("invoices", new String[] {"customerId", mohammad}, "المتبقي", "remaining", "remaining");
    String page = body(open(OWNER, DETAILS, "customerId", mohammad, "period", "MONTH"));
    String pdf = PdfText.of(pdf(DETAILS, "customerId", mohammad, "period", "MONTH"));
    List<Object> numbers = new ArrayList<>(JsonPath.<List<Object>>read(page, "$.items..amount"));
    numbers.addAll(JsonPath.<List<Object>>read(page, "$.items..lineTotal"));
    numbers.addAll(JsonPath.<List<Object>>read(page, "$.totals[*]"));
    assertThat(numbers).hasSize(8);
    numbers.forEach(number -> assertThat(pdf).contains(number.toString()));
    assertThat(pdf).contains("فاتورة 9042").doesNotContain("9036", "9018");
  }

  /** One column with its sum under it, as text of the page and as text of the PDF. */
  private void same(String report, String[] filters, String column, String field, String sum)
      throws Exception {
    String page = body(open(OWNER, report, filters));
    List<Object> values = new ArrayList<>(JsonPath.<List<Object>>read(page, "$.items[*]." + field));
    if (values.isEmpty()) {
      refused(open(OWNER, report + ".pdf", filters), "REPORT_EMPTY");
      return;
    }
    values.add(JsonPath.read(page, "$.totals." + sum));
    assertThat(PdfText.of(pdf(report, filters)))
        .as(report + String.join(" ", filters))
        .contains(
            column + " " + values.stream().map(String::valueOf).collect(Collectors.joining(" ")));
  }

  /** The names are links on the page only (S-30). */
  @Test
  void plainTextOnPaper() throws Exception {
    String mohammad = String.valueOf(design());
    for (String report : List.of("customers", "invoices", "collection", "ageing", DETAILS)) {
      assertThat(PdfText.linkCount(pdf(report, "customerId", mohammad))).as(report).isZero();
    }
  }

  /** The old debts are in the sums of the page, but they are not invoices (BR-25). */
  @Test
  void theOldDebts() throws Exception {
    long customer = customer("محمد العلي");
    oldDebt(invoice(9001, customer, "2026-12-01", "30"));
    long sale = invoice(9002, customer, "2026-12-02", "20");
    item(sale, "شاحن", 1, "20", "20");
    pay(8001, sale, "2026-12-03", "5", "OTHER");
    assertThat(PdfText.of(pdf("invoices")))
        .contains("عدد الفواتير 1 ديون قديمة 1 المجموع (د.أ) 50.000", "9002 9001 دين قديم");
    assertThat(PdfText.of(pdf("collection"))).contains("أخرى 5.000");
    assertThat(PdfText.of(pdf(DETAILS, "customerId", String.valueOf(customer))))
        .contains("دين قديم 9001", "دين قديم من الدفتر، بلا سلع.", "لا توجد دفعات على هذا الدين.");
  }

  // ---- who may open it

  /** TC-38: the link alone opens nothing that the page would not. */
  @Test
  void theSamePermissionsAsThePage() throws Exception {
    String mohammad = String.valueOf(design());
    List<String> sections = List.of("CUSTOMERS:view", "INVOICES:view", "PAYMENTS:view");
    int allowed = 0;
    for (int set = 0; set < 1 << sections.size(); set++) {
      List<String> permissions = new ArrayList<>(List.of("REPORTS:view"));
      for (int i = 0; i < sections.size(); i++) {
        if ((set >> i & 1) == 1) {
          permissions.add(sections.get(i));
        }
      }
      CurrentUser reader = user(Role.CUSTOM, permissions.toArray(String[]::new));
      for (String report : List.of("customers", "invoices", "collection", "ageing", DETAILS)) {
        for (String[] filters : new String[][] {{}, {"customerId", mohammad}}) {
          if (report.equals(DETAILS) && filters.length == 0) {
            continue;
          }
          int page = statusOf(open(reader, report, filters));
          assertThat(statusOf(open(reader, report + ".pdf", filters)))
              .as(report + " " + permissions)
              .isEqualTo(page);
          allowed += page == 200 ? 1 : 0;
        }
      }
    }
    // customers 4+4, invoices 4+2, collection 4+2, ageing 4+4, details 2
    assertThat(allowed).isEqualTo(30);
    CurrentUser noReports = user(Role.CUSTOM, sections.toArray(String[]::new));
    open(noReports, "customers.pdf").andExpect(status().isForbidden());
    mvc.perform(get("/api/reports/customers.pdf")).andExpect(status().isUnauthorized());
  }

  @Test
  void thePaymentsAreHidden() throws Exception {
    long mohammad = design();
    CurrentUser reader = user(Role.CUSTOM, "REPORTS:view", "CUSTOMERS:view", "INVOICES:view");
    byte[] pdf = bytes(open(reader, DETAILS + ".pdf", "customerId", String.valueOf(mohammad)));
    assertThat(PdfText.of(pdf))
        .contains("فاتورة 9042", "شاحن سريع")
        .doesNotContain("الدفعة", "R-", "نقدًا", "كليك", "دفعات", "25/12/2026 50");
  }

  // ---- the shop

  @Test
  void theShopFromTheSettings() throws Exception {
    design();
    shop("محل الاختبار", "0790000100", "عمّان، جبل الحسين، قرب الدوار");
    assertThat(PdfText.pages(pdf("ageing")).getFirst())
        .startsWith("محل الاختبار", "هاتف المحل: 0790000100")
        .contains("العنوان: عمّان، جبل الحسين، قرب الدوار");
  }

  @Test
  void aShopWithoutPhoneAndAddress() throws Exception {
    design();
    for (String nothing : new String[] {null, "", "  "}) {
      shop("محل الاختبار", nothing, nothing);
      assertThat(PdfText.of(pdf("ageing")))
          .startsWith("محل الاختبار حتى تاريخ 25/12/2026 تقرير أعمار الديون")
          .doesNotContain("هاتف المحل", "العنوان", "null");
    }
  }

  // ---- long reports

  /** TC-34 */
  @Test
  void twoHundredLines() throws Exception {
    long customer = customer("محمد العلي");
    for (int i = 1; i <= 200; i++) {
      invoice(9000 + i, customer, "2026-12-01", "1.5");
    }
    byte[] pdf = keep("200-lines", pdf("invoices"));
    List<List<String>> pages = PdfText.pages(pdf);
    assertThat(pages).hasSizeGreaterThan(5);
    List<String> numbers = new ArrayList<>();
    for (int i = 0; i < pages.size(); i++) {
      List<String> page = pages.get(i);
      assertThat(page).contains("الفاتورة", "التاريخ", "الزبون", "الخصم", "المدفوع");
      assertThat(String.join(" ", page)).contains("صفحة " + (i + 1) + " من " + pages.size());
      List<String> invoices = page.stream().filter(line -> line.matches("9\\d{3}")).toList();
      // The other cells of the same rows are on the same page
      assertThat(page.stream().filter("01/12/2026"::equals)).hasSameSizeAs(invoices);
      assertThat(page.stream().filter("محمد العلي"::equals)).hasSameSizeAs(invoices);
      numbers.addAll(invoices);
    }
    assertThat(numbers)
        .containsExactlyElementsOf(
            IntStream.iterate(9200, i -> i - 1).limit(200).mapToObj(String::valueOf).toList());
    assertThat(pages.getLast()).contains("300.000");
  }

  /**
   * The page shows 20 invoices at a time. The file has all of the period, whatever page is open.
   */
  @Test
  void theDetailsHaveEveryInvoice() throws Exception {
    long customer = customer("محمد العلي");
    for (int i = 1; i <= 45; i++) {
      String day = i <= 5 ? "2026-11-30" : "2026-12-01";
      long sale = invoice(9000 + i, customer, day, "10");
      item(sale, "سلعة رقم " + i, 1, "10", "10");
      pay(8000 + i, sale, "2026-12-02", "1", "CASH");
    }
    String id = String.valueOf(customer);
    assertThat(JsonPath.<List<Object>>read(body(open(OWNER, DETAILS, "customerId", id)), "$.items"))
        .hasSize(20);

    byte[] all = keep("45-invoices", pdf(DETAILS, "customerId", id, "page", "1", "size", "20"));
    assertThat(PdfText.of(all)).contains("عدد الفواتير 45 المجموع (د.أ) 450.000");
    assertThat(found("فاتورة (9\\d{3})(?! \\(تابع\\))", all)).isEqualTo(downTo(9001, 9045));
    assertThat(found("R-(8\\d{3})", all)).isEqualTo(downTo(8001, 8045));
    assertThat(found("سلعة رقم (\\d+)", all)).isEqualTo(downTo(1, 45));

    byte[] month = pdf(DETAILS, "customerId", id, "period", "MONTH");
    assertThat(found("R-(8\\d{3})", month)).isEqualTo(downTo(8006, 8045));
  }

  private static List<String> found(String pattern, byte[] pdf) throws Exception {
    return Pattern.compile(pattern)
        .matcher(PdfText.of(pdf))
        .results()
        .map(result -> result.group(1))
        .toList();
  }

  /** The newest invoice is the first. */
  private static List<String> downTo(int last, int first) {
    return IntStream.iterate(first, i -> i >= last, i -> i - 1).mapToObj(String::valueOf).toList();
  }

  /** Each page says whose lines these are, and has the header again. */
  @Test
  void anInvoiceLongerThanAPage() throws Exception {
    long customer = customer("محمد العلي");
    long sale = invoice(9001, customer, "2026-12-01", "80");
    for (int i = 1; i <= 80; i++) {
      item(sale, "سلعة رقم " + i, 1, "1", "1");
    }
    pay(8001, sale, "2026-12-02", "3", "CASH");
    byte[] pdf = keep("long-invoice", pdf(DETAILS, "customerId", String.valueOf(customer)));
    List<List<String>> pages = PdfText.pages(pdf);
    assertThat(pages).hasSize(3);
    for (List<String> page : pages) {
      assertThat(page).contains("السلعة", "الكمية");
      assertThat(String.join(" ", page)).contains("فاتورة 9001");
    }
    assertThat(String.join(" ", pages.get(0))).doesNotContain("(تابع)");
    assertThat(String.join(" ", pages.get(1))).contains("فاتورة 9001 (تابع)");
    assertThat(pages.stream().flatMap(List::stream).filter(line -> line.startsWith("سلعة رقم")))
        .hasSize(80)
        .doesNotHaveDuplicates();
    assertThat(pages.getLast()).contains("R-8001");
  }

  @Test
  void tooLong() throws Exception {
    long customer = customer("محمد العلي");
    jdbc.update(
        """
        INSERT INTO invoices
          (request_key, customer_id, type, invoice_date, total_amount, created_by)
        SELECT gen_random_uuid(), ?, 'SALE', '2026-12-01', 1, ? FROM generate_series(1, ?)
        """,
        customer,
        seller,
        ReportPdfService.MAX_ROWS + 1);
    refused(open(OWNER, "invoices.pdf"), "REPORT_TOO_LONG")
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "في هذا التقرير 5001 سطر، والملف الواحد يتسع لـ 5000."
                        + " اختر فترة أقصر أو أضف فلترًا."));
    // The next one still has its turn
    pdf("ageing");
  }

  /** The items and the payments count too, because each is a line on the paper. */
  @Test
  void tooManyItems() throws Exception {
    long customer = customer("محمد العلي");
    long sale = invoice(9001, customer, "2026-12-01", "5001");
    jdbc.update(
        """
        INSERT INTO invoice_items
          (invoice_id, product_id, description, quantity, unit_price, list_price, line_total)
        SELECT ?, (SELECT min(id) FROM products), 'سلعة', 1, 1, 1, 1 FROM generate_series(1, ?)
        """,
        sale,
        ReportPdfService.MAX_ROWS + 1);
    refused(
        open(OWNER, DETAILS + ".pdf", "customerId", String.valueOf(customer)), "REPORT_TOO_LONG");
  }

  /** docs/02-requirements/reports.md: no empty file. */
  @Test
  void empty() throws Exception {
    long customer = customer("محمد العلي");
    for (String report : List.of("customers", "invoices", "collection", "ageing", DETAILS)) {
      refused(
          open(OWNER, report + ".pdf", "customerId", String.valueOf(customer), "amount", "99999"),
          "REPORT_EMPTY");
    }
  }

  @Test
  void aWrongFilter() throws Exception {
    refused(open(OWNER, DETAILS + ".pdf"), "VALIDATION_FAILED");
    refused(open(OWNER, "customers.pdf", "count", "x"), "VALIDATION_FAILED");
  }

  // ---- names

  @Test
  void unusualNames() throws Exception {
    String tashkeel = "مُحَمَّدٌ العَلِيُّ";
    String latin = "Ahmad Saleh Company";
    String longName = "عبد الرحمن محمد مصطفى " + "الحسيني ".repeat(9).strip();
    String oneWord = "م".repeat(100);
    for (String name : List.of(tashkeel, latin, longName, oneWord, "زبون <b>")) {
      long customer = customer(name);
      long sale = invoice(9000 + phones, customer, "2026-12-0" + phones, "10");
      item(sale, name, 1, "10", "10");
    }
    String list = PdfText.of(keep("names", pdf("invoices")));
    assertThat(list).contains(tashkeel, "Ahmad Saleh", "زبون");
    // Both break into lines, and the second inside the word
    assertThat(list).contains("عبد الرحمن محمد");
    assertThat(list.split("الحسيني", -1)).hasSize(10);
    assertThat(list.chars().filter(letter -> letter == 'م').count()).isGreaterThan(100);
  }

  /** They would turn the line around, or hide a part of it. */
  @Test
  void controlLettersInNames() throws Exception {
    long customer = customer("محمد\u202Eالعلي\u2066 \u200F\u0007X\u2069\u2069\u202C");
    invoice(9001, customer, "2026-12-01", "10");
    for (byte[] pdf :
        List.of(
            pdf("customers"),
            pdf("invoices"),
            pdf("ageing"),
            pdf(DETAILS, "customerId", String.valueOf(customer)))) {
      assertThat(PdfText.of(pdf)).doesNotContainPattern("[\\p{Cc}\\p{Cf}]").contains("10.000");
    }
  }

  /** The fonts have no such letters. The rest of the report has to come all the same. */
  @Test
  void lettersThatNoFontHas() throws Exception {
    long customer = customer("محمد 😀 王");
    invoice(9001, customer, "2026-12-01", "10");
    assertThat(PdfText.of(keep("missing-letters", pdf("customers")))).contains("محمد", "10.000");
    assertThat(PdfText.of(pdf(DETAILS, "customerId", String.valueOf(customer))))
        .contains("محمد", "فاتورة 9001");
  }

  // ---- the answer

  @Test
  void theFileHasAClearName() throws Exception {
    long customer = customer("محمد/العلي: \"الابن\"\r\nX-Evil: 1");
    invoice(9001, customer, "2026-12-01", "10");
    open(OWNER, "customers.pdf")
        .andExpect(header().string("Content-Type", "application/pdf"))
        .andExpect(header().string("Cache-Control", containsString("no-store")))
        .andExpect(fileName("تقرير-الزبائن-2026-12-25.pdf"));
    open(OWNER, DETAILS + ".pdf", "customerId", String.valueOf(customer))
        .andExpect(header().doesNotExist("X-Evil"))
        .andExpect(fileName("تفاصيل-محمد-العلي-الابن-X-Evil-1-2026-12-25.pdf"));
  }

  private static ResultMatcher fileName(String name) {
    return result ->
        assertThat(
                ContentDisposition.parse(result.getResponse().getHeader("Content-Disposition"))
                    .getFilename())
            .isEqualTo(name);
  }

  // ---- helpers

  /** The customers and the invoices of design/pdf/report-samples.pdf. */
  private long design() {
    long khaled = customer("خالد النمر");
    long mohammad = customer("محمد العلي");
    jdbc.update("UPDATE customers SET address = 'جبل الحسين' WHERE id = ?", mohammad);
    long sara = customer("سارة حداد");
    long rana = customer("رنا عودة");
    long layth = customer("ليث قاسم");
    invoice(9035, rana, "2026-11-12", "70");
    long i1036 = invoice(9036, mohammad, "2026-11-15", "90");
    long i1040 = invoice(9040, sara, "2026-11-27", "115.5");
    long i1041 = invoice(9041, layth, "2026-11-28", "62.25");
    long i1018 = invoice(9018, mohammad, "2026-10-10", "35");
    long i1019 = invoice(9019, khaled, "2026-10-11", "360");
    long i1042 = invoice(9042, mohammad, "2026-12-01", "260");
    item(i1042, "Tecno Camon 40 Pro 5G", 1, "235", "235");
    item(i1042, "شاحن سريع", 1, "25", "25");
    item(i1036, "شاحن سريع", 2, "23", "25");
    item(i1036, "سماعات سلكية", 2, "12", "12");
    item(i1036, "لاصقة حماية للشاشة", 4, "5", "5");
    item(i1018, "سماعات سلكية", 1, "12", "12");
    item(i1018, "شاحن سريع", 1, "23", "23");
    pay(8055, i1019, "2026-11-02", "40", "CASH");
    pay(8010, i1018, "2026-11-05", "15", "CLIQ");
    pay(8038, i1018, "2026-11-20", "20", "CASH");
    pay(8061, i1042, "2026-12-01", "150", "CASH");
    pay(8079, i1041, "2026-12-10", "20", "CLIQ");
    pay(8088, i1040, "2026-12-18", "30", "CASH");
    pay(8094, i1036, "2026-12-25", "50", "CASH");
    return mohammad;
  }

  private byte[] pdf(String type, String... parameters) throws Exception {
    return bytes(open(OWNER, type + ".pdf", parameters));
  }

  private static byte[] bytes(ResultActions answer) throws Exception {
    return answer.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
  }

  private static String body(ResultActions answer) throws Exception {
    return new String(bytes(answer), StandardCharsets.UTF_8);
  }

  private static int statusOf(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private static ResultActions refused(ResultActions answer, String code) throws Exception {
    return answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value(code));
  }

  private void shop(String name, String phone, String address) {
    jdbc.update(
        "UPDATE settings SET shop_name = ?, shop_phone = ?, shop_address = ?",
        name,
        phone,
        address);
  }

  private void oldDebt(long invoice) {
    jdbc.update("UPDATE invoices SET type = 'OPENING_BALANCE' WHERE id = ?", invoice);
  }

  private ResultActions open(CurrentUser reader, String report, String... parameters)
      throws Exception {
    MockHttpServletRequestBuilder request =
        get("/api/reports/" + report)
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(reader, null, List.of())));
    for (int i = 0; i < parameters.length; i += 2) {
      request.param(parameters[i], parameters[i + 1]);
    }
    return mvc.perform(request);
  }

  private static CurrentUser user(Role role, String... permissions) {
    return new CurrentUser(1L, "reader", "صاحب المحل", role, false, List.of(permissions));
  }

  private long customer(String name) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, ?) RETURNING id",
        Long.class,
        name,
        "079000%04d".formatted(++phones));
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

  private long pay(int receipt, long invoice, String day, String amount, String method) {
    return jdbc.queryForObject(
        """
        WITH p AS (
          INSERT INTO payments
            (request_key, receipt_no, customer_id, amount, method, paid_at, created_by)
          SELECT gen_random_uuid(), ?, customer_id, ?::numeric, ?, ?::date, ?
          FROM invoices WHERE id = ?
          RETURNING id, amount)
        INSERT INTO payment_allocations (payment_id, invoice_id, amount)
        SELECT id, ?, amount FROM p RETURNING payment_id
        """,
        Long.class,
        receipt,
        amount,
        method,
        day,
        seller,
        invoice,
        invoice);
  }
}
