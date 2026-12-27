package com.aljazeera.debts.products;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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

/** The categories (FR-03, BR-24) on a real PostgreSQL. AccessIT tries the permissions. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CategoryIT {

  @Autowired private MockMvc mvc;
  @Autowired private CategoryRepository categories;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private CurrentUser actor;
  private long lastSeeded;

  @BeforeEach
  void oneEditor() {
    long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('categories-' || nextval('invoice_no_seq'), 'hash', 'سارة', 'VIEWER')
            RETURNING id
            """,
            Long.class);
    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", id);
    actor = new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
    lastSeeded = jdbc.queryForObject("SELECT max(id) FROM categories", Long.class);
  }

  /** The other tests with this database expect only the seed. */
  @AfterEach
  void onlyTheSeedStays() {
    jdbc.update("DELETE FROM products WHERE category_id > ?", lastSeeded);
    jdbc.update("DELETE FROM categories WHERE id > ?", lastSeeded);
  }

  // ---- list

  @Test
  void theListShowsEveryCategoryWithAllItsProducts() throws Exception {
    long chargers = insert("شواحن", false);
    long cards = insert("بطاقات ألعاب", true);
    insertProduct(cards, "بطاقة 5", true);
    insertProduct(cards, "بطاقة 10", false);

    String line = "$[?(@.id == %d)]";
    mvc.perform(get("/api/categories").with(authentication(token())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].name").value("أجهزة خلوية"))
        .andExpect(jsonPath("$[0].productCount").value(210))
        .andExpect(jsonPath("$[0].card").value(false))
        .andExpect(jsonPath("$[1].card").value(true))
        .andExpect(jsonPath("$[-2:].name", contains("شواحن", "بطاقات ألعاب")))
        .andExpect(jsonPath(line.formatted(chargers), contains(aMapWithSize(5))))
        .andExpect(jsonPath(line.formatted(chargers) + ".productCount").value(0))
        .andExpect(jsonPath(line.formatted(cards) + ".productCount").value(2));
  }

  @Test
  void theListTakesOneQueryHoweverManyCategories() throws Exception {
    for (int i = 0; i < 5; i++) {
      insertProduct(insert("تصنيف " + i, false), "سلعة " + i, true);
    }
    Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    statistics.setStatisticsEnabled(true);
    try {
      statistics.clear();
      mvc.perform(get("/api/categories").with(authentication(token())))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.length()").value(9));
      assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
    } finally {
      statistics.setStatisticsEnabled(false);
    }
  }

  // ---- create

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aNewCategoryIsSavedAndLogged(boolean card) throws Exception {
    create("  شواحن ", card).andExpect(status().isNoContent()).andExpect(content().string(""));

    Category created = byName("شواحن");
    assertThat(created.isCard()).isEqualTo(card);
    assertThat(logs(created.getId()))
        .containsExactly("CREATE null {\"card\": %s, \"name\": \"شواحن\"}".formatted(card));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"card\": false}                  | اكتب اسم التصنيف",
        "{\"name\": null, \"card\": false}  | اكتب اسم التصنيف",
        "{\"name\": \" \\t \", \"card\": true} | اكتب اسم التصنيف",
        "LONG                               | الاسم 100 حرف على الأكثر",
      })
  void aWrongNameIsRefused(String request, String message) throws Exception {
    String body = request.equals("LONG") ? body("ش".repeat(101), false) : request;
    long id = insert("شواحن", false);
    for (ResultActions answer :
        List.of(
            send(post("/api/categories"), body),
            send(put("/api/categories/{id}", id), withSeen(body, seen(id))))) {
      answer
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
          .andExpect(jsonPath("$.errors").value(aMapWithSize(1)))
          .andExpect(jsonPath("$.errors.name").value(message));
    }
    assertThat(categories.count()).isEqualTo(5);
    assertThat(logs(id)).isEmpty();
  }

  @Test
  void aNameOf100LettersIsAccepted() throws Exception {
    create("ش".repeat(100), false).andExpect(status().isNoContent());
  }

  /** Without it a rename could turn a card category into another one unnoticed. */
  @Test
  void theCardOptionMustBeSent() throws Exception {
    long id = insert("بطاقات ألعاب", true);
    for (ResultActions answer :
        List.of(
            send(post("/api/categories"), "{\"name\": \"شواحن\"}"),
            send(put("/api/categories/{id}", id), withSeen("{\"name\": \"شواحن\"}", seen(id))))) {
      answer
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
    assertThat(category(id).isCard()).isTrue();
  }

  // ---- the name is unique

  @Test
  void aTakenNameIsRefused() throws Exception {
    insert("شواحن", false);
    long other = insert("سماعات", false);
    for (ResultActions answer : List.of(create(" شواحن ", true), update(other, "شواحن", false))) {
      answer
          .andExpect(status().isConflict())
          .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.code").value("CATEGORY_NAME_TAKEN"))
          .andExpect(jsonPath("$.errors.name").value("يوجد تصنيف بهذا الاسم"));
    }
    assertThat(category(other).getName()).isEqualTo("سماعات");
    assertThat(logs(other)).isEmpty();
  }

  @Test
  void ofTwoCategoriesWithOneNameAtOnceOneIsCreated() throws Exception {
    assertThat(
            together(
                categories::lockTable,
                List.of(() -> code(create("شواحن", false)), () -> code(create("شواحن", true)))))
        .containsExactlyInAnyOrder(204, 409);
    assertThat(logs(byName("شواحن").getId())).hasSize(1);
  }

  /** Without the lock of the table each waits for the name of the other, and one gets a 500. */
  @Test
  void twoNamesExchangedAtOnceAreRefusedAndNotBroken() throws Exception {
    long first = insert("شواحن", false);
    long second = insert("سماعات", false);
    assertThat(
            together(
                categories::lockTable,
                List.of(
                    () -> code(update(first, "سماعات", false)),
                    () -> code(update(second, "شواحن", false)))))
        .containsExactly(409, 409);
  }

  // ---- update

  @Test
  void aCategoryWithProductsIsRenamedAndLogged() throws Exception {
    long id = insert("بطاقات ألعاب", true);
    insertProduct(id, "بطاقة 5", true);

    update(id, " بطاقات الألعاب ", true).andExpect(status().isNoContent());
    // A second click
    update(id, "بطاقات الألعاب", true).andExpect(status().isNoContent());

    assertThat(category(id).getName()).isEqualTo("بطاقات الألعاب");
    assertThat(logs(id))
        .containsExactly("UPDATE {\"name\": \"بطاقات ألعاب\"} {\"name\": \"بطاقات الألعاب\"}");
  }

  /** BR-24 */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theCardOptionChangesOnlyWhileTheCategoryIsEmpty(boolean card) throws Exception {
    long id = insert("شواحن", card);
    update(id, "شواحن", !card).andExpect(status().isNoContent());
    assertThat(category(id).isCard()).isEqualTo(!card);
    assertThat(logs(id))
        .containsExactly("UPDATE {\"card\": %s} {\"card\": %s}".formatted(card, !card));

    // Not active, and it still counts
    insertProduct(id, "سلعة", false);
    update(id, "اسم آخر", card)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CATEGORY_NOT_EMPTY"))
        .andExpect(
            jsonPath("$.detail").value("لا يتغير خيار بطاقات الشحن لتصنيف فيه سلع. عدد السلع: 1"));
    assertThat(category(id).isCard()).isEqualTo(!card);
    assertThat(category(id).getName()).isEqualTo("شواحن");
    assertThat(logs(id)).hasSize(1);
  }

  /** #151: both opened the same category. */
  @Test
  void ofTwoEditsAtOnceTheSecondErasesNothing() throws Exception {
    long id = insert("شواحن", false);
    String seen = seen(id);

    List<Integer> answers =
        together(
            categories::lockTable,
            List.of(
                () -> code(update(id, "شواحن سريعة", false, seen)),
                () -> code(update(id, "شواحن", true, seen))));

    assertThat(answers).containsExactlyInAnyOrder(204, 409);
    boolean firstWon = answers.getFirst() == 204;
    assertThat(category(id).getName()).isEqualTo(firstWon ? "شواحن سريعة" : "شواحن");
    assertThat(category(id).isCard()).isEqualTo(!firstWon);
    assertThat(logs(id)).hasSize(1);
  }

  @Test
  void aRefusedEditShowsThePresentValuesAndIsThenSavedOnPurpose() throws Exception {
    long id = insert("شواحن", false);
    String seen = seen(id);
    update(id, "شواحن سريعة", true, seen).andExpect(status().isNoContent());

    update(id, "كوابل", false, seen)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CATEGORY_CHANGED"))
        .andExpect(jsonPath("$.data.current").value(aMapWithSize(3)))
        .andExpect(jsonPath("$.data.current.name").value("شواحن سريعة"))
        .andExpect(jsonPath("$.data.current.card").value(true))
        .andExpect(jsonPath("$.data.current.updatedAt").value(seen(id)));
    assertThat(category(id).getName()).isEqualTo("شواحن سريعة");

    update(id, "كوابل", false).andExpect(status().isNoContent());
    assertThat(category(id).getName()).isEqualTo("كوابل");
  }

  /** The answer to the first was lost. */
  @Test
  void theSameEditAgainSucceedsAndIsLoggedOnce() throws Exception {
    long id = insert("شواحن", false);
    String seen = seen(id);
    for (int i = 0; i < 2; i++) {
      update(id, "كوابل", false, seen).andExpect(status().isNoContent());
    }
    assertThat(logs(id)).hasSize(1);
  }

  @Test
  void anEditWithoutWhatTheUserSawIsMalformed() throws Exception {
    long id = insert("شواحن", false);
    update(id, "كوابل", false, null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    assertThat(category(id).getName()).isEqualTo("شواحن");
  }

  // ---- delete

  @Test
  void anEmptyCategoryIsDeletedAndLogged() throws Exception {
    long id = insert("شواحن", false);
    remove(id).andExpect(status().isNoContent()).andExpect(content().string(""));
    assertThat(categories.findById(id)).isEmpty();
    assertThat(logs(id)).containsExactly("DELETE {\"card\": false, \"name\": \"شواحن\"} null");
  }

  @Test
  void aCategoryWithProductsIsNotDeletedAndSaysHowMany() throws Exception {
    long id = insert("شواحن", false);
    insertProduct(id, "شاحن 1", true);
    insertProduct(id, "شاحن 2", false);
    remove(id)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CATEGORY_NOT_EMPTY"))
        .andExpect(jsonPath("$.detail").value("لا يُحذف تصنيف فيه سلع. عدد السلع: 2"));
    assertThat(categories.findById(id)).isPresent();
    assertThat(logs(id)).isEmpty();
  }

  /** The product is inserted but not committed yet when the request arrives. */
  @ParameterizedTest
  @ValueSource(strings = {"DELETE", "CARD"})
  void aProductAddedAtTheSameMomentStopsTheChange(String change) throws Exception {
    long id = insert("شواحن", false);
    List<Integer> answers =
        together(
            () -> insertProduct(id, "شاحن", true),
            List.of(() -> code(change.equals("DELETE") ? remove(id) : update(id, "شواحن", true))));
    assertThat(answers).containsExactly(422);
    assertThat(category(id).isCard()).isFalse();
    assertThat(logs(id)).isEmpty();
  }

  @Test
  void ofTwoDeletesAtOnceOneFindsNothing() throws Exception {
    long id = insert("شواحن", false);
    assertThat(
            together(
                categories::lockTable, List.of(() -> code(remove(id)), () -> code(remove(id)))))
        .containsExactlyInAnyOrder(204, 404);
    assertThat(logs(id)).hasSize(1);
  }

  @Test
  void anUnknownCategoryIsNotFound() throws Exception {
    for (ResultActions answer : List.of(remove(-1), update(-1, "شواحن", false))) {
      answer
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
    }
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @ParameterizedTest
  @ValueSource(strings = {"CREATE", "UPDATE", "DELETE"})
  void withoutItsLogNothingChanges(String action) throws Exception {
    long id = insert("شواحن", false);
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> '%s') NOT VALID"
            .formatted(action));
    try {
      assertThat(
              catchThrowable(() -> {
                switch (action) {
                  case "CREATE" -> create("سماعات", false);
                  case "UPDATE" -> update(id, "سماعات", true);
                  default -> remove(id);
                }
              }))
          .isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    assertThat(categories.count()).isEqualTo(5);
    assertThat(category(id).getName()).isEqualTo("شواحن");
    assertThat(category(id).isCard()).isFalse();
  }

  // ---- helpers

  private long insert(String name, boolean card) {
    return jdbc.queryForObject(
        "INSERT INTO categories (name, is_card) VALUES (?, ?) RETURNING id",
        Long.class,
        name,
        card);
  }

  private void insertProduct(long categoryId, String name, boolean active) {
    jdbc.update(
        """
        INSERT INTO products (category_id, name, default_price, is_active) VALUES (?, ?, 5.000, ?)
        """,
        categoryId,
        name,
        active);
  }

  /** The requests start while this work is not committed, and go on when it is. */
  private List<Integer> together(Runnable work, List<Callable<Integer>> requests) throws Exception {
    List<Future<Integer>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
      tx.executeWithoutResult(status -> {
        work.run();
        requests.forEach(request -> answers.add(threads.submit(request)));
        waitUntilBlocked(requests.size());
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

  private ResultActions create(String name, boolean card) throws Exception {
    return send(post("/api/categories"), body(name, card));
  }

  private ResultActions update(long id, String name, boolean card) throws Exception {
    return update(id, name, card, seen(id));
  }

  private ResultActions update(long id, String name, boolean card, String seen) throws Exception {
    return send(put("/api/categories/{id}", id), withSeen(body(name, card), seen));
  }

  /** The moment that the list gives to the form. */
  private String seen(long id) throws Exception {
    String list =
        mvc.perform(get("/api/categories").with(authentication(token())))
            .andReturn()
            .getResponse()
            .getContentAsString();
    List<String> found = JsonPath.read(list, "$[?(@.id == %d)].updatedAt".formatted(id));
    return found.isEmpty() ? Instant.EPOCH.toString() : found.getFirst();
  }

  private static String withSeen(String body, String seen) {
    Map<String, Object> edit = new HashMap<>(JsonPath.<Map<String, Object>>read(body, "$"));
    edit.put("updatedAt", seen);
    return new JsonMapper().writeValueAsString(edit);
  }

  private ResultActions remove(long id) throws Exception {
    return mvc.perform(
        delete("/api/categories/{id}", id).with(authentication(token())).with(csrf()));
  }

  private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
    return mvc.perform(
        request
            .with(authentication(token()))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private UsernamePasswordAuthenticationToken token() {
    return UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of());
  }

  private static String body(String name, boolean card) {
    return new JsonMapper().writeValueAsString(new CategoryRequest(name, card, null));
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  private Category category(long id) {
    return categories.findById(id).orElseThrow();
  }

  private Category byName(String name) {
    return categories.findAll().stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow();
  }

  /** What was written about this category by the user of this test. */
  private List<String> logs(long id) {
    return jdbc.query(
        """
        SELECT action, old_values::text, new_values::text FROM audit_logs
        WHERE entity_type = 'CATEGORY' AND entity_id = ? AND user_id = ? ORDER BY id
        """,
        (row, n) -> row.getString(1) + " " + row.getString(2) + " " + row.getString(3),
        id,
        actor.id());
  }
}
