package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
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
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.products.ProductRepository;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

/** Selling on credit (FR-04, UC-04) on a real PostgreSQL. AccessIT tries the permission. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InvoiceIT {

  /** 11:00 in Amman. */
  private static final Instant NOW = Instant.parse("2026-12-26T08:00:00Z");

  private static final MovableClock CLOCK = new MovableClock(NOW);

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private CustomerRepository customers;
  @Autowired private ProductRepository products;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser actor;
  private CurrentUser other;
  private long lastProduct;
  private long customer;
  private long phone;
  private long card;

  static Clock clock() {
    return CLOCK;
  }

  @BeforeEach
  void aCustomerAndTwoProducts() {
    CLOCK.now = NOW;
    actor = insertUser("سارة");
    other = insertUser("خالد");
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
    customer = insertCustomer("سارة حداد");
    phone = insertProduct("هاتف تجربة", "250");
    card = insertProduct("بطاقة تجربة", "5");
  }

  @AfterEach
  void onlyTheSeedStays() {
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
    jdbc.update("DELETE FROM products WHERE id > ?", lastProduct);
  }

  // ---- saving

  /**
   * TC-13: without a first payment all of it is a debt, and there is no payment. BR-18: the log has
   * both prices.
   */
  @Test
  void anInvoiceIsSavedWithItsItemsAndItsLog() throws Exception {
    createConfirmed(key(), "2027-01-25", item(phone, 1, "250.000"), seen(card, 2, "4.5", "5"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$").value(aMapWithSize(5)))
        .andExpect(jsonPath("$.id").value(only("id")))
        .andExpect(jsonPath("$.invoiceNo").value(only("invoice_no")))
        .andExpect(jsonPath("$.totalAmount").value("259.000"))
        .andExpect(jsonPath("$.debtAmount").value("259.000"))
        .andExpect(jsonPath("$.receiptNo").isEmpty());

    long id = only("id");
    assertThat(invoice(id))
        .isEqualTo(
            "SALE|%d|2026-12-26|2027-01-25|259.000|null|%d|null|null"
                .formatted(customer, actor.id()));
    assertThat(
            jdbc.queryForObject("SELECT created_at FROM invoices", java.sql.Timestamp.class)
                .toInstant())
        .isEqualTo(NOW);
    assertThat(items(id))
        .containsExactly(
            phone + "|هاتف تجربة|null|1|250.000|250.000|250.000",
            card + "|بطاقة تجربة|null|2|4.500|5.000|9.000");
    assertThat(
            jdbc.queryForObject(
                "SELECT paid || '|' || remaining FROM invoice_balances WHERE invoice_id = ?",
                String.class,
                id))
        .isEqualTo("0.000|259.000");
    assertThat(count("payments")).isZero();

    Map<String, Object> log =
        jdbc.queryForMap(
            """
            SELECT user_id, action, old_values, new_values = ?::jsonb AS as_expected,
              new_values::text AS found
            FROM audit_logs WHERE entity_type = 'INVOICE' AND entity_id = ?
            """,
            """
            {"invoiceNo": %d, "type": "SALE", "customerId": %d, "customerName": "سارة حداد",
             "invoiceDate": "2026-12-26", "dueDate": "2027-01-25", "totalAmount": "259.000",
             "items": [
               {"productId": %d, "description": "هاتف تجربة", "quantity": 1,
                "unitPrice": "250.000", "listPrice": "250.000", "lineTotal": "250.000"},
               {"productId": %d, "description": "بطاقة تجربة", "quantity": 2,
                "unitPrice": "4.500", "listPrice": "5.000", "lineTotal": "9.000"}]}
            """
                .formatted(only("invoice_no"), customer, phone, card),
            id);
    assertThat(log.get("as_expected")).as("" + log.get("found")).isEqualTo(true);
    assertThat(log.get("user_id")).isEqualTo(actor.id());
    assertThat(log.get("action")).isEqualTo("CREATE");
    assertThat(log.get("old_values")).isNull();
  }

  /** BR-02, TC-02 */
  @Test
  void aLaterChangeOfTheProductDoesNotReachTheInvoice() throws Exception {
    create(key(), null, item(phone, 1, "250")).andExpect(status().isCreated());
    List<String> before = items(only("id"));

    jdbc.update("UPDATE products SET name = 'آخر', default_price = 9 WHERE id = ?", phone);

    assertThat(items(only("id"))).isEqualTo(before);
  }

  @Test
  void aTotalFromTheClientIsIgnored() throws Exception {
    send("""
    {"requestKey": "%s", "customerId": %d, "total": "1.000", "totalAmount": "1.000",
     "items": [{"productId": %d, "quantity": 3, "unitPrice": "5", "lineTotal": "0.500",
       "listPrice": "1"}]}
    """
            .formatted(key(), customer, card))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.totalAmount").value("15.000"));
    assertThat(items(only("id"))).containsExactly(card + "|بطاقة تجربة|null|3|5.000|5.000|15.000");
  }

  /** The first three would be wrong with floating point or a rounded line. */
  @ParameterizedTest
  @CsvSource({
    "3, 0.001, 0.003",
    "7, 8.519, 59.633",
    "٣, ٠٫١, 0.300",
    "2147483647, 0.001, 2147483.647",
    "1, 999999999.999, 999999999.999",
    "333333333, 3, 999999999.000"
  })
  void theTotalIsExactUpToTheLimitsOfTheColumns(String quantity, String price, String total)
      throws Exception {
    createConfirmed(key(), null, seen(card, "\"" + quantity + "\"", price, "5"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.totalAmount").value(total));
    assertThat(jdbc.queryForObject("SELECT remaining::text FROM invoice_balances", String.class))
        .isEqualTo(total);
  }

  @Test
  void aTotalThatDoesNotFitIsRefused() throws Exception {
    String message = "مجموع الفاتورة أكبر من 999999999.999 د.أ. راجع الكميات والأسعار";
    refused(
        create(key(), null, item(card, 1, "999999999.999"), item(phone, 1, "0.001")),
        Map.of("items", message));
    refused(
        create(key(), null, item(card, Integer.MAX_VALUE, "999999999.999")),
        Map.of("items", message));
  }

  /** The same product twice, such as two prices for two pieces. */
  @Test
  void aProductMayHaveTwoLines() throws Exception {
    createConfirmed(key(), null, item(card, 1, "5"), seen(card, 1, "4", "5"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.totalAmount").value("9.000"));
  }

  // ---- refusals

  @Test
  void anInvoiceWithoutItemsIsRefused() throws Exception {
    Map<String, String> error = Map.of("items", "أضف سلعة واحدة على الأقل");
    refused(create(key(), null), error);
    refused(send("{\"requestKey\": \"%s\", \"customerId\": %d}".formatted(key(), customer)), error);
  }

  @Test
  void everyWrongValueIsReportedAtOnce() throws Exception {
    refused(
        send(
            """
            {"requestKey": "%s", "items": [
              {"productId": %d, "quantity": 1, "unitPrice": "5"},
              {"quantity": 1.5, "unitPrice": "1.0001"},
              {"productId": %d, "quantity": 0, "unitPrice": "0"}]}
            """
                .formatted(key(), card, card)),
        Map.of(
            "customerId", "اختر الزبون",
            "items[1].productId", "اختر السلعة",
            "items[1].quantity", "أدخل كمية صحيحة أكبر من صفر",
            "items[1].unitPrice", "أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى",
            "items[2].quantity", "أدخل كمية صحيحة أكبر من صفر",
            "items[2].unitPrice", "أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى"));
  }

  @Test
  void aRequestThatNoFormSendsIsMalformed() throws Exception {
    String items = "[" + item(card, 1, "5") + "]";
    for (String body :
        List.of(
            "{}",
            "{\"requestKey\": null, \"customerId\": %d, \"items\": %s}".formatted(customer, items),
            "{\"requestKey\": \"1\", \"customerId\": %d, \"items\": %s}".formatted(customer, items),
            "{\"requestKey\": \"%s\", \"customerId\": %d, \"items\": [null]}"
                .formatted(key(), customer),
            "{\"requestKey\": \"%s\", \"customerId\": %d, \"dueDate\": \"غدًا\", \"items\": %s}"
                .formatted(key(), customer, items))) {
      send(body)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
    assertThat(count("invoices")).isZero();
  }

  /** TC-20, BR-13 */
  @Test
  void aStoppedOrUnknownProductIsRefusedInItsLine() throws Exception {
    jdbc.update("UPDATE products SET is_active = false WHERE id = ?", phone);
    refused(
        create(key(), null, item(card, 1, "5"), item(phone, 1, "250"), item(-1, 1, "1")),
        Map.of(
            "items[1].productId", "هذه السلعة موقوفة. أزلها من الفاتورة",
            "items[2].productId", "السلعة غير موجودة. أزلها من الفاتورة"));
  }

  @Test
  void aStoppedOrUnknownCustomerIsRefused() throws Exception {
    jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", customer);
    refused(
        create(key(), "2026-12-25", item(card, 1, "5")),
        Map.of(
            "customerId", "هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا",
            "dueDate", "تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة"));
    refused(
        createFor(-1, key(), null, item(card, 1, "5")),
        Map.of("customerId", "الزبون غير موجود. اختر زبونًا آخر"));
  }

  /** The day changes in Amman three hours before it does in UTC. */
  @ParameterizedTest
  @CsvSource({
    "2026-12-26T20:59:59Z, 2026-12-26, 2026-12-25",
    "2026-12-26T21:00:00Z, 2026-12-27, 2026-12-26"
  })
  void todayIsTheDayInAmman(Instant now, String today, String yesterday) throws Exception {
    CLOCK.now = now;
    refused(
        create(key(), yesterday, item(card, 1, "5")),
        Map.of("dueDate", "تاريخ الاستحقاق لا يكون قبل تاريخ الفاتورة"));
    create(key(), today, item(card, 1, "5")).andExpect(status().isCreated());
    assertThat(jdbc.queryForObject("SELECT invoice_date::text FROM invoices", String.class))
        .isEqualTo(today);
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogNothingIsSavedAndTheKeyStaysFree() throws Exception {
    String key = key();
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (entity_type <> 'INVOICE') NOT VALID");
    try {
      assertThat(catchThrowable(() -> create(key, null, item(card, 1, "5")))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    assertThat(count("invoices")).isZero();
    assertThat(count("invoice_items")).isZero();

    create(key, null, item(card, 1, "5")).andExpect(status().isCreated());
  }

  // ---- the same key again

  /** TC-14, NFR-08 */
  @Test
  void theSameRequestAgainReturnsTheFirstInvoice() throws Exception {
    String key = key();
    String first = body(create(key, "2027-01-25", item(card, 2, "5"), item(phone, 1, "250")), 201);
    // The same amounts, typed in another way
    String again =
        body(create(key, "2027-01-25", item(card, "\"٢\"", "5.000"), item(phone, 1, "٢٥٠")), 200);

    assertThat(again).isEqualTo(first);
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(count("invoice_items")).isEqualTo(2);
    assertThat(logs()).isEqualTo(1);
  }

  /** The answer was lost, and the user tries again after midnight. */
  @Test
  void whatWasSavedIsReturnedEvenIfItCouldNotBeSavedNow() throws Exception {
    String key = key();
    String first = body(create(key, "2026-12-26", item(card, 2, "5")), 201);

    CLOCK.now = NOW.plus(Duration.ofDays(1));
    jdbc.update(
        "UPDATE products SET is_active = false, name = 'آخر', default_price = 9 WHERE id = ?",
        card);
    jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", customer);
    jdbc.update(
        "UPDATE invoices SET voided_at = now(), voided_by = ?, void_reason = 'خطأ'", actor.id());

    assertThat(body(create(key, "2026-12-26", item(card, 2, "5")), 200)).isEqualTo(first);
    assertThat(count("invoices")).isEqualTo(1);
  }

  @Test
  void theSameKeyWithOtherContentIsRefused() throws Exception {
    String key = key();
    String two = item(card, 2, "5");
    String one = item(phone, 1, "250");
    create(key, "2027-01-25", two, one).andExpect(status().isCreated());
    long second = insertCustomer("محمد العلي");

    keyUsed(create(key, "2027-01-25", item(card, 3, "5"), one));
    keyUsed(create(key, "2027-01-25", item(card, 2, "4.999"), one));
    keyUsed(create(key, "2027-01-25", item(phone, 2, "5"), one));
    keyUsed(create(key, "2027-01-25", two));
    keyUsed(create(key, "2027-01-25", two, one, one));
    keyUsed(create(key, "2027-01-26", two, one));
    keyUsed(create(key, null, two, one));
    keyUsed(createFor(second, key, "2027-01-25", two, one));
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(logs()).isEqualTo(1);
  }

  @Test
  void theKeyOfAnotherUserIsRefused() throws Exception {
    String key = key();
    create(key, null, item(card, 1, "5")).andExpect(status().isCreated());
    actor = other;
    keyUsed(create(key, null, item(card, 1, "5")));
    assertThat(count("invoices")).isEqualTo(1);
  }

  // ---- a price other than the price of the product (BR-18)

  /** TC-26, and the same for a higher price. */
  @ParameterizedTest
  @CsvSource({"240", "249.999", "250.001", "260"})
  void anotherPriceIsSavedOnlyAfterAConfirmation(String price) throws Exception {
    String key = key();
    priceDiffers(
        create(key, null, item(phone, 1, price), item(card, 1, "5")),
        Map.of(phone, "250.000", card, "5.000"));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE user_id = ?", Long.class, actor.id()))
        .isZero();

    createConfirmed(key, null, seen(phone, 1, price, "250"), item(card, 1, "5"))
        .andExpect(status().isCreated());
    assertThat(
            jdbc.queryForObject(
                """
                SELECT (new_values #>> '{items,0,unitPrice}')::numeric = ?::numeric
                  AND new_values #>> '{items,0,listPrice}' = '250.000'
                FROM audit_logs WHERE entity_type = 'INVOICE' AND entity_id = ?
                """,
                Boolean.class,
                price,
                only("id")))
        .isTrue();
  }

  /** Written in another way it is still the same price. */
  @ParameterizedTest
  @CsvSource({"250", "250.0", "٢٥٠٫٠٠٠"})
  void thePriceOfTheProductNeedsNoConfirmation(String price) throws Exception {
    create(key(), null, item(phone, 1, price)).andExpect(status().isCreated());
  }

  /** A yes without the price that was shown, or for another one, is not a yes to this price. */
  @Test
  void aConfirmationCoversOnlyThePriceThatWasShown() throws Exception {
    Map<Long, String> now = Map.of(card, "5.000");
    priceDiffers(createConfirmed(key(), null, item(card, 1, "4")), now);
    for (String other : List.of("4", "4.999", "", "x", "-5")) {
      priceDiffers(createConfirmed(key(), null, seen(card, 1, "4", other)), now);
    }
    // The price was shown, but nobody said yes
    priceDiffers(create(key(), null, seen(card, 1, "4", "5")), now);
    // One yes is not enough for both lines
    priceDiffers(
        createConfirmed(key(), null, seen(card, 1, "4", "5"), seen(phone, 1, "240", "249")),
        Map.of(card, "5.000", phone, "250.000"));
    createConfirmed(key(), null, seen(card, 1, "4", "٥")).andExpect(status().isCreated());
  }

  /** The form was open with the price 5, and nobody touched it. */
  @Test
  void aPriceThatChangedWhileTheFormWasOpenIsAsked() throws Exception {
    reprice(card, "6");
    priceDiffers(create(key(), null, seen(card, 1, "5", "5")), Map.of(card, "6.000"));
  }

  /** The user confirmed 4 instead of 5, and the price became 4 itself: nothing differs. */
  @Test
  void aPriceThatBecameThePriceOfTheProductIsSaved() throws Exception {
    reprice(card, "4");
    createConfirmed(key(), null, seen(card, 1, "4", "5")).andExpect(status().isCreated());
    assertThat(items(only("id"))).containsExactly(card + "|بطاقة تجربة|null|1|4.000|4.000|4.000");
  }

  /** The answer was lost, and the product has another price by now. */
  @Test
  void aSavedInvoiceIsReturnedWithoutAskingAgain() throws Exception {
    String key = key();
    String first = body(createConfirmed(key, null, seen(card, 1, "4", "5")), 201);
    reprice(card, "6");
    assertThat(body(createConfirmed(key, null, seen(card, 1, "4", "5")), 200)).isEqualTo(first);
    assertThat(body(create(key, null, item(card, 1, "4")), 200)).isEqualTo(first);
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(logs()).isEqualTo(1);
  }

  /** What must be corrected comes first: a question before it would be asked for nothing. */
  @Test
  void aStoppedProductIsRefusedBeforeTheQuestion() throws Exception {
    jdbc.update("UPDATE products SET is_active = false WHERE id = ?", card);
    refused(
        create(key(), null, item(card, 1, "4")),
        Map.of("items[0].productId", "هذه السلعة موقوفة. أزلها من الفاتورة"));
  }

  /** TC-30, BR-20: sold with a confirmed discount, then read as the invoice page does. */
  @Test
  void theDiscountStaysAfterThePriceOfTheProductChanges() throws Exception {
    createConfirmed(key(), null, seen(card, 2, "3", "5")).andExpect(status().isCreated());
    for (String later : List.of("2", "3", "9")) {
      reprice(card, later);
      perform(get("/api/invoices/{id}", only("id")))
          .andExpect(jsonPath("$.discountTotal").value("4.000"))
          .andExpect(jsonPath("$.items[0].listPrice").value("5.000"))
          .andExpect(jsonPath("$.items[0].discount").value("2.000"));
    }
  }

  @Test
  void anUnknownWarningIsMalformed() throws Exception {
    send("""
    {"requestKey": "%s", "customerId": %d, "confirmed": ["ALL"], "items": [%s]}
    """
            .formatted(key(), customer, item(card, 1, "5")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
  }

  // ---- at the same moment

  @Test
  void theSameRequestManyTimesAtOnceSavesOneInvoice() throws Exception {
    String key = key();
    Callable<String> request =
        () -> {
          var response =
              create(key, null, item(card, 1, "5"), item(phone, 1, "250"))
                  .andReturn()
                  .getResponse();
          return response.getStatus() + response.getContentAsString();
        };
    List<String> answers =
        together(
            () -> customers.findByIdForUpdate(customer),
            List.of(request, request, request, request, request));

    assertThat(answers.stream().map(answer -> answer.substring(0, 3)))
        .containsExactlyInAnyOrder("201", "200", "200", "200", "200");
    assertThat(answers.stream().map(answer -> answer.substring(3)).distinct()).hasSize(1);
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(count("invoice_items")).isEqualTo(2);
    assertThat(logs()).isEqualTo(1);
  }

  /** Two customers, so the lock of the customer does not put them in a row. */
  @Test
  void oneKeyForTwoCustomersAtOnceSavesOneInvoice() throws Exception {
    String key = key();
    long second = insertCustomer("محمد العلي");
    List<Integer> answers =
        together(
            // Both have the customer and wait for the product or for the key
            () -> jdbc.update("UPDATE products SET brand = 'x' WHERE id = ?", card),
            List.of(
                () -> code(createFor(customer, key, null, item(card, 1, "5"))),
                () -> code(createFor(second, key, null, item(card, 1, "5")))));
    assertThat(answers).containsExactlyInAnyOrder(201, 409);
    assertThat(count("invoices")).isEqualTo(1);
  }

  @Test
  void aCustomerStoppedWhileTheInvoiceWaitsIsRefused() throws Exception {
    List<Integer> answers =
        together(
            () -> {
              customers.findByIdForUpdate(customer);
              jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", customer);
            },
            List.of(() -> code(create(key(), null, item(card, 1, "5")))));
    assertThat(answers).containsExactly(422);
    assertThat(count("invoices")).isZero();
  }

  /** BR-09: whichever comes first, nobody ends up stopped with a debt. */
  @Test
  void anInvoiceAndAStopOfTheCustomerAtOnceNeverBothSucceed() throws Exception {
    for (int i = 0; i < 10; i++) {
      long next = insertCustomer("زبون " + i);
      List<Integer> answers =
          together(
              () -> customers.findByIdForUpdate(next),
              List.of(
                  () -> code(createFor(next, key(), null, item(card, 1, "5"))),
                  () -> code(stopCustomer(next))));
      assertThat(answers).isIn(List.of(201, 422), List.of(422, 204));
    }
  }

  @Test
  void aProductStoppedWhileTheInvoiceWaitsIsRefused() throws Exception {
    List<Integer> answers =
        together(
            () -> jdbc.update("UPDATE products SET is_active = false WHERE id = ?", card),
            List.of(() -> code(create(key(), null, item(card, 1, "5")))));
    assertThat(answers).containsExactly(422);
    assertThat(count("invoices")).isZero();
  }

  /** The user confirmed 4 instead of 5, and at that moment the price becomes 6. */
  @Test
  void aProductRepricedWhileTheInvoiceWaitsIsAskedAgain() throws Exception {
    String key = key();
    List<ResultActions> answers =
        together(
            () -> reprice(card, "6"),
            List.of(() -> createConfirmed(key, null, seen(card, 1, "4", "5"))));
    priceDiffers(answers.getFirst(), Map.of(card, "6.000"));

    createConfirmed(key, null, seen(card, 1, "4", "6")).andExpect(status().isCreated());
    assertThat(items(only("id"))).containsExactly(card + "|بطاقة تجربة|null|1|4.000|6.000|4.000");
  }

  /** The other order: the change waits for the sale, and another sale does not. */
  @Test
  void aSaleStopsTheChangesOfItsProductsButNotOtherSales() throws Exception {
    long second = insertCustomer("محمد العلي");
    List<Integer> answers =
        together(
            () -> {
              products.findAllByIdForShare(List.of(card));
              // On another connection, while this transaction is still open
              try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
                Future<Integer> sale =
                    thread.submit(() -> code(createFor(second, key(), null, item(card, 1, "5"))));
                assertThat(sale.get(20, TimeUnit.SECONDS)).isEqualTo(201);
              } catch (Exception e) {
                throw new IllegalStateException(e);
              }
            },
            List.of(() -> code(changeProductStatus(card, false))));
    assertThat(answers).containsExactly(204);
  }

  /** Every change at once, many times. A deadlock would answer with a 500. */
  @Test
  void salesAndChangesNeverBlockEachOther() throws Exception {
    long second = insertCustomer("محمد العلي");
    List<Callable<Integer>> work = new ArrayList<>();
    for (int i = 0; i < 25; i++) {
      boolean active = i % 2 == 0;
      long buyer = active ? customer : second;
      long seller = active ? second : customer;
      String key = key();
      work.add(() -> code(createFor(buyer, key, null, item(card, 1, "5"), item(phone, 1, "250"))));
      work.add(() -> code(createFor(seller, key, null, item(phone, 1, "250"), item(card, 1, "5"))));
      work.add(
          () -> code(createFor(seller, key(), null, item(phone, 1, "250"), item(card, 1, "5"))));
      work.add(() -> code(changeProductStatus(active ? card : phone, !active)));
      work.add(() -> code(changeProductStatus(active ? card : phone, true)));
      work.add(() -> code(stopCustomer(buyer)));
    }
    List<Integer> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
      for (Future<Integer> answer : threads.invokeAll(work, 60, TimeUnit.SECONDS)) {
        answers.add(answer.get());
      }
    }
    assertThat(answers).allSatisfy(answer -> assertThat(answer).isIn(201, 204, 409, 422));
    assertThat(count("invoices")).isEqualTo(answers.stream().filter(code -> code == 201).count());
  }

  // ---- helpers

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private static String item(long product, int quantity, String price) {
    return item(product, "" + quantity, price);
  }

  /**
   * @param quantity JSON
   */
  private static String item(long product, String quantity, String price) {
    return "{\"productId\": %d, \"quantity\": %s, \"unitPrice\": \"%s\"}"
        .formatted(product, quantity, price);
  }

  /**
   * @param listPrice the original price that the page showed
   */
  private static String seen(long product, int quantity, String price, String listPrice) {
    return seen(product, "" + quantity, price, listPrice);
  }

  private static String seen(long product, String quantity, String price, String listPrice) {
    return "{\"productId\": %d, \"quantity\": %s, \"unitPrice\": \"%s\", \"listPrice\": \"%s\"}"
        .formatted(product, quantity, price, listPrice);
  }

  /** After the user accepted the difference of the prices. */
  private ResultActions createConfirmed(String key, String dueDate, String... items)
      throws Exception {
    return send(
        """
        {"requestKey": "%s", "customerId": %d, "dueDate": %s, "items": [%s],
         "confirmed": ["PRICE_DIFFERS"]}
        """
            .formatted(
                key,
                customer,
                dueDate == null ? null : "\"" + dueDate + "\"",
                String.join(",", items)));
  }

  private ResultActions create(String key, String dueDate, String... items) throws Exception {
    return createFor(customer, key, dueDate, items);
  }

  private ResultActions createFor(long customerId, String key, String dueDate, String... items)
      throws Exception {
    return send(
        "{\"requestKey\": \"%s\", \"customerId\": %d, \"dueDate\": %s, \"items\": [%s]}"
            .formatted(
                key,
                customerId,
                dueDate == null ? null : "\"" + dueDate + "\"",
                String.join(",", items)));
  }

  private ResultActions send(String body) throws Exception {
    return perform(post("/api/invoices").content(body));
  }

  private ResultActions stopCustomer(long id) throws Exception {
    return perform(post("/api/customers/{id}/status", id).content("{\"active\": false}"));
  }

  private ResultActions changeProductStatus(long id, boolean active) throws Exception {
    return perform(
        post("/api/products/{id}/status", id).content("{\"active\": %s}".formatted(active)));
  }

  private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(
        request
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of())))
            .contentType(MediaType.APPLICATION_JSON));
  }

  private void refused(ResultActions answer, Map<String, String> errors) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors", is(errors)));
    assertThat(count("invoices")).isZero();
  }

  private void reprice(long product, String price) {
    jdbc.update("UPDATE products SET default_price = ?::numeric WHERE id = ?", price, product);
  }

  /**
   * @param now the current price of every product in the invoice
   */
  private void priceDiffers(ResultActions answer, Map<Long, String> now) throws Exception {
    answer
        .andExpect(status().isConflict())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("CONFIRMATION_REQUIRED"))
        .andExpect(jsonPath("$.warning").value("PRICE_DIFFERS"))
        .andExpect(jsonPath("$.data.prices.length()").value(now.size()));
    for (Map.Entry<Long, String> price : now.entrySet()) {
      answer.andExpect(
          jsonPath("$.data.prices[?(@.productId == %d)].listPrice".formatted(price.getKey()))
              .value(price.getValue()));
    }
    assertThat(count("invoices")).isZero();
  }

  private void keyUsed(ResultActions answer) throws Exception {
    answer
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "حُفظت هذه الفاتورة سابقًا برقم %d وبمحتوى مختلف، ولم يُحفظ التعديل."
                        .formatted(only("invoice_no"))));
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private static String body(ResultActions answer, int status) throws Exception {
    return answer.andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
  }

  private CurrentUser insertUser(String name) {
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES (?, '-', ?, 'ADMIN', false) RETURNING id
            """,
            Long.class,
            UUID.randomUUID().toString().substring(0, 30),
            name);
    return new CurrentUser(id, "user", name, Role.ADMIN, false, List.of());
  }

  private long insertCustomer(String name) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, '0790000101') RETURNING id",
        Long.class,
        name);
  }

  private long insertProduct(String name, String price) {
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

  private long only(String column) {
    return jdbc.queryForObject("SELECT " + column + " FROM invoices", Long.class);
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  /** The logs of the invoices of this test: nobody can empty the table. */
  private long logs() {
    return jdbc.queryForObject(
        """
        SELECT count(*) FROM audit_logs
        WHERE entity_type = 'INVOICE' AND entity_id IN (SELECT id FROM invoices)
        """,
        Long.class);
  }

  private String invoice(long id) {
    return row(
        """
        SELECT type, customer_id, invoice_date, due_date, total_amount, notes, created_by,
          voided_at, replaces_id
        FROM invoices WHERE id = ?
        """,
        id);
  }

  private String row(String sql, long id) {
    return jdbc.queryForMap(sql, id).values().stream()
        .map(String::valueOf)
        .collect(Collectors.joining("|"));
  }

  private List<String> items(long invoice) {
    return jdbc
        .queryForList(
            """
            SELECT product_id, description, serial_no, quantity, unit_price, list_price, line_total
            FROM invoice_items WHERE invoice_id = ? ORDER BY id
            """,
            invoice)
        .stream()
        .map(row -> row.values().stream().map(String::valueOf).collect(Collectors.joining("|")))
        .toList();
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
