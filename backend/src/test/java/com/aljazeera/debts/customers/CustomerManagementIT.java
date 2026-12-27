package com.aljazeera.debts.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Finding, adding, editing and deactivating customers (FR-02, UC-02) on a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CustomerManagementIT {

  private static final String PHONE = "0790000101";
  private static final String CONFIRMED = "[\"DUPLICATE_PHONE\"]";

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private CustomerRepository customers;
  @Autowired private TransactionTemplate tx;

  private CurrentUser actor;

  @BeforeEach
  void oneUser() {
    // Inactive, so that the tests which count the active users do not see it
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES (?, '-', 'سارة', 'ADMIN', false) RETURNING id
            """,
            Long.class,
            UUID.randomUUID().toString().substring(0, 30));
    actor = new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
  }

  @AfterEach
  void removeCustomers() {
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
  }

  // ---- list and search

  @Test
  void aLineShowsTheCustomerTheInvoicesAndTheDebtAsText() throws Exception {
    long id = insert("محمد العلي", PHONE);
    jdbc.update("UPDATE customers SET address = 'ماركا', is_active = false WHERE id = ?", id);
    insertInvoice(id, "SALE", "150");
    insert("هبة ناصر", "0780000106");

    list("", 0)
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    {"items": [
                      {"id": %d, "fullName": "محمد العلي", "phone": "0790000101",
                       "address": "ماركا", "active": false, "invoiceCount": 1,
                       "remaining": "150.000"},
                      {"fullName": "هبة ناصر", "address": null, "active": true,
                       "invoiceCount": 0, "remaining": "0.000"}],
                     "page": 0, "size": 20, "total": 2}
                    """
                        .formatted(id)))
        .andExpect(jsonPath("$.items[0]").value(aMapWithSize(8)));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "العلي         | محمد العلي",
        "'  محمد   ا ' | محمد العلي",
        "079 000 01    | محمد العلي",
        "٠٧٩ ٠٠٠ ٠١٠١  | محمد العلي",
        "٠١٠٢          | سارة 100%",
        "sam           | Sam_5",
        "SAM_٥         | Sam_5",
        "%             | سارة 100%",
        "_             | Sam_5",
        "\\            | ''",
        "خالد          | ''",
        "0791          | ''",
      })
  void theSearchFindsAPartOfTheNameOrThePhone(String q, String name) throws Exception {
    insert("محمد العلي", PHONE);
    insert("سارة 100%", "0780000102");
    insert("Sam_5", "0770000999");

    ResultActions answer = list(q, 0).andExpect(status().isOk());

    if (name.isEmpty()) {
      answer.andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.total").value(0));
    } else {
      answer
          .andExpect(jsonPath("$.total").value(1))
          .andExpect(jsonPath("$.items[0].fullName").value(name));
    }
  }

  /** The name itself stays as it was typed. */
  @ParameterizedTest
  @CsvSource({
    "أحمد أبو سميرة, احمد ابو سميره",
    "احمد ابو سميره, أحمد أبو سميرة",
    "إيمان آدم, ايمان ادم",
    "ايمان ادم, أيمان إدم",
    "محل ٥ أ, محل 5 ا",
  })
  void theSearchIgnoresHowALetterIsSpelled(String name, String q) throws Exception {
    insert(name, PHONE);
    insert("خالد النمر", "0790000103");
    list(q, 0)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].fullName").value(name));
  }

  @Test
  void theStatusFilterWorksWithTheSearch() throws Exception {
    insert("محمد العلي", PHONE);
    long stopped = insert("محمد حداد", "0790000102");
    insert("سارة حداد", "0790000103");
    setActive(stopped, false).andExpect(status().isNoContent());

    // The phone part must not let a stopped one through
    filtered("0790000", "true", "سارة حداد", "محمد العلي");
    filtered("محمد", "true", "محمد العلي");
    filtered("محمد", "false", "محمد حداد");
    filtered("", "false", "محمد حداد");
    filtered("محمد", "", "محمد العلي", "محمد حداد");

    setActive(stopped, true).andExpect(status().isNoContent());
    filtered("محمد", "true", "محمد العلي", "محمد حداد");
  }

  private void filtered(String q, String active, String... names) throws Exception {
    send(get("/api/customers").param("q", q).param("active", active))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[*].fullName", contains(names)))
        .andExpect(jsonPath("$.total").value(names.length));
  }

  @Test
  void theListComesInPages() throws Exception {
    for (int i = 0; i < 21; i++) {
      insert("زبون %02d".formatted(i), "07900001%02d".formatted(i));
    }

    list("", 0)
        .andExpect(jsonPath("$.items.length()").value(20))
        .andExpect(jsonPath("$.items[0].fullName").value("زبون 00"))
        .andExpect(jsonPath("$.total").value(21));
    list("زبون", 1)
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].fullName").value("زبون 20"))
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.total").value(21));
    list("", 2).andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.total").value(21));
  }

  @ParameterizedTest
  @CsvSource({"-1, 0, 0, 1", "2147483647, 2147483647, 1000000, 100", "0, 101, 0, 100"})
  void aPageOutsideTheLimitsBecomesTheNearestOne(int page, int size, int usedPage, int usedSize)
      throws Exception {
    send(get("/api/customers").param("page", "" + page).param("size", "" + size))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page").value(usedPage))
        .andExpect(jsonPath("$.size").value(usedSize));
  }

  // ---- create

  @Test
  void aNewCustomerIsSavedCleanAndLogged() throws Exception {
    create(body("  محمد   العلي ", "٠٧٩ ٠٠٠ ٠١٠١", " ماركا ", "null"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$").value(aMapWithSize(1)))
        .andExpect(jsonPath("$.id").value(only().getId()));

    Customer customer = only();
    assertThat(customer.getFullName()).isEqualTo("محمد العلي");
    assertThat(customer.getPhone()).isEqualTo(PHONE);
    assertThat(customer.getAddress()).isEqualTo("ماركا");
    assertThat(customer.isActive()).isTrue();
    assertThat(logs(customer.getId()))
        .containsExactly(
            "CREATE null {\"phone\": \"0790000101\", \"active\": true, \"address\": \"ماركا\","
                + " \"fullName\": \"محمد العلي\"}");
  }

  @Test
  void everyWrongFieldIsReportedAtOnce() throws Exception {
    long id = insert("محمد العلي", PHONE);
    for (String wrong : List.of("{}", body(" ", "٠٧٩", "", "null"))) {
      for (ResultActions answer : List.of(create(wrong), update(id, wrong))) {
        answer
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors").value(aMapWithSize(2)))
            .andExpect(jsonPath("$.errors.fullName").value("اكتب اسم الزبون"))
            .andExpect(
                jsonPath("$.errors.phone")
                    .value("أدخل رقم هاتف من 10 أرقام يبدأ بـ 077 أو 078 أو 079"));
      }
    }
    assertThat(only().getFullName()).isEqualTo("محمد العلي");
  }

  // ---- the same phone

  @Test
  void aRepeatedPhoneIsSavedOnlyAfterTheConfirmation() throws Exception {
    insert("محمد العلي", PHONE);

    for (String confirmed : List.of("null", "[]")) {
      create(body("أحمد العلي", "٠٧٩٠٠٠٠١٠١", "", confirmed))
          .andExpect(status().isConflict())
          .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.code").value("CONFIRMATION_REQUIRED"))
          .andExpect(jsonPath("$.warning").value("DUPLICATE_PHONE"))
          .andExpect(
              jsonPath("$.detail")
                  .value("هذا الرقم مسجل باسم محمد العلي. إذا كان الرقم مشتركًا، احفظ للمتابعة."));
    }
    assertThat(customers.findAll()).hasSize(1);

    create(body("أحمد العلي", PHONE, "", CONFIRMED)).andExpect(status().isCreated());
    assertThat(customers.findAll())
        .extracting(Customer::getFullName)
        .containsExactlyInAnyOrder("محمد العلي", "أحمد العلي");
  }

  @Test
  void anEditWarnsOfAnotherCustomerButNotOfItself() throws Exception {
    insert("محمد العلي", PHONE);
    long id = insert("سارة حداد", "0780000102");

    update(id, body("سارة", "0780000102", "", "null")).andExpect(status().isNoContent());
    update(id, body("سارة", PHONE, "", "null"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.warning").value("DUPLICATE_PHONE"));
    assertThat(customer(id).getPhone()).isEqualTo("0780000102");

    update(id, body("سارة", PHONE, "", CONFIRMED)).andExpect(status().isNoContent());
    assertThat(customer(id).getPhone()).isEqualTo(PHONE);
  }

  @Test
  void anUnknownWarningIsMalformed() throws Exception {
    create(body("محمد", PHONE, "", "[\"ANYTHING\"]"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
  }

  /** Two people add a customer while a third edits one. The first to ask for the table wins. */
  @ParameterizedTest
  @ValueSource(ints = {0, 1, 2})
  void ofThreeWithOnePhoneAtOnceOnlyTheFirstIsNotAsked(int first) throws Exception {
    long id = insert("سارة", "0780000102");
    List<Callable<Integer>> requests =
        Arrays.asList(
            () -> code(create(body("محمد", PHONE, "", "null"))),
            () -> code(create(body("أحمد", PHONE, "", "null"))),
            () -> code(update(id, body("سارة", PHONE, "", "null"))));
    Collections.swap(requests, 0, first);

    List<Integer> answers = together(requests);

    // An edit that wins answers 204, and then nobody is added
    boolean edited = first == 2;
    assertThat(answers).containsExactly(edited ? 204 : 201, 409, 409);
    String winner = List.of("محمد ", "أحمد ", "سارة ").get(first) + PHONE;
    assertThat(jdbc.queryForList("SELECT full_name || ' ' || phone FROM customers", String.class))
        .containsExactlyInAnyOrderElementsOf(
            edited ? List.of(winner) : List.of(winner, "سارة 0780000102"));
  }

  // ---- update

  @Test
  void anEditLogsOnlyWhatChanged() throws Exception {
    long id = insert("محمد العلي", PHONE);
    jdbc.update("UPDATE customers SET address = 'ماركا', notes = 'جار المحل' WHERE id = ?", id);

    update(id, body("محمد العلي", PHONE, "ماركا", "null")).andExpect(status().isNoContent());
    assertThat(logs(id)).isEmpty();

    update(id, body("محمد العلي", "0770000107", "", "null")).andExpect(status().isNoContent());

    Customer customer = customer(id);
    assertThat(customer.getPhone()).isEqualTo("0770000107");
    assertThat(customer.getAddress()).isNull();
    assertThat(customer.getNotes()).isEqualTo("جار المحل");
    assertThat(logs(id))
        .containsExactly(
            "UPDATE {\"phone\": \"0790000101\", \"address\": \"ماركا\"}"
                + " {\"phone\": \"0770000107\", \"address\": null}");
  }

  /** #145: both opened the same customer. */
  @Test
  void ofTwoEditsAtOnceTheSecondErasesNothing() throws Exception {
    long id = insert("محمد العلي", PHONE);
    String seen = seen(id);

    List<Integer> answers =
        together(
            List.of(
                () -> code(update(id, body("محمد العلي", PHONE, "ماركا", "null"), seen)),
                () -> code(update(id, body("محمد علي", PHONE, "", "null"), seen))));

    assertThat(answers).containsExactly(204, 409);
    assertThat(customer(id).getFullName()).isEqualTo("محمد العلي");
    assertThat(customer(id).getAddress()).isEqualTo("ماركا");
    assertThat(logs(id)).hasSize(1);
  }

  @Test
  void aRefusedEditShowsThePresentValuesAndIsThenSavedOnPurpose() throws Exception {
    long id = insert("محمد العلي", PHONE);
    // It is about what changed, and not about the phone of another customer
    insert("سارة", "0780000102");
    String seen = seen(id);
    update(id, body("محمد العلي", "0770000107", "ماركا", "null"), seen)
        .andExpect(status().isNoContent());
    String mine = body("محمد", "0780000102", "", "null");

    String refusal =
        update(id, mine, seen)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CUSTOMER_CHANGED"))
            .andExpect(jsonPath("$.data.current.fullName").value("محمد العلي"))
            .andExpect(jsonPath("$.data.current.phone").value("0770000107"))
            .andExpect(jsonPath("$.data.current.address").value("ماركا"))
            .andExpect(jsonPath("$.data.current.updatedAt").value(seen(id)))
            .andReturn()
            .getResponse()
            .getContentAsString();

    String now = JsonPath.read(refusal, "$.data.current.updatedAt");
    update(id, mine, now)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.warning").value("DUPLICATE_PHONE"));
    update(id, body("محمد", "0780000102", "", CONFIRMED), now).andExpect(status().isNoContent());
    assertThat(customer(id).getFullName()).isEqualTo("محمد");
  }

  /** The answer to the first was lost. */
  @Test
  void theSameEditAgainSucceedsAndIsLoggedOnce() throws Exception {
    long id = insert("محمد العلي", PHONE);
    String seen = seen(id);
    for (int i = 0; i < 2; i++) {
      update(id, body("محمد", PHONE, "ماركا", "null"), seen).andExpect(status().isNoContent());
    }
    assertThat(logs(id)).hasSize(1);
  }

  /** None of them changes a field of the form. */
  @Test
  void anInvoiceAPaymentAndTheStatusAreNotAnEdit() throws Exception {
    long id = insert("محمد العلي", PHONE);
    String seen = seen(id);
    pay(id, insertInvoice(id, "SALE", "150"), "150");
    setActive(id, false).andExpect(status().isNoContent());

    update(id, body("محمد", PHONE, "", "null"), seen).andExpect(status().isNoContent());
    assertThat(customer(id).getFullName()).isEqualTo("محمد");
    assertThat(customer(id).isActive()).isFalse();
  }

  @Test
  void anEditWithoutWhatTheUserSawIsMalformed() throws Exception {
    long id = insert("محمد العلي", PHONE);
    update(id, body("محمد", PHONE, "", "null"), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    assertThat(customer(id).getFullName()).isEqualTo("محمد العلي");
  }

  @Test
  void anUnknownCustomerIsNotFound() throws Exception {
    update(-1, body("محمد", PHONE, "", "null"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @ParameterizedTest
  @ValueSource(strings = {"CREATE", "UPDATE", "DEACTIVATE"})
  void withoutItsLogNothingChanges(String action) {
    long id = insert("محمد العلي", PHONE);
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> '%s') NOT VALID"
            .formatted(action));
    try {
      String request = body("سارة", "0780000102", "", "null");
      assertThat(
              catchThrowable(() -> {
                switch (action) {
                  case "CREATE" -> create(request);
                  case "UPDATE" -> update(id, request);
                  default -> setActive(id, false);
                }
              }))
          .isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }

    assertThat(only().getFullName()).isEqualTo("محمد العلي");
    assertThat(only().getPhone()).isEqualTo(PHONE);
    assertThat(only().isActive()).isTrue();
  }

  // ---- status

  @Test
  void aCustomerIsDeactivatedAndActivatedAgain() throws Exception {
    long id = insert("هبة ناصر", PHONE);
    // A second click changes nothing and is not logged
    for (boolean active : new boolean[] {false, false, true, true}) {
      setActive(id, active).andExpect(status().isNoContent()).andExpect(content().string(""));
      assertThat(customer(id).isActive()).isEqualTo(active);
    }
    assertThat(logs(id))
        .containsExactly(
            "DEACTIVATE {\"active\": true} {\"active\": false}",
            "ACTIVATE {\"active\": false} {\"active\": true}");
  }

  /** BR-09 */
  @ParameterizedTest
  @CsvSource({
    "SALE, 0.001, 0.001",
    "SALE, 150, 150.000",
    "OPENING_BALANCE, 40.5, 40.500",
    "OPENING_BALANCE, 12345.678, 12345.678"
  })
  void aCustomerWhoOwesAnythingIsNotDeactivated(String type, String amount, String shown)
      throws Exception {
    long id = insert("محمد العلي", PHONE);
    insertInvoice(id, type, amount);

    setActive(id, false)
        .andExpect(status().isUnprocessableContent())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("CUSTOMER_HAS_BALANCE"))
        .andExpect(
            jsonPath("$.detail").value("لا يمكن إيقاف محمد العلي لأن عليه " + shown + " د.أ"));

    assertThat(customer(id).isActive()).isTrue();
    assertThat(logs(id)).isEmpty();
  }

  /** The balance is what remains, and the customer stays in the list with the paid invoice. */
  @Test
  void aCustomerWhoPaidEverythingIsDeactivatedAndKeepsTheMovements() throws Exception {
    long id = insert("محمد العلي", PHONE);
    long invoice = insertInvoice(id, "SALE", "100");
    jdbc.update(
        "UPDATE invoices SET voided_at = now(), voided_by = ?, void_reason = 'خطأ' WHERE id = ?",
        actor.id(),
        insertInvoice(id, "SALE", "70"));
    pay(id, invoice, "99.999");
    setActive(id, false)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.detail").value("لا يمكن إيقاف محمد العلي لأن عليه 0.001 د.أ"));

    pay(id, invoice, "0.001");
    setActive(id, false).andExpect(status().isNoContent());

    list("محمد", 0)
        .andExpect(jsonPath("$.items[0].active").value(false))
        .andExpect(jsonPath("$.items[0].invoiceCount").value(1))
        .andExpect(jsonPath("$.items[0].remaining").value("0.000"));
    assertThat(count("invoices", id)).isEqualTo(2);
    assertThat(count("payments", id)).isEqualTo(2);
  }

  /** Activating does not ask about the balance. */
  @Test
  void anInactiveCustomerWithADebtIsActivated() throws Exception {
    long id = insert("محمد العلي", PHONE);
    insertInvoice(id, "SALE", "10");
    jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", id);
    setActive(id, true).andExpect(status().isNoContent());
    assertThat(customer(id).isActive()).isTrue();
  }

  /**
   * The invoice is inserted but not committed yet when the request arrives. Without the lock of the
   * customer (false) only the foreign key makes the request wait.
   */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void anInvoiceSavedAtTheSameMomentStopsTheDeactivation(boolean locked) throws Exception {
    long id = insert("محمد العلي", PHONE);
    List<Integer> answers =
        together(
            () -> {
              if (locked) {
                customers.findByIdForUpdate(id).orElseThrow();
              }
              insertInvoice(id, "SALE", "0.001");
            },
            List.of(() -> code(setActive(id, false))));

    assertThat(answers).containsExactly(422);
    assertThat(customer(id).isActive()).isTrue();
    assertThat(logs(id)).isEmpty();
  }

  /** The other order: an invoice that locks the customer first sees the change. */
  @Test
  void anInvoiceThatWaitedForTheDeactivationFindsTheCustomerInactive() throws Exception {
    long id = insert("محمد العلي", PHONE);
    List<Integer> answers =
        together(
            () -> {
              customers.findByIdForUpdate(id).orElseThrow();
              jdbc.update("UPDATE customers SET is_active = false WHERE id = ?", id);
            },
            List.of(() ->
                tx.execute(
                    status -> customers.findByIdForUpdate(id).orElseThrow().isActive() ? 1 : 0)));
    assertThat(answers).containsExactly(0);
  }

  @Test
  void ofTwoDeactivationsAtOnceOneIsLogged() throws Exception {
    long id = insert("محمد العلي", PHONE);
    assertThat(
            together(
                () -> customers.findByIdForUpdate(id).orElseThrow(),
                List.of(() -> code(setActive(id, false)), () -> code(setActive(id, false)))))
        .containsExactly(204, 204);
    assertThat(logs(id)).hasSize(1);
  }

  @Test
  void aStatusRequestWithoutACustomerOrAValueIsRefused() throws Exception {
    setActive(-1, false)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));

    long id = insert("محمد العلي", PHONE);
    for (String body : List.of("{}", "{\"active\": null}")) {
      send(post("/api/customers/{id}/status", id).content(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
    assertThat(customer(id).isActive()).isTrue();
  }

  // ---- helpers

  private long insert(String fullName, String phone) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone) VALUES (?, ?) RETURNING id",
        Long.class,
        fullName,
        phone);
  }

  private long insertInvoice(long customerId, String type, String amount) {
    return jdbc.queryForObject(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        VALUES (gen_random_uuid(), ?, ?, '2026-12-25', ?::numeric, ?) RETURNING id
        """,
        Long.class,
        customerId,
        type,
        amount,
        actor.id());
  }

  private void pay(long customerId, long invoiceId, String amount) {
    jdbc.update(
        """
        WITH payment AS (
          INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
          VALUES (gen_random_uuid(), ?, ?::numeric, 'CASH', '2026-12-25', ?) RETURNING id, amount)
        INSERT INTO payment_allocations (payment_id, invoice_id, amount)
        SELECT id, ?, amount FROM payment
        """,
        customerId,
        amount,
        actor.id(),
        invoiceId);
  }

  private int count(String table, long customerId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE customer_id = ?", Integer.class, customerId);
  }

  private Customer customer(long id) {
    return customers.findById(id).orElseThrow();
  }

  private Customer only() {
    assertThat(customers.findAll()).hasSize(1);
    return customers.findAll().getFirst();
  }

  private ResultActions list(String q, int page) throws Exception {
    return send(get("/api/customers").param("q", q).param("page", "" + page));
  }

  private ResultActions create(String body) throws Exception {
    return send(post("/api/customers").content(body));
  }

  /** From the values as they are now. */
  private ResultActions update(long id, String body) throws Exception {
    return update(id, body, seen(id));
  }

  private ResultActions update(long id, String body, String seen) throws Exception {
    Map<String, Object> edit = new HashMap<>(JsonPath.<Map<String, Object>>read(body, "$"));
    edit.put("updatedAt", seen);
    return send(put("/api/customers/{id}", id).content(new JsonMapper().writeValueAsString(edit)));
  }

  /** The moment that the list gives to the form. */
  private String seen(long id) throws Exception {
    String list = list("", 0).andReturn().getResponse().getContentAsString();
    List<String> found = JsonPath.read(list, "$.items[?(@.id == %d)].updatedAt".formatted(id));
    return found.isEmpty() ? Instant.EPOCH.toString() : found.getFirst();
  }

  private ResultActions setActive(long id, boolean active) throws Exception {
    return send(
        post("/api/customers/{id}/status", id).content("{\"active\": %s}".formatted(active)));
  }

  private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(
        request
            .with(csrf())
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of())))
            .contentType(MediaType.APPLICATION_JSON));
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  /**
   * @param confirmed JSON
   */
  private static String body(String fullName, String phone, String address, String confirmed) {
    JsonMapper json = new JsonMapper();
    return """
    {"fullName": %s, "phone": %s, "address": %s, "confirmed": %s}
    """
        .formatted(
            json.writeValueAsString(fullName),
            json.writeValueAsString(phone),
            json.writeValueAsString(address),
            confirmed);
  }

  /** All the requests wait for the table, in their order, and then go on together. */
  private List<Integer> together(List<Callable<Integer>> requests) throws Exception {
    return together(customers::lockTable, requests);
  }

  /**
   * @param first runs in a transaction that ends only when all the requests wait for it
   */
  private List<Integer> together(Runnable first, List<Callable<Integer>> requests)
      throws Exception {
    List<Future<Integer>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
      tx.executeWithoutResult(status -> {
        first.run();
        for (Callable<Integer> request : requests) {
          answers.add(threads.submit(request));
          waitUntilBlocked(answers.size());
        }
      });
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> answer : answers) {
        statuses.add(answer.get(20, TimeUnit.SECONDS));
      }
      return statuses;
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

  private List<String> logs(long id) {
    return jdbc.query(
        """
        SELECT action, old_values::text, new_values::text FROM audit_logs
        WHERE entity_type = 'CUSTOMER' AND entity_id = ? AND user_id = ?
        ORDER BY id
        """,
        (row, n) -> row.getString(1) + " " + row.getString(2) + " " + row.getString(3),
        id,
        actor.id());
  }
}
