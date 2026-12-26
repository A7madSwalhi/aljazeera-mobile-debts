package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What the page of an invoice shows. The rows are written directly, because paying, voiding and
 * correcting have their own stories. AccessIT tries the permission of the endpoint.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InvoiceDetailsIT {

  private static final String SOLD_AT = "2026-12-01T09:00:00Z";

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser owner;
  private long lastProduct;
  private long customer;

  @BeforeEach
  void aCustomer() {
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES (?, '-', 'سارة', 'ADMIN', false) RETURNING id
            """,
            Long.class,
            UUID.randomUUID().toString().substring(0, 30));
    owner = new CurrentUser(id, "user", "سارة", Role.ADMIN, false, List.of());
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
    customer =
        jdbc.queryForObject(
            "INSERT INTO customers (full_name, phone) VALUES ('محمد العلي', '0790000101')"
                + " RETURNING id",
            Long.class);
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

  // ---- the four states

  @ParameterizedTest
  @CsvSource({
    "    ,       UNPAID,         0.000,  90.000",
    "0.001,      PARTIALLY_PAID, 0.001,  89.999",
    "89.999,     PARTIALLY_PAID, 89.999, 0.001",
    "90,         PAID,           90.000, 0.000"
  })
  void theStatusFollowsThePayments(String amount, String status, String paid, String remaining)
      throws Exception {
    long invoice = invoice("90");
    if (amount != null) {
      pay(invoice, amount, "2026-12-05");
    }
    read(invoice)
        .andExpect(jsonPath("$.status").value(status))
        .andExpect(jsonPath("$.totalAmount").value("90.000"))
        .andExpect(jsonPath("$.paid").value(paid))
        .andExpect(jsonPath("$.remaining").value(remaining))
        .andExpect(jsonPath("$.voided").isEmpty());
  }

  @Test
  void aVoidedPaymentDoesNotCountAndIsNotListed() throws Exception {
    long invoice = invoice("90");
    long wrong = pay(invoice, "90", "2026-12-05");
    read(invoice).andExpect(jsonPath("$.status").value("PAID"));

    voidRow("payments", wrong, "مبلغ خاطئ");
    pay(invoice, "20", "2026-12-06");

    read(invoice)
        .andExpect(jsonPath("$.status").value("PARTIALLY_PAID"))
        .andExpect(jsonPath("$.paid").value("20.000"))
        .andExpect(jsonPath("$.remaining").value("70.000"))
        .andExpect(jsonPath("$.payments", hasSize(1)))
        .andExpect(jsonPath("$.payments[0].remainingAfter").value("70.000"));
  }

  @Test
  void aVoidedInvoiceSaysWhoWhenAndWhy() throws Exception {
    long invoice = invoice("90");
    voidRow("payments", pay(invoice, "50", "2026-12-05"), "مبلغ خاطئ");
    voidRow("invoices", invoice, "سعر خاطئ");

    read(invoice)
        .andExpect(jsonPath("$.status").value("VOIDED"))
        .andExpect(jsonPath("$.totalAmount").value("90.000"))
        .andExpect(jsonPath("$.paid").isEmpty())
        .andExpect(jsonPath("$.remaining").isEmpty())
        .andExpect(jsonPath("$.payments", hasSize(0)))
        .andExpect(jsonPath("$.voided.at").value("2026-12-10T10:00:00Z"))
        .andExpect(jsonPath("$.voided.by").value("سارة"))
        .andExpect(jsonPath("$.voided.reason").value("سعر خاطئ"))
        .andExpect(jsonPath("$.voided.replacement").isEmpty());
  }

  @Test
  void aCorrectedInvoiceLeadsToItsReplacement() throws Exception {
    long wrong = invoice("90");
    voidRow("invoices", wrong, "سعر خاطئ");
    long right = invoice("80");
    jdbc.update("UPDATE invoices SET replaces_id = ? WHERE id = ?", wrong, right);
    Long number =
        jdbc.queryForObject("SELECT invoice_no FROM invoices WHERE id = ?", Long.class, right);

    read(wrong)
        .andExpect(jsonPath("$.voided.replacement.id").value(right))
        .andExpect(jsonPath("$.voided.replacement.invoiceNo").value(number))
        .andExpect(jsonPath("$.replaces").isEmpty());
    read(right)
        .andExpect(jsonPath("$.status").value("UNPAID"))
        .andExpect(jsonPath("$.voided").isEmpty())
        .andExpect(jsonPath("$.replaces.id").value(wrong))
        .andExpect(
            jsonPath("$.replaces.invoiceNo")
                .value(
                    jdbc.queryForObject(
                        "SELECT invoice_no FROM invoices WHERE id = ?", Long.class, wrong)));
  }

  // ---- the items

  /** BR-20 with the numbers of the design, and TC-02: the price of the product changes later. */
  @Test
  void theDiscountComesFromThePricesOfTheSale() throws Exception {
    long charger = product("شاحن سريع");
    long invoice = invoice("93");
    item(invoice, charger, "شاحن سريع", 2, "23", "25");
    item(invoice, charger, "سعر أعلى", 1, "24", "20");
    item(invoice, charger, "السعر نفسه", 1, "12", "12.000");
    // An invoice of a past date (S-22)
    item(invoice, charger, "دون سعر أصلي", 1, "11", null);
    jdbc.update("UPDATE products SET name = 'اسم آخر', default_price = 99 WHERE id = ?", charger);

    read(invoice)
        .andExpect(jsonPath("$.discountTotal").value("4.000"))
        .andExpect(
            jsonPath("$.items[*].description")
                .value(contains("شاحن سريع", "سعر أعلى", "السعر نفسه", "دون سعر أصلي")))
        .andExpect(jsonPath("$.items[0].productId").value(charger))
        .andExpect(jsonPath("$.items[0].quantity").value(2))
        .andExpect(jsonPath("$.items[0].unitPrice").value("23.000"))
        .andExpect(jsonPath("$.items[0].listPrice").value("25.000"))
        .andExpect(jsonPath("$.items[0].discount").value("2.000"))
        .andExpect(jsonPath("$.items[0].lineTotal").value("46.000"))
        .andExpect(jsonPath("$.items[1].discount").isEmpty())
        .andExpect(jsonPath("$.items[2].discount").isEmpty())
        .andExpect(jsonPath("$.items[3].listPrice").isEmpty())
        .andExpect(jsonPath("$.items[3].discount").isEmpty());
  }

  @Test
  void anInvoiceWithoutADiscountHasNoTotalOfIt() throws Exception {
    long invoice = invoice("12");
    item(invoice, product("سماعات سلكية"), "سماعات سلكية", 1, "12", "12");
    read(invoice)
        .andExpect(jsonPath("$.discountTotal").isEmpty())
        .andExpect(jsonPath("$.customerId").value(customer))
        .andExpect(jsonPath("$.customerName").value("محمد العلي"))
        .andExpect(jsonPath("$.invoiceDate").value("2026-12-01"))
        .andExpect(jsonPath("$.dueDate").value("2026-12-30"));
  }

  /** BR-25 */
  @Test
  void anOpeningBalanceHasNoItemsAndIsPaidLikeAnInvoice() throws Exception {
    long old = invoice("40.500");
    jdbc.update(
        "UPDATE invoices SET type = 'OPENING_BALANCE', notes = 'من الدفتر' WHERE id = ?", old);
    pay(old, "10", "2026-12-05");

    read(old)
        .andExpect(jsonPath("$.type").value("OPENING_BALANCE"))
        .andExpect(jsonPath("$.notes").value("من الدفتر"))
        .andExpect(jsonPath("$.items", hasSize(0)))
        .andExpect(jsonPath("$.discountTotal").isEmpty())
        .andExpect(jsonPath("$.status").value("PARTIALLY_PAID"))
        .andExpect(jsonPath("$.remaining").value("30.500"));
  }

  // ---- the payments

  @Test
  void thePaymentsAreOldestFirstWithWhatRemainedAfterEach() throws Exception {
    long invoice = invoice("100");
    long other = invoice("50");
    // Saved first, but of a later date. A part of it went to another invoice
    long late = pay(invoice, "20", "2026-12-20");
    allocate(late, other, "30");
    long early = pay(invoice, "15.250", "2026-12-05");
    long first = pay(invoice, "10", "2026-12-01");
    jdbc.update(
        "UPDATE payments SET created_at = ?::timestamptz, method = 'CLIQ' WHERE id = ?",
        SOLD_AT,
        first);

    read(invoice)
        .andExpect(
            jsonPath("$.payments[*].id").value(contains((int) first, (int) early, (int) late)))
        .andExpect(jsonPath("$.payments[*].amount").value(contains("10.000", "15.250", "20.000")))
        .andExpect(
            jsonPath("$.payments[*].remainingAfter").value(contains("90.000", "74.750", "54.750")))
        .andExpect(jsonPath("$.payments[*].first").value(contains(true, false, false)))
        .andExpect(jsonPath("$.payments[0].method").value("CLIQ"))
        .andExpect(jsonPath("$.payments[0].paidAt").value("2026-12-01"))
        .andExpect(jsonPath("$.payments[0].receiptNo").isNumber())
        .andExpect(jsonPath("$.remaining").value("54.750"));
  }

  /** Two on one day keep the order in which they were saved. */
  @Test
  void paymentsOfOneDayAreInTheOrderOfSaving() throws Exception {
    long invoice = invoice("100");
    long one = pay(invoice, "10", "2026-12-05");
    long two = pay(invoice, "20", "2026-12-05");
    read(invoice).andExpect(jsonPath("$.payments[*].id").value(contains((int) one, (int) two)));
  }

  /** Reads while payments arrive: the list always adds up to the sum beside it. */
  @Test
  void theListAndTheSumAreFromOneMoment() throws Exception {
    long invoice = invoice("300");
    try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
      Future<?> paying =
          thread.submit(() -> {
            for (int i = 0; i < 300; i++) {
              tx.executeWithoutResult(status -> pay(invoice, "1", "2026-12-05"));
            }
          });
      do {
        String json = read(invoice).andReturn().getResponse().getContentAsString();
        List<String> amounts = JsonPath.read(json, "$.payments[*].amount");
        BigDecimal sum =
            amounts.stream().map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).isEqualByComparingTo(JsonPath.<String>read(json, "$.paid"));
      } while (!paying.isDone());
      paying.get();
    }
    read(invoice).andExpect(jsonPath("$.status").value("PAID"));
  }

  // ---- who sees what

  @Test
  void theOtherSectionsStayClosedToWhoeverMayNotSeeThem() throws Exception {
    long invoice = invoice("50");
    item(invoice, product("شاحن"), "شاحن", 2, "25", "30");
    pay(invoice, "20", "2026-12-05");

    readAs(custom("INVOICES:view"), invoice)
        .andExpect(jsonPath("$.payments").isEmpty())
        .andExpect(jsonPath("$.voidedPayments").isEmpty())
        .andExpect(jsonPath("$.items[0].category").isEmpty())
        // Of the invoice itself
        .andExpect(jsonPath("$.customerName").value("محمد العلي"))
        .andExpect(jsonPath("$.paid").value("20.000"))
        .andExpect(jsonPath("$.items[0].discount").value("5.000"));
    readAs(custom("INVOICES:view", "PAYMENTS:view"), invoice)
        .andExpect(jsonPath("$.payments", hasSize(1)))
        .andExpect(jsonPath("$.items[0].category").isEmpty());
    readAs(custom("INVOICES:view", "PRODUCTS:view"), invoice)
        .andExpect(jsonPath("$.payments").isEmpty())
        .andExpect(jsonPath("$.voidedPayments").isEmpty())
        .andExpect(jsonPath("$.items[0].category").isString());
    readAs(new CurrentUser(1L, "v", "موظف", Role.VIEWER, false, List.of()), invoice)
        .andExpect(jsonPath("$.payments", hasSize(1)))
        .andExpect(jsonPath("$.items[0].category").isString());
  }

  @Test
  void anUnknownInvoiceIsNotFound() throws Exception {
    mvc.perform(get("/api/invoices/{id}", Long.MAX_VALUE).with(as(owner)))
        .andExpect(status().isNotFound())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("INVOICE_NOT_FOUND"))
        .andExpect(jsonPath("$.detail").value("الفاتورة غير موجودة."));
  }

  // ---- helpers

  private static CurrentUser custom(String... permissions) {
    return new CurrentUser(1L, "sara", "سارة", Role.CUSTOM, false, List.of(permissions));
  }

  private static RequestPostProcessor as(CurrentUser user) {
    return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
  }

  private ResultActions read(long invoice) throws Exception {
    return readAs(owner, invoice);
  }

  private ResultActions readAs(CurrentUser user, long invoice) throws Exception {
    return mvc.perform(get("/api/invoices/{id}", invoice).with(as(user)))
        .andExpect(status().isOk());
  }

  private long invoice(String total) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, due_date, total_amount,
          created_by, created_at)
        VALUES (gen_random_uuid(), ?, 'SALE', '2026-12-01', '2026-12-30', ?::numeric, ?,
          ?::timestamptz)
        RETURNING id
        """,
        Long.class,
        customer,
        total,
        owner.id(),
        SOLD_AT);
  }

  private long product(String name) {
    return jdbc.queryForObject(
        """
        INSERT INTO products (category_id, name, default_price)
        SELECT id, ? || ' تجربة', 25 FROM categories WHERE NOT is_card ORDER BY id LIMIT 1
        RETURNING id
        """,
        Long.class,
        name);
  }

  private void item(
      long invoice, long product, String name, int quantity, String price, String original) {
    jdbc.update(
        """
        INSERT INTO invoice_items (invoice_id, product_id, description, quantity, unit_price,
          list_price, line_total)
        VALUES (?, ?, ?, ?, ?::numeric, ?::numeric, ? * ?::numeric)
        """,
        invoice,
        product,
        name,
        quantity,
        price,
        original,
        quantity,
        price);
  }

  private long pay(long invoice, String amount, String date) {
    long payment =
        jdbc.queryForObject(
            """
            INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
            VALUES (gen_random_uuid(), ?, ?::numeric, 'CASH', ?::date, ?) RETURNING id
            """,
            Long.class,
            customer,
            amount,
            date,
            owner.id());
    allocate(payment, invoice, amount);
    return payment;
  }

  private void allocate(long payment, long invoice, String amount) {
    jdbc.update(
        "INSERT INTO payment_allocations (payment_id, invoice_id, amount) VALUES (?, ?, ?::numeric)",
        payment,
        invoice,
        amount);
  }

  private void voidRow(String table, long id, String reason) {
    jdbc.update(
        "UPDATE "
            + table
            + " SET voided_at = '2026-12-10T10:00:00Z', voided_by = ?, void_reason = ?"
            + " WHERE id = ?",
        owner.id(),
        reason,
        id);
  }
}
