package com.aljazeera.debts.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.users.Role;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reading the log (FR-17) on a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuditLogIT {

  private static final String LOGS = "/api/audit-logs";
  private static final String NOON = "2026-12-25T09:00:00Z";

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private long userId;
  private CurrentUser reader;
  private long lastProduct;

  /** Logs cannot be deleted, so every test has its own user and looks only at what he did. */
  @BeforeEach
  void oneUser() {
    userId = insertUser("سارة");
    reader = new CurrentUser(userId, "sara", "سارة", Role.ADMIN, false, List.of());
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
  }

  @AfterEach
  void onlyTheSeedStays() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoice_items");
    // First those that replace another one
    jdbc.update("DELETE FROM invoices WHERE replaces_id IS NOT NULL");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
    jdbc.update("DELETE FROM products WHERE id > ?", lastProduct);
  }

  // ---- a line

  /** As the real operations write it: an invoice with its first payment, in one transaction. */
  @Test
  void theLinesOfAnInvoiceWithItsFirstPayment() throws Exception {
    long customer = insertCustomer("محمد العلي");
    long product = insertProduct("شاحن سريع", "25");
    send(
            post("/api/invoices"),
            """
            {"requestKey": "%s", "customerId": %d,
             "items": [{"productId": %d, "quantity": 2, "unitPrice": "23", "listPrice": "25"}],
             "confirmed": ["PRICE_DIFFERS"],
             "firstPayment": {"amount": "6", "method": "CASH"}}
            """
                .formatted(UUID.randomUUID(), customer, product))
        .andExpect(status().isCreated());
    long invoice = only("id", "invoices");
    long invoiceNo = only("invoice_no", "invoices");

    mine("")
        .andExpect(jsonPath("$.total").value(2))
        // The newest first, also at the same moment
        .andExpect(jsonPath("$.items[*].entityType", contains("PAYMENT", "INVOICE")))
        .andExpect(jsonPath("$.items[0].subject.number").value(only("receipt_no", "payments")))
        .andExpect(jsonPath("$.items[0].subject.name").value("محمد العلي"))
        .andExpect(jsonPath("$.items[0].subject.invoiceType").value(nullValue()))
        .andExpect(jsonPath("$.items[0].newValues.amount").value("6.000"))
        .andExpect(jsonPath("$.items[0].newValues.allocations[0].invoiceNo").value(invoiceNo))
        .andExpect(jsonPath("$.items[1]").value(aMapWithSize(9)))
        .andExpect(
            content()
                .json(
                    """
                    {"items": [{}, {
                      "user": {"id": %d, "fullName": "سارة"},
                      "action": "CREATE", "entityType": "INVOICE", "entityId": %d,
                      "subject": {"number": %d, "name": "محمد العلي", "username": null,
                                  "invoiceType": "SALE"},
                      "oldValues": null,
                      "newValues": {"invoiceNo": %d, "type": "SALE", "customerName": "محمد العلي",
                        "totalAmount": "46.000",
                        "items": [{"productId": %d, "description": "شاحن سريع", "quantity": 2,
                          "unitPrice": "23.000", "listPrice": "25.000", "lineTotal": "46.000"}]}
                    }]}
                    """
                        .formatted(userId, invoice, invoiceNo, invoiceNo, product)));
  }

  /** S-24. The correction writes a line on the wrong invoice and one on its replacement. */
  @Test
  void theLinesOfACorrectionAndOfAVoid() throws Exception {
    long customer = insertCustomer("محمد العلي");
    long product = insertProduct("شاحن سريع", "25");
    String sale =
        """
        {"requestKey": "%s", "customerId": %d,
         "items": [{"productId": %d, "quantity": %d, "unitPrice": "25"}]}
        """;
    send(post("/api/invoices"), sale.formatted(UUID.randomUUID(), customer, product, 2))
        .andExpect(status().isCreated());
    long wrong = only("id", "invoices");
    long wrongNo = only("invoice_no", "invoices");
    send(
            post("/api/invoices/" + wrong + "/correct"),
            "{\"reason\": \"خطأ في الكمية\", \"replacement\": %s}"
                .formatted(sale.formatted(UUID.randomUUID(), customer, product, 1)))
        .andExpect(status().isCreated());
    long right = only("max(id)", "invoices");
    long rightNo = only("max(invoice_no)", "invoices");
    send(post("/api/invoices/" + right + "/void"), "{\"reason\": \"تراجع الزبون\"}")
        .andExpect(status().isOk());

    // The number of the replacement finds the line of the wrong invoice too
    mine("" + rightNo)
        .andExpect(jsonPath("$.items[*].action", contains("VOID", "CORRECT", "CREATE")));
    mine("" + wrongNo)
        .andExpect(jsonPath("$.items[*].action", contains("CORRECT", "CREATE", "CREATE")))
        .andExpect(jsonPath("$.items[0].oldValues.totalAmount").value("50.000"))
        .andExpect(jsonPath("$.items[0].newValues.totalAmount").value("25.000"))
        .andExpect(jsonPath("$.items[0].newValues.replacementNo").value(rightNo))
        .andExpect(jsonPath("$.items[0].newValues.reason").value("خطأ في الكمية"));
  }

  /** The values are those of the time. The name is the present one, to find the same customer. */
  @Test
  void aLineWithoutANameTakesItFromWhatItIsAbout() throws Exception {
    long customer = insertCustomer("محمد العلي");
    long product = insertProduct("شاحن سريع", "25");
    long invoice = insertInvoice(customer, "OPENING_BALANCE");
    log(
        "UPDATE",
        "CUSTOMER",
        customer,
        "{\"phone\": \"0790000101\"}",
        "{\"phone\": \"0790000102\"}");
    log(
        "UPDATE",
        "PRODUCT",
        product,
        "{\"defaultPrice\": \"23.000\"}",
        "{\"defaultPrice\": \"25.000\"}");
    log("VOID", "INVOICE", invoice, "{\"status\": \"UNPAID\"}", "{\"status\": \"VOIDED\"}");
    log("LOGIN", "USER", userId, null, null);
    log("UPDATE", "SETTINGS", 1L, "{\"lateDays\": 30}", "{\"lateDays\": 45}");

    mine("")
        .andExpect(
            jsonPath(
                "$.items[*].subject.name",
                contains(null, "سارة", "محمد العلي", "شاحن سريع", "محمد العلي")))
        .andExpect(jsonPath("$.items[0].newValues.lateDays").value(45))
        .andExpect(jsonPath("$.items[1].oldValues").value(nullValue()))
        .andExpect(jsonPath("$.items[1].newValues").value(nullValue()))
        .andExpect(jsonPath("$.items[2].subject.invoiceType").value("OPENING_BALANCE"));
  }

  @Test
  void aDeletedCategoryKeepsItsName() throws Exception {
    String name = "تصنيف " + UUID.randomUUID();
    log("UPDATE", "CATEGORY", 900_001L, "{\"card\": false}", "{\"card\": true}");
    log("DELETE", "CATEGORY", 900_001L, "{\"name\": \"" + name + "\", \"card\": true}", null);

    mine("").andExpect(jsonPath("$.items[*].subject.name", contains(name, name)));
    mine(name).andExpect(jsonPath("$.items[*].action", contains("DELETE", "UPDATE")));
  }

  /** Nobody is signed in: the first setup, a command, or a login with an unknown name. */
  @Test
  void aLineWithoutAUser() throws Exception {
    long customer = insertCustomer("محمد العلي");
    insertLog(null, "CREATE", "CUSTOMER", customer, null, null, "2031-05-05T09:00:00Z");

    search("day", "2031-05-05")
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].user").value(nullValue()))
        .andExpect(jsonPath("$.items[0].createdAt").value("2031-05-05T09:00:00Z"));
  }

  /** From a newer version, after the older one is installed again. */
  @Test
  void anUnknownActionOrFieldDoesNotBreakTheLog() throws Exception {
    log("MERGE", "CUSTOMER", 900_002L, null, "{\"rate\": 1.25, \"deep\": {\"x\": [1, null]}}");

    mine("")
        .andExpect(jsonPath("$.items[0].action").value("MERGE"))
        .andExpect(jsonPath("$.items[0].subject.name").value(nullValue()))
        .andExpect(jsonPath("$.items[0].newValues.rate").value("1.250"))
        .andExpect(jsonPath("$.items[0].newValues.deep.x", contains(1, null)));
  }

  // ---- filters

  @Test
  void theFiltersWorkTogether() throws Exception {
    long other = insertUser("ليث");
    long customer = insertCustomer("محمد العلي");
    long another = insertCustomer("هبة ناصر");
    String day = "2026-11-10T09:00:00Z";
    String name = "{\"fullName\": \"محمد العلي\"}";
    long wanted = insertLog(userId, "UPDATE", "CUSTOMER", customer, null, name, day);
    insertLog(other, "UPDATE", "CUSTOMER", customer, null, name, day);
    insertLog(userId, "CREATE", "CUSTOMER", customer, null, name, day);
    insertLog(userId, "UPDATE", "CUSTOMER", another, null, null, day);
    insertLog(userId, "UPDATE", "CUSTOMER", customer, null, name, NOON);

    search("q", "محمد", "userId", userId, "action", "UPDATE", "day", "2026-11-10")
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[*].id", contains((int) wanted)));
    // Each filter does its part
    search("userId", userId, "action", "UPDATE", "day", "2026-11-10")
        .andExpect(jsonPath("$.total").value(2));
    search("q", "محمد", "userId", userId, "day", "2026-11-10")
        .andExpect(jsonPath("$.total").value(2));
    search("q", "محمد", "userId", userId, "action", "UPDATE")
        .andExpect(jsonPath("$.total").value(2));
    search("q", "محمد", "action", "UPDATE", "day", "2026-11-10")
        .andExpect(jsonPath("$.items[*].user.id", hasItem((int) other)));
    // An empty choice of the page means everything
    search("q", "", "userId", "", "action", "", "day", "", "page", 0).andExpect(status().isOk());
  }

  /**
   * The day of Amman, which is 3 hours ahead of UTC, and was 2 hours ahead in winter until 2022.
   */
  @ParameterizedTest
  @CsvSource({
    "2026-12-24T20:59:59.999999Z, 2026-12-24",
    "2026-12-24T21:00:00Z,        2026-12-25",
    "2026-12-25T00:00:00Z,        2026-12-25",
    "2026-12-25T20:59:59.999999Z, 2026-12-25",
    "2026-12-25T21:00:00Z,        2026-12-26",
    "2021-01-09T21:59:59Z,        2021-01-09",
    "2021-01-09T22:00:00Z,        2021-01-10",
  })
  void theDayStartsAtMidnightInAmman(String at, String day) throws Exception {
    insertLog(userId, "LOGIN", "USER", userId, null, null, at);

    for (int shift = -1; shift <= 1; shift++) {
      search("userId", userId, "day", LocalDate.parse(day).plusDays(shift))
          .andExpect(jsonPath("$.total").value(shift == 0 ? 1 : 0));
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "action=BURN",
        "day=2026-13-40",
        "day=today",
        "userId=x",
        "day=%2B999999999-12-31",
        "page=x"
      })
  void aFilterThatMeansNothingIsRefused(String filter) throws Exception {
    perform(get(URI.create(LOGS + "?" + filter))).andExpect(status().isBadRequest());
  }

  @Test
  void aFarDayOrAnUnknownUserIsAnEmptyPage() throws Exception {
    for (String day : List.of("0001-01-01", "9999-12-31")) {
      search("day", day).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }
    search("userId", 999_999_999).andExpect(jsonPath("$.items", empty()));
  }

  // ---- search

  /** Each word finds exactly the lines with these numbers in the list of the test. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "محمد العلي        | 1 2 3 4 5 6",
        "'  محمد   ا '     | 1 2 3 4 5 6",
        // Without the difference between the letters, as in the other searches
        "احمد              | 1",
        "شاحن              | 3 7 8",
        "6.1\"             | 3",
        "3\\4              | 3",
        "شاشة 6.1\"        | 3",
        "%                 | ''",
        "_                 | ''",
        "R-900501          | 4 6",
        "r-٩٠٠٥٠١          | 4 6",
        "900501            | 4 6",
        "900401            | 3 4 5",
        "٩٠٠٤٠١            | 3 4 5",
        "900402            | 5",
        "R-900401          | ''",
        "AUDITED           | 9",
        // Not in amounts, dates, phones or the names of the fields
        "46.000            | ''",
        "2026-12           | ''",
        "0790000101        | ''",
        "customerName      | ''",
        "CASH              | ''",
      })
  void theSearchLooksInNamesAndNumbers(String q, String expected) throws Exception {
    long customer = insertCustomer("محمد العلي");
    long product = insertProduct("شاحن سريع", "25");
    long invoice = insertInvoice(customer, "SALE");
    jdbc.update("UPDATE invoices SET invoice_no = 900401 WHERE id = ?", invoice);
    long payment = insertPayment(customer);
    jdbc.update("UPDATE payments SET receipt_no = 900501 WHERE id = ?", payment);
    String username = "audited" + userId;
    jdbc.update("UPDATE users SET username = ? WHERE id = ?", username, userId);
    List<Long> lines = new ArrayList<>();
    lines.add(
        log(
            "UPDATE",
            "CUSTOMER",
            customer,
            "{\"fullName\": \"أحمد\"}",
            "{\"fullName\": \"محمد العلي\"}"));
    lines.add(
        log(
            "UPDATE",
            "CUSTOMER",
            customer,
            "{\"phone\": \"0790000101\"}",
            "{\"phone\": \"0790000102\"}"));
    lines.add(
        log(
            "CREATE",
            "INVOICE",
            invoice,
            null,
            """
            {"invoiceNo": 900401, "customerName": "محمد العلي", "totalAmount": "46.000",
             "invoiceDate": "2026-12-25",
             "items": [{"description": "شاحن سريع"}, {"description": "شاشة 6.1\\" 3\\\\4"}]}
            """));
    lines.add(
        log(
            "CREATE",
            "PAYMENT",
            payment,
            null,
            "{\"receiptNo\": 900501, \"method\": \"CASH\", \"allocations\": [{\"invoiceNo\": 900401}]}"));
    lines.add(log("CORRECT", "INVOICE", invoice, null, "{\"replacementNo\": 900402}"));
    lines.add(log("VOID", "PAYMENT", payment, null, "{\"reason\": \"خطأ\"}"));
    lines.add(
        log(
            "UPDATE",
            "PRODUCT",
            product,
            "{\"defaultPrice\": \"23.000\"}",
            "{\"defaultPrice\": \"25.000\"}"));
    lines.add(
        log("UPDATE", "PRODUCT", product, "{\"name\": \"شاحن\"}", "{\"name\": \"شاحن سريع\"}"));
    lines.add(log("LOGIN", "USER", userId, null, null));

    JsonNode found = json(mine(q));
    List<String> numbers = new ArrayList<>();
    found
        .get("items")
        .forEach(line -> numbers.add("" + (lines.indexOf(line.get("id").asLong()) + 1)));
    assertThat(numbers.reversed())
        .isEqualTo(expected.isEmpty() ? List.of() : List.of(expected.split(" ")));
    assertThat(found.get("total").asInt()).isEqualTo(numbers.size());
  }

  // ---- pages

  @Test
  void thePagesFollowEachOther() throws Exception {
    List<Integer> ids = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      // All at the same moment, so only the number of the line orders them
      ids.addFirst((int) log("LOGIN", "USER", userId, null, null));
    }
    for (String q : List.of("", "سارة")) {
      page(q, 0, 2).andExpect(jsonPath("$.items[*].id", contains(ids.subList(0, 2).toArray())));
      page(q, 1, 2).andExpect(jsonPath("$.items[*].id", contains(ids.subList(2, 4).toArray())));
      page(q, 2, 2)
          .andExpect(jsonPath("$.items[*].id", contains(ids.get(4))))
          .andExpect(jsonPath("$.page").value(2))
          .andExpect(jsonPath("$.size").value(2))
          .andExpect(jsonPath("$.total").value(5));
      // After the last one, the page still knows how many there are
      page(q, 3, 2).andExpect(jsonPath("$.items", empty())).andExpect(jsonPath("$.total").value(5));
    }
    page("", -1, 1000)
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(100));
  }

  // ---- secrets

  /** Every operation with a password, as it really runs, and then all that the log answers. */
  @Test
  void noPasswordEverAppears() throws Exception {
    // The users that other tests left behind count towards the limit of active users
    jdbc.update("UPDATE users SET is_active = false");
    String first = "First-pass-2026";
    String second = "Second-pass-2026";
    String own = "Own-pass-2026";
    String username = "secret" + userId;
    String body =
        """
        {"fullName": "ليث", "username": "%s", "password": "%s", "role": "VIEWER"}
        """;
    send(post("/api/users"), body.formatted(username, first)).andExpect(status().isNoContent());
    long id = jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
    String seen =
        jdbc.queryForObject("SELECT updated_at FROM users WHERE id = ?", OffsetDateTime.class, id)
            .toInstant()
            .toString();
    send(
            put("/api/users/" + id),
            body.formatted(username, second)
                .replace("}", ", \"updatedAt\": \"%s\"}".formatted(seen)))
        .andExpect(status().isNoContent());
    login(username, "Wrong-pass-2026").andExpect(status().isUnprocessableContent());
    // Some type the password in the box of the name
    login(own, own).andExpect(status().isUnprocessableContent());
    Cookie session = login(username, second).andReturn().getResponse().getCookie("SESSION");
    mvc.perform(
            post("/api/auth/password")
                .cookie(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"currentPassword\": \"%s\", \"newPassword\": \"%s\"}"
                        .formatted(second, own)))
        .andExpect(status().isNoContent());
    send(post("/api/users/" + id + "/status"), "{\"active\": false}")
        .andExpect(status().isNoContent());
    String hash =
        jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, id);

    String answer = text(search("size", 100));
    assertThat(json(search("q", username)).get("items"))
        .extracting(line -> line.get("action").asString())
        .containsExactly(
            "DEACTIVATE", "PASSWORD_CHANGE", "LOGIN", "LOGIN_FAILED", "PASSWORD_CHANGE", "CREATE");
    assertThat(answer)
        .contains("LOGIN_FAILED", "PASSWORD_CHANGE", "mustChangePassword")
        .doesNotContain(first, second, own, "Wrong-pass-2026", hash, "$2a$", "passwordHash");
  }

  /** Whatever wrote the line: the service that writes it leaves the secrets out too. */
  @Test
  void aSecretThatIsStoredAnywayIsNotShown() throws Exception {
    String hash = "$2a$10$abcdefghijklmnopqrstuuSxNhvJw1rX9T9mvv2bYh7n7r0c3y1Zy";
    String values =
        """
        {"passwordHash": "%1$s", "notes": "%1$s", "nested": {"password": "Plain-2026", "x": "%1$s"},
         "list": ["%1$s", "seen"], "mustChangePassword": true}
        """
            .formatted(hash);
    // Rolled back, because nobody could delete it and the other tests look for hashes in the log
    String answer =
        tx.execute(status -> {
          status.setRollbackOnly();
          log("UPDATE", "USER", userId, values, values);
          try {
            return text(mine(""));
          } catch (Exception failure) {
            throw new IllegalStateException(failure);
          }
        });
    assertThat(answer)
        .contains("seen", "mustChangePassword")
        .doesNotContain("$2a$", "passwordHash", "Plain-2026", "notes");
  }

  // ---- who sees what

  /** AccessIT tries every role. This is what each of them finds. */
  @Test
  void aSectionThatIsClosedToTheUserIsAlsoClosedInTheLog() throws Exception {
    for (AuditEntityType type : AuditEntityType.values()) {
      log("CREATE", type.name(), null, null, "{\"name\": \"قسم مغلق\"}");
    }
    List<String> all = Stream.of(AuditEntityType.values()).map(Enum::name).sorted().toList();
    assertThat(typesSeenBy(Role.ADMIN)).isEqualTo(all);
    assertThat(typesSeenBy(Role.VIEWER))
        .isEqualTo(all.stream().filter(type -> !type.equals("GOOGLE_DRIVE")).toList());
    assertThat(typesSeenBy(Role.CUSTOM, "AUDIT_LOGS:view"))
        .containsExactly("BACKUP", "SETTINGS", "USER");
    assertThat(typesSeenBy(Role.CUSTOM, "AUDIT_LOGS:view", "PRODUCTS:view"))
        .containsExactly("BACKUP", "BRAND", "CATEGORY", "PRODUCT", "SETTINGS", "USER");
    assertThat(typesSeenBy(Role.CUSTOM, "AUDIT_LOGS:view", "CUSTOMERS:view", "PAYMENTS:view"))
        .containsExactly("BACKUP", "CUSTOMER", "PAYMENT", "SETTINGS", "USER");
    assertThat(typesSeenBy(Role.CUSTOM, "AUDIT_LOGS:view", "INVOICES:view"))
        .containsExactly("BACKUP", "INVOICE", "INVOICE_DRAFT", "SETTINGS", "USER");
  }

  @Test
  void theFilterKnowsOnlyTheNamesOfTheUsers() throws Exception {
    reader = new CurrentUser(userId, "sara", "سارة", Role.VIEWER, false, List.of());
    // The user of this test is stopped, and his lines are still there
    perform(get(LOGS + "/users"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0]").value(aMapWithSize(2)))
        .andExpect(jsonPath("$[?(@.id == %d)].fullName".formatted(userId)).value("سارة"));
  }

  /** BR-12. AuditLogRepositoryIT tries the database itself. */
  @Test
  void nothingChangesTheLog() throws Exception {
    long id = log("LOGIN", "USER", userId, null, null);
    long before = only("count(*)", "audit_logs");
    for (HttpMethod method :
        List.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)) {
      for (String path : List.of(LOGS, LOGS + "/users", LOGS + "/" + id)) {
        int answer =
            send(request(method, path), "{\"action\": \"X\"}")
                .andReturn()
                .getResponse()
                .getStatus();
        assertThat(answer).as(method + " " + path).isIn(404, 405);
      }
    }
    mine("").andExpect(jsonPath("$.items[*].action", contains("LOGIN")));
    // Reading is not an operation either
    assertThat(only("count(*)", "audit_logs")).isEqualTo(before);
  }

  // ---- helpers

  private List<String> typesSeenBy(Role role, String... permissions) throws Exception {
    reader = new CurrentUser(userId, "sara", "سارة", role, false, List.of(permissions));
    List<String> types = new ArrayList<>();
    for (String q : List.of("", "قسم مغلق")) {
      List<String> found = new ArrayList<>();
      JsonNode answer = json(mine(q));
      answer.get("items").forEach(line -> found.add(line.get("entityType").asString()));
      assertThat(answer.get("total").asInt()).isEqualTo(found.size());
      found.sort(null);
      if (q.isEmpty()) {
        types.addAll(found);
      }
      assertThat(found).isEqualTo(types);
    }
    return types;
  }

  /** Only what the user of this test did. */
  private ResultActions mine(String q) throws Exception {
    return page(q, 0, 100);
  }

  private ResultActions page(String q, int page, int size) throws Exception {
    return search("q", q, "userId", userId, "page", page, "size", size);
  }

  private ResultActions search(Object... parameters) throws Exception {
    MockHttpServletRequestBuilder request = get(LOGS);
    for (int i = 0; i < parameters.length; i += 2) {
      request.param((String) parameters[i], parameters[i + 1].toString());
    }
    return perform(request).andExpect(status().isOk());
  }

  private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
    return perform(request.with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(
        request.with(
            authentication(
                UsernamePasswordAuthenticationToken.authenticated(reader, null, List.of()))));
  }

  private ResultActions login(String username, String password) throws Exception {
    return mvc.perform(
        post("/api/auth/login")
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\": \"%s\", \"password\": \"%s\"}".formatted(username, password)));
  }

  private static String text(ResultActions answer) throws Exception {
    return answer.andReturn().getResponse().getContentAsString();
  }

  private static JsonNode json(ResultActions answer) throws Exception {
    return new JsonMapper().readTree(text(answer));
  }

  private long log(String action, String type, Long entityId, String before, String after) {
    return insertLog(userId, action, type, entityId, before, after, NOON);
  }

  private long insertLog(
      Long user,
      String action,
      String type,
      Long entityId,
      String before,
      String after,
      String at) {
    return insert(
        """
        INSERT INTO audit_logs
          (user_id, action, entity_type, entity_id, old_values, new_values, created_at)
        VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::timestamptz) RETURNING id
        """,
        user,
        action,
        type,
        entityId,
        before,
        after,
        at);
  }

  private long insertUser(String fullName) {
    // Inactive, so that the tests which count the active users do not see it
    return insert(
        """
        INSERT INTO users (username, password_hash, full_name, role, is_active)
        VALUES (?, '-', ?, 'ADMIN', false) RETURNING id
        """,
        UUID.randomUUID().toString().substring(0, 30),
        fullName);
  }

  private long insertCustomer(String name) {
    return insert(
        "INSERT INTO customers (full_name, phone) VALUES (?, '0790000101') RETURNING id", name);
  }

  private long insertProduct(String name, String price) {
    return insert(
        """
        INSERT INTO products (category_id, name, default_price)
        SELECT id, ?, ?::numeric FROM categories WHERE NOT is_card ORDER BY id LIMIT 1
        RETURNING id
        """,
        name,
        price);
  }

  private long insertInvoice(long customer, String type) {
    return insert(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (gen_random_uuid(), ?, ?, '2026-12-01', 46, ?) RETURNING id
        """,
        customer,
        type,
        userId);
  }

  private long insertPayment(long customer) {
    return insert(
        """
        INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
        VALUES (gen_random_uuid(), ?, 6, 'CASH', '2026-12-01', ?) RETURNING id
        """,
        customer,
        userId);
  }

  private long insert(String sql, Object... values) {
    return jdbc.queryForObject(sql, Long.class, values);
  }

  private long only(String column, String table) {
    return jdbc.queryForObject("SELECT " + column + " FROM " + table, Long.class);
  }
}
