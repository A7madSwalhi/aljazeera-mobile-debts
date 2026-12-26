package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.MovableClock;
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
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * The drafts of the invoices (FR-23, BR-26) on a real PostgreSQL. AccessIT tries the permission.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InvoiceDraftIT {

  private static final String DRAFTS = "/api/invoices/drafts";

  /** 11:00 in Amman. */
  private static final Instant NOW = Instant.parse("2026-12-26T08:00:00Z");

  private static final MovableClock CLOCK = new MovableClock(NOW);

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser owner;
  private CurrentUser sara;
  private CurrentUser khaled;
  private long lastProduct;
  private long customer;
  private long phone;
  private long card;

  static Clock clock() {
    return CLOCK;
  }

  @BeforeEach
  void threeUsersACustomerAndTwoProducts() {
    CLOCK.now = NOW;
    owner = insertUser("صاحب المحل", Role.ADMIN);
    sara = insertUser("سارة", Role.CUSTOM);
    khaled = insertUser("خالد", Role.CUSTOM);
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
    customer =
        jdbc.queryForObject(
            "INSERT INTO customers (full_name, phone) VALUES ('محمد العلي', '0790000101')"
                + " RETURNING id",
            Long.class);
    phone = insertProduct("هاتف تجربة", "250");
    card = insertProduct("بطاقة تجربة", "5");
  }

  @AfterEach
  void onlyTheSeedStays() {
    jdbc.update("DELETE FROM invoice_drafts");
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
    jdbc.update("DELETE FROM products WHERE id > ?", lastProduct);
  }

  // ---- saving a draft

  @Test
  void aDraftIsSavedWithItsLogAndFillsTheFormAgain() throws Exception {
    String key = key();
    long id =
        saved(
            as(
                sara,
                post(DRAFTS),
                """
                {"requestKey": "%s", "customerId": %d, "dueDate": "2027-01-25",
                 "firstPayment": {"amount": "٦٠", "method": "CLIQ"},
                 "items": [%s, %s]}
                """
                    .formatted(
                        key, customer, item(phone, "1", "240", "250"), item(card, "2", "5", "5"))));

    as(sara, get(DRAFTS + "/{id}", id))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    {"id": %d, "requestKey": "%s", "version": 1,
                     "createdBy": {"id": %d, "fullName": "سارة"},
                     "createdAt": "2026-12-26T08:00:00Z", "updatedAt": "2026-12-26T08:00:00Z",
                     "customer": {"id": %d, "fullName": "محمد العلي", "phone": "0790000101",
                       "active": true},
                     "invoiceDate": null, "dueDate": "2027-01-25",
                     "firstPayment": {"amount": "٦٠", "method": "CLIQ"},
                     "items": [
                       {"productId": %d, "name": "هاتف تجربة", "active": true, "quantity": "1",
                        "unitPrice": "240", "seenPrice": "250.000", "listPrice": "250.000"},
                       {"productId": %d, "name": "بطاقة تجربة", "active": true, "quantity": "2",
                        "unitPrice": "5", "seenPrice": "5.000", "listPrice": "5.000"}]}
                    """
                        .formatted(id, key, sara.id(), customer, phone, card),
                    org.springframework.test.json.JsonCompareMode.STRICT));

    assertThat(logs(id)).isEqualTo("CREATE:" + sara.id());
    assertThat(
            jdbc.queryForObject(
                """
                SELECT old_values IS NULL AND new_values = ?::jsonb FROM audit_logs
                WHERE entity_type = 'INVOICE_DRAFT' AND entity_id = ?
                """,
                Boolean.class,
                """
                {"customerId": %d, "customerName": "محمد العلي",
                 "dueDate": "2027-01-25", "firstPayment": {"amount": "٦٠", "method": "CLIQ"},
                 "items": [
                   {"productId": %d, "description": "هاتف تجربة", "quantity": "1",
                    "unitPrice": "240", "listPrice": "250.000"},
                   {"productId": %d, "description": "بطاقة تجربة", "quantity": "2",
                    "unitPrice": "5", "listPrice": "5.000"}]}
                """
                    .formatted(customer, phone, card),
                id))
        .isTrue();
  }

  /** What an invoice refuses, a draft keeps as it was typed. */
  @Test
  void anUnfinishedOrWrongInvoiceIsKeptAsTyped() throws Exception {
    long id = draft(sara, key(), null, item(card, "", "١٢.", "x"), item(phone, "0", "abc", ""));
    as(sara, get(DRAFTS + "/{id}", id))
        .andExpect(jsonPath("$.customer").isEmpty())
        .andExpect(jsonPath("$.items[*].quantity", contains("", "0")))
        .andExpect(jsonPath("$.items[*].unitPrice", contains("١٢.", "abc")))
        .andExpect(jsonPath("$.items[0].seenPrice").isEmpty());
    as(sara, get(DRAFTS))
        .andExpect(jsonPath("$.items[0].customerName").isEmpty())
        .andExpect(jsonPath("$.items[0].itemCount").value(2))
        .andExpect(jsonPath("$.items[0].total").isEmpty());

    // Only a customer is a draft too
    draft(sara, key(), customer);
  }

  @Test
  void aDraftHasASizeAndAShape() throws Exception {
    refused(
        send(sara, key(), null, null), Map.of("items", "اكتب شيئًا في الفاتورة قبل حفظها كمسودة"));
    refused(
        send(sara, key(), null, customer, item(card, "1", "1".repeat(31), "5")),
        Map.of("items[0].unitPrice", "النص أطول من 30 حرفًا"));
    String[] many =
        LongStream.rangeClosed(1, 201)
            .mapToObj(product -> item(product, "1", "5", "5"))
            .toArray(String[]::new);
    refused(
        send(sara, key(), null, customer, many), Map.of("items", "المسودة تتسع لـ 200 سلعة فقط"));
    refused(
        send(
            sara,
            key(),
            null,
            -1L,
            item(-1, "1", "5", "5"),
            item(card, "1", "5", "5"),
            item(card, "1", "5", "5")),
        Map.of(
            "customerId", "الزبون غير موجود. اختر زبونًا آخر",
            "items[0].productId", "السلعة غير موجودة. أزلها من الفاتورة",
            "items[2].productId", "السلعة مكررة في المسودة"));
    for (String body :
        List.of(
            "{}",
            "{\"requestKey\": \"1\"}",
            "{\"requestKey\": \"%s\", \"items\": [null]}".formatted(key()),
            "{\"requestKey\": \"%s\", \"items\": [{\"quantity\": \"1\"}]}".formatted(key()),
            "{\"requestKey\": \"%s\", \"firstPayment\": {\"amount\": \"5\"}}".formatted(key()),
            "{\"requestKey\": \"%s\", \"dueDate\": \"غدًا\"}".formatted(key()))) {
      as(sara, post(DRAFTS), body)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
    assertThat(count("invoice_drafts")).isZero();
  }

  /** The largest one that is accepted also fits in the column. */
  @Test
  void theLargestDraftFits() throws Exception {
    String[] lines =
        jdbc.queryForList("SELECT id FROM products ORDER BY id DESC LIMIT 200", Long.class).stream()
            .map(product -> item(product, "٣".repeat(30), "٣".repeat(30), "999999999.999"))
            .toArray(String[]::new);
    draft(sara, key(), customer, lines);
  }

  // ---- the same form again

  @Test
  void theSameDraftAgainIsSavedOnce() throws Exception {
    String key = key();
    long id = draft(sara, key, customer, item(card, "2", "5", "5"));
    CLOCK.now = NOW.plus(Duration.ofMinutes(5));
    send(sara, key, null, customer, item(card, " 2 ", "5", "5.0"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").value(aMapWithSize(1)))
        .andExpect(jsonPath("$.id").value(id));
    assertThat(count("invoice_drafts")).isEqualTo(1);
    assertThat(logs(id)).isEqualTo("CREATE:" + sara.id());
  }

  @Test
  void anOpenedDraftIsChangedAndNotCopied() throws Exception {
    String key = key();
    long id = draft(sara, key, customer, item(card, "2", "5", "5"));
    CLOCK.now = NOW.plus(Duration.ofMinutes(5));
    send(sara, key, 1, customer, item(card, "3", "5", "5"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id));

    as(sara, get(DRAFTS + "/{id}", id))
        .andExpect(jsonPath("$.version").value(2))
        .andExpect(jsonPath("$.items[0].quantity").value("3"))
        .andExpect(jsonPath("$.createdAt").value("2026-12-26T08:00:00Z"))
        .andExpect(jsonPath("$.updatedAt").value("2026-12-26T08:05:00Z"));
    assertThat(logs(id)).isEqualTo("CREATE:%1$d,UPDATE:%1$d".formatted(sara.id()));
  }

  /** Two tabs opened it. The second save must not erase the first one. */
  @Test
  void anOldTabDoesNotEraseWhatAnotherOneSaved() throws Exception {
    String key = key();
    long id = draft(sara, key, customer, item(card, "2", "5", "5"));
    send(sara, key, 1, customer, item(card, "3", "5", "5")).andExpect(status().isOk());
    for (Integer version : new Integer[] {1, null}) {
      send(sara, key, version, customer, item(card, "4", "5", "5"))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("DRAFT_CHANGED"));
    }
    as(sara, get(DRAFTS + "/{id}", id)).andExpect(jsonPath("$.items[0].quantity").value("3"));
  }

  // ---- who sees it

  @Test
  void everyUserSeesOnlyTheirOwnDraftsAndAnAdminSeesAll() throws Exception {
    long ofSara = draft(sara, key(), customer, item(card, "2", "5", "5"));
    CLOCK.now = NOW.plus(Duration.ofMinutes(1));
    long ofKhaled = draft(khaled, key(), null, item(phone, "1", "250", "250"));
    CLOCK.now = NOW.plus(Duration.ofMinutes(2));
    long ofOwner = draft(owner, key(), customer);

    list(sara, ofSara);
    list(khaled, ofKhaled);
    // The last saved first
    list(owner, ofOwner, ofKhaled, ofSara);
    as(owner, get(DRAFTS))
        .andExpect(jsonPath("$.items[2].createdBy.fullName").value("سارة"))
        .andExpect(jsonPath("$.items[2].customerName").value("محمد العلي"))
        .andExpect(jsonPath("$.items[2].total").value("10.000"));
    as(owner, get(DRAFTS + "?page=1&size=2"))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.total").value(3));
  }

  /** As a draft that does not exist, so nobody learns that it does. */
  @Test
  void theDraftOfAnotherUserIsClosed() throws Exception {
    String key = key();
    long id = draft(sara, key, customer, item(card, "2", "5", "5"));
    gone(as(khaled, get(DRAFTS + "/{id}", id)));
    gone(as(khaled, delete(DRAFTS + "/{id}", id)));
    gone(as(khaled, get(DRAFTS + "/{id}", -1)));

    send(khaled, key, 1, customer, item(card, "9", "5", "5"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"));
    invoice(khaled, key, item(card, "2", "5", "5"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REQUEST_KEY_USED"));
    assertThat(count("invoices")).isZero();
    assertThat(logs(id)).isEqualTo("CREATE:" + sara.id());
    as(sara, get(DRAFTS + "/{id}", id)).andExpect(jsonPath("$.items[0].quantity").value("2"));
  }

  /** The log tells whose draft it was. */
  @Test
  void anAdminChangesCompletesAndDeletesTheDraftsOfOthers() throws Exception {
    String key = key();
    long completed = draft(sara, key, customer, item(card, "2", "5", "5"));
    long deleted = draft(khaled, key(), customer, item(card, "2", "5", "5"));

    send(owner, key, 1, customer, item(card, "3", "5", "5")).andExpect(status().isOk());
    list(sara, completed);
    invoice(owner, key, item(card, "3", "5", "5")).andExpect(status().isCreated());
    as(owner, delete(DRAFTS + "/{id}", deleted)).andExpect(status().isNoContent());

    assertThat(count("invoice_drafts")).isZero();
    assertThat(logs(completed))
        .isEqualTo("CREATE:%d,UPDATE:%2$d,DELETE:%2$d".formatted(sara.id(), owner.id()));
    assertThat(logged(completed, "UPDATE", "new_values ->> 'ownerName'")).isEqualTo("سارة");
    assertThat(logged(completed, "DELETE", "old_values ->> 'ownerName'")).isEqualTo("سارة");
    assertThat(logged(deleted, "DELETE", "old_values ->> 'ownerName'")).isEqualTo("خالد");
  }

  /** The log would otherwise show the drafts of the others. */
  @Test
  void theLogShowsTheDraftsOfOthersOnlyToAnAdmin() throws Exception {
    String key = key();
    long id = draft(sara, key, customer, item(card, "2", "5", "5"));
    send(sara, key, 1, customer, item(card, "3", "5", "5")).andExpect(status().isOk());
    as(sara, delete(DRAFTS + "/{id}", id)).andExpect(status().isNoContent());

    CurrentUser viewer = insertUser("مشاهد", Role.VIEWER);
    String ofSara = "/api/audit-logs?q=محمد العلي&userId=" + sara.id();
    for (CurrentUser reader : List.of(sara, owner)) {
      as(reader, get(ofSara))
          .andExpect(jsonPath("$.items[*].action", contains("DELETE", "UPDATE", "CREATE")))
          .andExpect(
              jsonPath(
                  "$.items[*].subject.name", contains("محمد العلي", "محمد العلي", "محمد العلي")));
    }
    for (CurrentUser reader : List.of(khaled, viewer)) {
      as(reader, get(ofSara)).andExpect(jsonPath("$.total").value(0));
      as(reader, get("/api/audit-logs?userId=" + sara.id()))
          .andExpect(jsonPath("$.total").value(0));
    }
  }

  // ---- opening it later

  @Test
  void whatWasStoppedOrRepricedSinceIsShown() throws Exception {
    long id =
        draft(sara, key(), customer, item(card, "2", "5", "5"), item(phone, "1", "250", "250"));
    jdbc.update(
        "UPDATE customers SET is_active = false, full_name = 'محمد' WHERE id = ?", customer);
    jdbc.update("UPDATE products SET is_active = false WHERE id = ?", card);
    jdbc.update("UPDATE products SET default_price = 260 WHERE id = ?", phone);

    as(sara, get(DRAFTS + "/{id}", id))
        .andExpect(jsonPath("$.customer.active").value(false))
        .andExpect(jsonPath("$.customer.fullName").value("محمد"))
        .andExpect(jsonPath("$.items[*].active", contains(false, true)))
        .andExpect(jsonPath("$.items[1].unitPrice").value("250"))
        .andExpect(jsonPath("$.items[1].seenPrice").value("250.000"))
        .andExpect(jsonPath("$.items[1].listPrice").value("260.000"));
  }

  // ---- its invoice

  @Test
  void savingTheInvoiceRemovesItsDraft() throws Exception {
    String key = key();
    long id = draft(sara, key, customer, item(card, "1", "5", "5"));
    long another = draft(sara, key(), customer, item(card, "1", "5", "5"));
    // Other content than the draft: it was finished in the form
    invoice(sara, key, item(card, "4", "5", "5")).andExpect(status().isCreated());

    list(sara, another);
    gone(as(sara, get(DRAFTS + "/{id}", id)));
    assertThat(logs(id)).isEqualTo("CREATE:%1$d,DELETE:%1$d".formatted(sara.id()));
    assertThat(logged(id, "DELETE", "new_values ->> 'invoiceNo'"))
        .isEqualTo(jdbc.queryForObject("SELECT invoice_no::text FROM invoices", String.class));
    assertThat(logged(id, "DELETE", "old_values #>> '{items,0,quantity}'")).isEqualTo("1");

    // The answer was lost: the same invoice, and no draft of it any more
    invoice(sara, key, item(card, "4", "5", "5")).andExpect(status().isOk());
    send(sara, key, 1, customer, item(card, "4", "5", "5"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DRAFT_COMPLETED"));
    assertThat(count("invoices")).isEqualTo(1);
    assertThat(count("invoice_drafts")).isEqualTo(1);
  }

  /** All the rules of an invoice are checked then, and a refusal keeps the draft. */
  @Test
  void aRefusedInvoiceKeepsItsDraft() throws Exception {
    String key = key();
    long id = draft(sara, key, customer, item(card, "0", "5", "5"));
    refused(
        invoice(sara, key, item(card, "0", "5", "5")),
        Map.of("items[0].quantity", "أدخل كمية صحيحة أكبر من صفر"));
    jdbc.update("UPDATE products SET is_active = false WHERE id = ?", card);
    refused(
        invoice(sara, key, item(card, "1", "5", "5")),
        Map.of("items[0].productId", "هذه السلعة موقوفة. أزلها من الفاتورة"));
    list(sara, id);
    assertThat(count("invoices")).isZero();
  }

  /** NFR-07: PostgreSQL itself refuses the log of the draft. */
  @Test
  void withoutItsLogNothingChanges() throws Exception {
    String key = key();
    long id = draft(sara, key, customer, item(card, "1", "5", "5"));
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (entity_type <> 'INVOICE_DRAFT')"
            + " NOT VALID");
    try {
      assertThat(catchThrowable(() -> draft(sara, key(), customer))).isNotNull();
      assertThat(catchThrowable(() -> as(sara, delete(DRAFTS + "/{id}", id)))).isNotNull();
      assertThat(catchThrowable(() -> invoice(sara, key, item(card, "1", "5", "5")))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    list(sara, id);
    assertThat(count("invoices")).isZero();
    assertThat(count("invoice_items")).isZero();
  }

  /** Everything that counts invoices or debts answers the same with a draft as without it. */
  @Test
  void aDraftIsNotADebt() throws Exception {
    // With one real invoice, so that the reports are not empty
    invoice(owner, key(), item(card, "2", "5", "5")).andExpect(status().isCreated());
    List<String> before = everythingAboutDebts();
    long numbers = invoiceNumbers();

    long id = draft(owner, key(), customer, item(phone, "1", "250", "250"));
    assertThat(everythingAboutDebts()).isEqualTo(before);
    as(owner, delete(DRAFTS + "/{id}", id)).andExpect(status().isNoContent());
    assertThat(everythingAboutDebts()).isEqualTo(before);
    assertThat(invoiceNumbers()).as("no invoice number was used").isEqualTo(numbers);
  }

  /** A paper with the name of the shop would look like an invoice. */
  @Test
  void aDraftIsNeverPrinted() throws Exception {
    long id = draft(owner, key(), customer, item(phone, "1", "250", "250"));
    as(owner, get(DRAFTS + "/{id}/pdf", id)).andExpect(status().isNotFound());
    // Its number is not the number of an invoice
    as(owner, get("/api/invoices/{id}/pdf", id))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("INVOICE_NOT_FOUND"));
  }

  /** BR-09 looks only at debts. */
  @Test
  void aCustomerWithADraftCanBeStopped() throws Exception {
    draft(sara, key(), customer, item(phone, "1", "250", "250"));
    as(owner, post("/api/customers/{id}/status", customer), "{\"active\": false}")
        .andExpect(status().isNoContent());
  }

  // ---- at the same moment

  @Test
  void theSameDraftManyTimesAtOnceIsSavedOnce() throws Exception {
    String key = key();
    List<Integer> answers =
        together(
            () -> lockKey(key),
            List.of(
                () -> code(send(sara, key, null, customer, item(card, "1", "5", "5"))),
                () -> code(send(sara, key, null, customer, item(card, "1", "5", "5"))),
                () -> code(send(sara, key, null, customer, item(card, "1", "5", "5")))));
    assertThat(answers).containsExactlyInAnyOrder(201, 200, 200);
    assertThat(count("invoice_drafts")).isEqualTo(1);
  }

  /** Two tabs opened the same draft, and both save its invoice. */
  @Test
  void twoTabsNeverCompleteADraftTwice() throws Exception {
    String key = key();
    draft(sara, key, customer, item(card, "1", "5", "5"));
    assertThat(
            together(
                () -> lockKey(key),
                List.of(
                    () -> code(invoice(sara, key, item(card, "1", "5", "5"))),
                    () -> code(invoice(sara, key, item(card, "1", "5", "5"))))))
        .containsExactlyInAnyOrder(201, 200);
    assertThat(count("invoices")).isEqualTo(1);

    String other = key();
    draft(sara, other, customer, item(card, "1", "5", "5"));
    assertThat(
            together(
                () -> lockKey(other),
                List.of(
                    () -> code(invoice(sara, other, item(card, "1", "5", "5"))),
                    () -> code(invoice(sara, other, item(card, "2", "5", "5"))))))
        .containsExactlyInAnyOrder(201, 409);
    assertThat(count("invoices")).isEqualTo(2);
    assertThat(count("invoice_drafts")).isZero();
  }

  @Test
  void twoTabsNeverDeleteADraftTwice() throws Exception {
    long id = draft(sara, key(), customer, item(card, "1", "5", "5"));
    assertThat(
            together(
                () -> lockDraft(id),
                List.of(
                    () -> code(as(sara, delete(DRAFTS + "/{id}", id))),
                    () -> code(as(owner, delete(DRAFTS + "/{id}", id))))))
        .containsExactlyInAnyOrder(204, 404);
    assertThat(logs(id)).matches("CREATE:\\d+,DELETE:\\d+");
  }

  /** The invoice was confirmed on the screen, so it is saved whichever comes first. */
  @Test
  void aDraftDeletedWhileItsInvoiceIsSavedIsDeletedOnce() throws Exception {
    String key = key();
    long id = draft(sara, key, customer, item(card, "1", "5", "5"));
    List<Integer> answers =
        together(
            () -> lockDraft(id),
            List.of(
                () -> code(invoice(sara, key, item(card, "1", "5", "5"))),
                () -> code(as(sara, delete(DRAFTS + "/{id}", id)))));
    assertThat(answers.getFirst()).isEqualTo(201);
    assertThat(answers.getLast()).isIn(204, 404);
    assertThat(count("invoice_drafts")).isZero();
    assertThat(logs(id)).matches("CREATE:\\d+,DELETE:\\d+");
  }

  /** Every change at once, many times. A deadlock would answer with a 500. */
  @Test
  void draftsAndInvoicesNeverBlockEachOther() throws Exception {
    List<Callable<Integer>> work = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      String key = key();
      long id = draft(sara, key, customer, item(card, "1", "5", "5"));
      work.add(() ->
          code(invoice(sara, key, item(card, "1", "5", "5"), item(phone, "1", "250", "250"))));
      work.add(() -> code(invoice(sara, key, item(card, "1", "5", "5"))));
      work.add(() -> code(send(sara, key, 1, customer, item(phone, "1", "250", "250"))));
      work.add(() -> code(as(owner, delete(DRAFTS + "/{id}", id))));
      work.add(() -> code(as(sara, get(DRAFTS))));
    }
    try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
      for (Future<Integer> answer : threads.invokeAll(work, 60, TimeUnit.SECONDS)) {
        assertThat(answer.get()).isIn(200, 201, 204, 404, 409);
      }
    }
    assertThat(count("invoices")).isEqualTo(20);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM invoice_drafts JOIN invoices USING (request_key)",
                Long.class))
        .isZero();
  }

  // ---- helpers

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private static String item(long product, String quantity, String price, String listPrice) {
    return """
    {"productId": %d, "quantity": "%s", "unitPrice": "%s", "listPrice": "%s"}\
    """
        .formatted(product, quantity, price, listPrice);
  }

  private long draft(CurrentUser user, String key, Long buyer, String... items) throws Exception {
    return saved(send(user, key, null, buyer, items));
  }

  private static long saved(ResultActions answer) throws Exception {
    String body =
        answer.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    return new JsonMapper().readTree(body).get("id").asLong();
  }

  private ResultActions send(
      CurrentUser user, String key, Integer version, Long buyer, String... items) throws Exception {
    return as(
        user,
        post(DRAFTS),
        "{\"requestKey\": \"%s\", \"version\": %s, \"customerId\": %s, \"items\": [%s]}"
            .formatted(key, version, buyer, String.join(",", items)));
  }

  private ResultActions invoice(CurrentUser user, String key, String... items) throws Exception {
    return as(
        user,
        post("/api/invoices"),
        "{\"requestKey\": \"%s\", \"customerId\": %d, \"items\": [%s]}"
            .formatted(key, customer, String.join(",", items)));
  }

  private ResultActions as(CurrentUser user, MockHttpServletRequestBuilder request, String body)
      throws Exception {
    return as(user, request.content(body));
  }

  private ResultActions as(CurrentUser user, MockHttpServletRequestBuilder request)
      throws Exception {
    return mvc.perform(
        request
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(user, null, List.of())))
            .contentType(MediaType.APPLICATION_JSON));
  }

  private void list(CurrentUser user, Long... ids) throws Exception {
    as(user, get(DRAFTS))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(ids.length))
        .andExpect(jsonPath("$.items[*].id", is(Stream.of(ids).map(Long::intValue).toList())));
  }

  private static void refused(ResultActions answer, Map<String, String> errors) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors", is(errors)));
  }

  private static void gone(ResultActions answer) throws Exception {
    answer
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("DRAFT_NOT_FOUND"))
        .andExpect(jsonPath("$.detail").value("المسودة غير موجودة. ربما حُذفت أو حُفظت فاتورتها."));
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private List<String> everythingAboutDebts() throws Exception {
    List<String> answers = new ArrayList<>();
    for (String path :
        List.of(
            "/api/customers",
            "/api/customers/" + customer,
            "/api/invoices",
            "/api/invoices?status=UNPAID",
            "/api/debtors",
            "/api/payments/customers",
            "/api/payments/customers/" + customer,
            "/api/reports/customers",
            "/api/reports/invoices",
            "/api/reports/collection",
            "/api/reports/ageing",
            "/api/reports/customer-details?customerId=" + customer)) {
      answers.add(
          as(owner, get(path))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsString());
    }
    return answers;
  }

  private long invoiceNumbers() {
    return jdbc.queryForObject("SELECT last_value FROM invoice_no_seq", Long.class);
  }

  private CurrentUser insertUser(String name, Role role) {
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES (?, '-', ?, ?, false) RETURNING id
            """,
            Long.class,
            key().substring(0, 30),
            name,
            role.name());
    return new CurrentUser(
        id,
        "user",
        name,
        role,
        false,
        role == Role.CUSTOM
            ? List.of("INVOICES:view", "INVOICES:create", "AUDIT_LOGS:view")
            : List.of());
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

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  /** Every line about this draft, as CREATE:7,DELETE:7 with the user who did it. */
  private String logs(long draft) {
    return jdbc
        .queryForList(
            """
            SELECT action || ':' || user_id FROM audit_logs
            WHERE entity_type = 'INVOICE_DRAFT' AND entity_id = ? ORDER BY id
            """,
            String.class,
            draft)
        .stream()
        .collect(Collectors.joining(","));
  }

  private String logged(long draft, String action, String value) {
    return jdbc.queryForObject(
        "SELECT "
            + value
            + " FROM audit_logs"
            + " WHERE entity_type = 'INVOICE_DRAFT' AND entity_id = ? AND action = ?",
        String.class,
        draft,
        action);
  }

  private void lockKey(String key) {
    jdbc.queryForList("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(?, 0))", key);
  }

  private void lockDraft(long id) {
    jdbc.queryForList("SELECT 1 FROM invoice_drafts WHERE id = ? FOR UPDATE", id);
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
