package com.aljazeera.debts.products;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** The names of the brands (FR-24) on a real PostgreSQL. AccessIT tries every role. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BrandNamesIT {

  private static final String PATH = "/api/brand-names";

  @Autowired private MockMvc mvc;
  @Autowired private BrandNamesRepository brandNames;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser actor;
  private long lastProduct;
  private long lastBrand;
  private Map<String, Object> samsung;

  @BeforeEach
  void oneAdmin() {
    long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('brands-' || nextval('invoice_no_seq'), 'hash', 'سارة', 'VIEWER')
            RETURNING id
            """,
            Long.class);
    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", id);
    actor = new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
    lastBrand = jdbc.queryForObject("SELECT max(id) FROM brand_names", Long.class);
    samsung = jdbc.queryForMap("SELECT names, version FROM brand_names WHERE brand = 'Samsung'");
  }

  /** The other tests with this database expect the migration. */
  @AfterEach
  void theFirstNamesComeBack() {
    jdbc.update("DELETE FROM products WHERE id > ?", lastProduct);
    jdbc.update("DELETE FROM brand_names WHERE id > ?", lastBrand);
    jdbc.update("UPDATE products SET brand = 'Umniah' WHERE brand = 'Moved'");
    jdbc.update(
        "UPDATE brand_names SET names = ?, version = ? WHERE brand = 'Samsung'",
        samsung.get("names"),
        samsung.get("version"));
  }

  // ---- the list

  @Test
  void theListStartsWithTheNamesOfThePrototype() throws Exception {
    assertThat(jdbc.queryForList("SELECT brand || ': ' || names FROM brand_names", String.class))
        .containsExactlyInAnyOrder(
            "Apple: ابل، ايفون",
            "Samsung: سامسونج، جالكسي",
            "Xiaomi: شاومي، ريدمي",
            "Honor: هونر",
            "Oppo: اوبو",
            "Realme: ريلمي",
            "Tecno: تكنو",
            "Infinix: انفنكس",
            "Zain: زين",
            "Orange: اورنج، أورانج",
            "Umniah: امنية");
    list()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(11))
        .andExpect(jsonPath("$[0]").value(aMapWithSize(4)))
        .andExpect(jsonPath("$[0].brand").value("Apple"))
        .andExpect(jsonPath("$[0].names").value("ابل، ايفون"))
        .andExpect(jsonPath("$[0].version").value(1))
        .andExpect(jsonPath("$[0].used").value(true));
  }

  @Test
  void aBrandOfANewProductAppearsByItselfAndItsNameWorksAtOnce() throws Exception {
    insert("QX9 one", "OnePlus");
    insert("QX9 two", "ONEPLUS");
    insert("QX9 three", "OnePlus");
    insert("QX9 four", null);
    list()
        .andExpect(jsonPath("$.length()").value(12))
        .andExpect(jsonPath("$[?(@.brand == 'OnePlus')].names", contains("")))
        .andExpect(jsonPath("$[?(@.brand == 'OnePlus')].version", contains(0)))
        .andExpect(jsonPath("$[?(@.brand == 'OnePlus')].used", contains(true)));
    assertThat(found("بلس")).isEmpty();
    // Still by its own name
    assertThat(found("QX9 oneplus")).hasSize(3);

    save(change("OnePlus", " ون   بلس ,وان بلس;  ، ون بلس", 0))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.brand == 'OnePlus')].names", contains("ون بلس، وان بلس")))
        .andExpect(jsonPath("$[?(@.brand == 'OnePlus')].version", contains(1)));

    for (String q : List.of("بلس", "ون بلس", "وان", "بلس qx9 ون")) {
      assertThat(found(q)).as(q).containsExactly("QX9 one", "QX9 two", "QX9 three");
    }
    assertThat(found("لس")).isEmpty();
    assertThat(logs())
        .containsExactly(
            "UPDATE BRAND {\"searchNames\": null} {\"searchNames\": \"ون بلس، وان بلس\"}");
  }

  @Test
  void theNamesOfABrandWithoutProductsAreKept() throws Exception {
    jdbc.update("UPDATE products SET brand = 'Moved' WHERE brand = 'Umniah'");
    list()
        .andExpect(jsonPath("$[11].brand").value("Umniah"))
        .andExpect(jsonPath("$[11].names").value("امنية"))
        .andExpect(jsonPath("$[11].used").value(false));
    insert("QX9 back", "umniah");
    assertThat(found("qx9 أمنيه")).containsExactly("QX9 back");
    list().andExpect(jsonPath("$[?(@.brand == 'umniah')].names", contains("امنية")));
  }

  // ---- a change

  @Test
  void namesAreReplacedAndTakenAway() throws Exception {
    insert("QX9", "samsung");
    save(change("SAMSUNG", "سامسونغ", version())).andExpect(status().isOk());
    assertThat(found("qx9 سامسونغ")).containsExactly("QX9");
    assertThat(found("qx9 جالكسي")).isEmpty();

    save(change("Samsung", " ، ", version()))
        .andExpect(jsonPath("$[?(@.brand == 'Samsung')].names", contains("")));
    assertThat(found("qx9 سامسونغ")).isEmpty();
    assertThat(found("qx9 samsung")).containsExactly("QX9");
    assertThat(logs())
        .containsExactly(
            "UPDATE BRAND {\"searchNames\": \"سامسونج، جالكسي\"} {\"searchNames\": \"سامسونغ\"}",
            "UPDATE BRAND {\"searchNames\": \"سامسونغ\"} {\"searchNames\": null}");
  }

  @Test
  void aNameOfTwoBrandsFindsBoth() throws Exception {
    insert("QX9 a", "Samsung");
    insert("QX9 b", "Poco");
    insert("QX9 c", "Apple");
    save(change("Poco", "جالكسي، بوكو", 0)).andExpect(status().isOk());
    assertThat(found("qx9 جالكسي")).containsExactly("QX9 a", "QX9 b");
    assertThat(found("qx9 بوكو")).containsExactly("QX9 b");
  }

  @Test
  void aSaveThatChangesNothingWritesNothing() throws Exception {
    int before = version();
    // Also after a lost answer, whatever the version
    save(change("Samsung", "سامسونج ، جالكسي", 77)).andExpect(status().isOk());
    assertThat(version()).isEqualTo(before);
    assertThat(logs()).isEmpty();
  }

  @Test
  void theLogShowsAndFindsTheBrand() throws Exception {
    save(change("Samsung", "سامسونغ", version())).andExpect(status().isOk());
    for (String q : List.of("سامسونغ", "جالكسي", "samsung")) {
      mvc.perform(
              get("/api/audit-logs")
                  .param("q", q)
                  .param("userId", "" + actor.id())
                  .with(authentication(token())))
          .andExpect(jsonPath("$.total").value(1))
          .andExpect(jsonPath("$.items[0].entityType").value("BRAND"))
          .andExpect(jsonPath("$.items[0].subject.name").value("Samsung"));
    }
  }

  // ---- refusals

  @Test
  void tooManyOrTooLongNamesAreRefusedAndNothingIsSaved() throws Exception {
    String ten = IntStream.range(0, 10).mapToObj(i -> "" + i).collect(Collectors.joining("،"));
    save(
            change("Samsung", "سامسونغ", version()),
            change("Apple", ten + "،x", 1),
            change("Honor", "م".repeat(51), 1))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors.length()").value(2))
        .andExpect(jsonPath("$.errors['brands[1].names']").value("10 أسماء على الأكثر لكل شركة"))
        .andExpect(
            jsonPath("$.errors['brands[2].names']")
                .value("كل اسم 50 حرفًا على الأكثر. افصل بين الأسماء بفاصلة"));
    nothingChanged();
  }

  @Test
  void theLongestNamesFit() throws Exception {
    String names =
        IntStream.range(0, 10).mapToObj(i -> i + "م".repeat(49)).collect(Collectors.joining("، "));
    save(change("Samsung", names, version())).andExpect(status().isOk());
    assertThat(names()).isEqualTo(names).hasSize(518);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"brands\": [null]}",
        "{\"brands\": [{\"brand\": \"Samsung\", \"names\": \"x\"}]}",
        "{\"brands\": [{\"names\": \"x\", \"version\": 1}]}",
      })
  void aBrokenRequestIsRefused(String body) throws Exception {
    send(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    nothingChanged();
  }

  /** AccessIT tries every role without the controller. */
  @Test
  void onlyAnAdminReadsAndChangesThem() throws Exception {
    String body = json(change("Samsung", "x", version()));
    for (CurrentUser user :
        List.of(
            new CurrentUser(actor.id(), "sara", "سارة", Role.VIEWER, false, List.of()),
            new CurrentUser(
                actor.id(),
                "sara",
                "سارة",
                Role.CUSTOM,
                false,
                List.of("PRODUCTS:view", "PRODUCTS:create", "PRODUCTS:edit")))) {
      actor = user;
      list().andExpect(status().isForbidden());
      send(body).andExpect(status().isForbidden());
    }
    nothingChanged();
  }

  // ---- two admins

  @Test
  void aChangeOfOldNamesIsRefusedWithAllItsBrands() throws Exception {
    int seen = version();
    save(change("Samsung", "سامسونغ", seen)).andExpect(status().isOk());
    insert("QX9", "Poco");
    save(change("Poco", "بوكو", 0), change("Samsung", "سام", seen))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("BRAND_NAMES_CHANGED"));
    assertThat(names()).isEqualTo("سامسونغ");
    assertThat(found("بوكو")).isEmpty();
    assertThat(logs()).hasSize(1);
  }

  @Test
  void aBrandThatNobodyUsesIsRefused() throws Exception {
    save(change("Nothing", "ناثنج", 0)).andExpect(status().isConflict());
    list().andExpect(jsonPath("$.length()").value(11));
    assertThat(logs()).isEmpty();
  }

  /** The brand has no row to lock yet. */
  @Test
  void ofTwoFirstNamesAtOnceOneIsSaved() throws Exception {
    insert("QX9", "Poco");
    List<Future<Integer>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
      tx.executeWithoutResult(status -> {
        brandNames.lockTable();
        for (String name : List.of("بوكو", "poko")) {
          answers.add(
              threads.submit(
                  () -> save(change("Poco", name, 0)).andReturn().getResponse().getStatus()));
        }
        waitUntilBlocked();
      });
      assertThat(
              List.of(
                  answers.get(0).get(20, TimeUnit.SECONDS),
                  answers.get(1).get(20, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(200, 409);
    }
    assertThat(logs()).hasSize(1);
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogNothingChanges() {
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (entity_type <> 'BRAND') NOT VALID");
    try {
      assertThat(catchThrowable(() -> save(change("Samsung", "x", version())))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    nothingChanged();
  }

  // ---- helpers

  private void nothingChanged() {
    assertThat(names()).isEqualTo("سامسونج، جالكسي");
    assertThat(version()).isEqualTo(samsung.get("version"));
    assertThat(logs()).isEmpty();
  }

  private static Map<String, Object> change(String brand, String names, int version) {
    Map<String, Object> change = new HashMap<>();
    change.put("brand", brand);
    change.put("names", names);
    change.put("version", version);
    return change;
  }

  private ResultActions list() throws Exception {
    return mvc.perform(get(PATH).with(authentication(token())));
  }

  @SafeVarargs
  private ResultActions save(Map<String, Object>... changes) throws Exception {
    return send(json(changes));
  }

  @SafeVarargs
  private static String json(Map<String, Object>... changes) {
    return new JsonMapper().writeValueAsString(Map.of("brands", Arrays.asList(changes)));
  }

  private ResultActions send(String body) throws Exception {
    return mvc.perform(
        put(PATH)
            .with(authentication(token()))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  /** The names of the products, the same in both searches. */
  private List<String> found(String q) throws Exception {
    List<String> list = found("/api/products", q);
    assertThat(found("/api/invoices/products", q)).isEqualTo(list);
    return list;
  }

  private List<String> found(String path, String q) throws Exception {
    String answer =
        mvc.perform(get(path).param("q", q).param("size", "100").with(authentication(token())))
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(answer, "$.items[*].name");
  }

  private UsernamePasswordAuthenticationToken token() {
    return UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of());
  }

  private void insert(String name, String brand) {
    jdbc.update(
        """
        INSERT INTO products (category_id, name, brand, default_price)
        SELECT min(id), ?, ?, 5 FROM categories
        """,
        name,
        brand);
  }

  private String names() {
    return jdbc.queryForObject(
        "SELECT names FROM brand_names WHERE brand = 'Samsung'", String.class);
  }

  private int version() {
    return jdbc.queryForObject(
        "SELECT version FROM brand_names WHERE brand = 'Samsung'", Integer.class);
  }

  private List<String> logs() {
    return jdbc.queryForList(
        """
        SELECT concat_ws(' ', action, entity_type, old_values, new_values) FROM audit_logs
        WHERE user_id = ? ORDER BY id
        """,
        String.class,
        actor.id());
  }

  private void waitUntilBlocked() {
    long end = System.nanoTime() + Duration.ofSeconds(20).toNanos();
    while (jdbc.queryForObject(
            "SELECT count(*) FROM pg_locks WHERE NOT granted AND relation = 'brand_names'::regclass",
            Integer.class)
        < 2) {
      assertThat(System.nanoTime()).isLessThan(end);
      Thread.onSpinWait();
    }
  }
}
