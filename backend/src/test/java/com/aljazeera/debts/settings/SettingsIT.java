package com.aljazeera.debts.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** The shop settings (FR-21) on a real PostgreSQL. AccessIT tries the permissions. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SettingsIT {

  private static final String DEFAULTS = "الجزيرة موبيل|null|null|30|23:00:00|30";

  @Autowired private MockMvc mvc;
  @Autowired private SettingsRepository settings;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;

  private CurrentUser actor;

  @BeforeEach
  void oneAdmin() {
    long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('settings-' || nextval('invoice_no_seq'), 'hash', 'سارة', 'VIEWER')
            RETURNING id
            """,
            Long.class);
    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", id);
    actor = new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
  }

  /** The other tests with this database expect the first migration. */
  @AfterEach
  void theDefaultsComeBack() {
    jdbc.update(
        """
        UPDATE settings SET shop_name = 'الجزيرة موبيل', shop_phone = NULL, shop_address = NULL,
          late_days = 30, backup_time = '23:00', backup_keep = 30
        """);
  }

  @Test
  void thePageGetsAllTheSettings() throws Exception {
    mvc.perform(get("/api/settings").with(authentication(token())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").value(aMapWithSize(7)))
        .andExpect(jsonPath("$.shopName").value("الجزيرة موبيل"))
        .andExpect(jsonPath("$.shopPhone").isEmpty())
        .andExpect(jsonPath("$.shopAddress").isEmpty())
        .andExpect(jsonPath("$.lateDays").value(30))
        .andExpect(jsonPath("$.backupTime").value("23:00"))
        .andExpect(jsonPath("$.backupKeep").value(30))
        .andExpect(jsonPath("$.updatedAt").value(seen()));
  }

  @Test
  void aChangeIsCleanedSavedAndLogged() throws Exception {
    jdbc.update("UPDATE settings SET backup_time = '21:30', backup_keep = 7");
    save(body(" الجزيرة   للموبايل ", "٠٦ ٥٠٠ ٠١٠١", " عمّان، شارع  الاختبار ", "٤٥"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.shopName").value("الجزيرة للموبايل"))
        .andExpect(jsonPath("$.shopPhone").value("065000101"))
        .andExpect(jsonPath("$.shopAddress").value("عمّان، شارع الاختبار"))
        .andExpect(jsonPath("$.lateDays").value(45))
        .andExpect(jsonPath("$.updatedAt").value(seen()));

    assertThat(row()).isEqualTo("الجزيرة للموبايل|065000101|عمّان، شارع الاختبار|45|21:30:00|7");
    assertThat(logs())
        .containsExactly(
            "UPDATE 1 {\"lateDays\": 30, \"shopName\": \"الجزيرة موبيل\", \"shopPhone\": null,"
                + " \"shopAddress\": null} {\"lateDays\": 45, \"shopName\": \"الجزيرة للموبايل\","
                + " \"shopPhone\": \"065000101\", \"shopAddress\": \"عمّان، شارع الاختبار\"}");
  }

  @Test
  void onlyTheChangedFieldIsLogged() throws Exception {
    save(body("الجزيرة موبيل", null, null, 45)).andExpect(status().isOk());
    assertThat(logs()).containsExactly("UPDATE 1 {\"lateDays\": 30} {\"lateDays\": 45}");
  }

  /** The answer of a save is enough for the next one, without reading the settings again. */
  @Test
  void theAnswerAllowsTheNextChange() throws Exception {
    String answer =
        save(body("الجزيرة موبيل", "0790000103", "عمّان", 45))
            .andReturn()
            .getResponse()
            .getContentAsString();
    Map<String, Object> next = body("الجزيرة موبيل", " ", "", 45);
    next.put("updatedAt", JsonPath.read(answer, "$.updatedAt"));

    save(next)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.shopPhone").isEmpty())
        .andExpect(jsonPath("$.shopAddress").isEmpty());
    assertThat(row()).isEqualTo("الجزيرة موبيل|null|null|45|23:00:00|30");
  }

  @Test
  void aSaveThatChangesNothingWritesNothing() throws Exception {
    String before = seen();
    save(body(" الجزيرة موبيل ", "", " ", "30"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.updatedAt").value(before));
    assertThat(seen()).isEqualTo(before);
    assertThat(logs()).isEmpty();
  }

  // ---- refusals

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "shopName    | ' '         | اكتب اسم المحل",
        "shopPhone   | 12345       | أدخل رقم هاتف صحيح",
        "lateDays    | 0           | أدخل عدد أيام صحيحًا أكبر من صفر",
        "lateDays    | 1.5         | أدخل عدد أيام صحيحًا أكبر من صفر",
        "lateDays    | 2147483648  | أدخل عدد أيام صحيحًا أكبر من صفر",
        "lateDays    |             | أدخل عدد أيام صحيحًا أكبر من صفر",
      })
  void aWrongFieldIsRefused(String field, String value, String message) throws Exception {
    Map<String, Object> body = body("اسم آخر", "0790000103", "عمّان", 45);
    body.put(field, value);
    save(body)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors").value(aMapWithSize(1)))
        .andExpect(jsonPath("$.errors." + field).value(message));
    nothingChanged();
  }

  @Test
  void allTheWrongFieldsAreToldTogether() throws Exception {
    save(body("م".repeat(101), "1", "ع".repeat(201), -1))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors").value(aMapWithSize(4)));
    nothingChanged();
  }

  /** A JSON number is not cut to a whole one either. */
  @Test
  void aFractionOfADayIsRefusedAsANumberToo() throws Exception {
    save(body("الجزيرة موبيل", null, null, 1.5)).andExpect(status().isUnprocessableContent());
    nothingChanged();
  }

  @Test
  void theTimeOfTheSeenSettingsMustBeSent() throws Exception {
    Map<String, Object> body = body("اسم آخر", null, null, 45);
    body.remove("updatedAt");
    save(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    nothingChanged();
  }

  // ---- the daily backup

  @Test
  void theBackupSettingsAreSavedAndLoggedAlone() throws Exception {
    Map<String, Object> body = body("الجزيرة موبيل", null, null, 30);
    body.put("backupTime", "21:30");
    body.put("backupKeep", "٤٥");
    save(body)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.backupTime").value("21:30"))
        .andExpect(jsonPath("$.backupKeep").value(45));

    assertThat(row()).endsWith("|30|21:30:00|45");
    assertThat(logs())
        .containsExactly(
            "UPDATE 1 {\"backupKeep\": 30, \"backupTime\": \"23:00\"}"
                + " {\"backupKeep\": 45, \"backupTime\": \"21:30\"}");
  }

  /** A page of an older version sends neither. Nothing is guessed for it. */
  @Test
  void withoutTheBackupSettingsNothingIsSaved() throws Exception {
    Map<String, Object> body = body("اسم آخر", null, null, 45);
    body.remove("backupTime");
    body.remove("backupKeep");
    save(body)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors").value(aMapWithSize(2)))
        .andExpect(jsonPath("$.errors.backupTime").value("اختر وقت النسخة اليومية"))
        .andExpect(jsonPath("$.errors.backupKeep").value("أدخل عدد نسخ صحيحًا أكبر من صفر"));
    nothingChanged();
  }

  // ---- two admins

  @Test
  void aChangeOfOldSettingsIsRefusedAndKeepsTheFirst() throws Exception {
    Map<String, Object> first = body("الجزيرة موبيل", null, null, 45);
    Map<String, Object> second = body("الجزيرة موبيل", "0790000103", null, 30);
    save(first).andExpect(status().isOk());
    save(second)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SETTINGS_CHANGED"));

    assertThat(row()).isEqualTo("الجزيرة موبيل|null|null|45|23:00:00|30");
    // The answer was lost and the page sends it again
    save(first).andExpect(status().isOk()).andExpect(jsonPath("$.updatedAt").value(seen()));
    assertThat(logs()).hasSize(1);
  }

  @Test
  void ofTwoChangesAtOnceOneIsSaved() throws Exception {
    List<Map<String, Object>> bodies =
        List.of(
            body("الجزيرة موبيل", null, null, 45), body("الجزيرة موبيل", "0790000103", null, 30));
    List<Future<Integer>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
      tx.executeWithoutResult(status -> {
        settings.currentForUpdate();
        bodies.forEach(body ->
            answers.add(threads.submit(() -> save(body).andReturn().getResponse().getStatus())));
        waitUntilBlocked(2);
      });
      assertThat(
              List.of(
                  answers.get(0).get(20, TimeUnit.SECONDS),
                  answers.get(1).get(20, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(200, 409);
    }
    assertThat(logs()).hasSize(1);
    assertThat(row())
        .isIn(
            "الجزيرة موبيل|null|null|45|23:00:00|30",
            "الجزيرة موبيل|0790000103|null|30|23:00:00|30");
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogNothingChanges() {
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (entity_type <> 'SETTINGS') NOT VALID");
    try {
      assertThat(catchThrowable(() -> save(body("اسم آخر", null, null, 45)))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    nothingChanged();
  }

  // ---- helpers

  private void nothingChanged() {
    assertThat(row()).isEqualTo(DEFAULTS);
    assertThat(logs()).isEmpty();
  }

  /** As the page would send it now. */
  private Map<String, Object> body(String name, String phone, String address, Object lateDays) {
    Map<String, Object> body = new HashMap<>();
    body.put("shopName", name);
    body.put("shopPhone", phone);
    body.put("shopAddress", address);
    body.put("lateDays", lateDays);
    body.put("backupTime", settings.current().getBackupTime().toString());
    body.put("backupKeep", settings.current().getBackupKeep());
    body.put("updatedAt", seen());
    return body;
  }

  private String seen() {
    return settings.current().getUpdatedAt().toString();
  }

  private ResultActions save(Map<String, Object> body) throws Exception {
    return mvc.perform(
        put("/api/settings")
            .with(authentication(token()))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(new JsonMapper().writeValueAsString(body)));
  }

  private UsernamePasswordAuthenticationToken token() {
    return UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of());
  }

  private String row() {
    return jdbc.queryForObject(
        """
        SELECT concat_ws('|', shop_name, coalesce(shop_phone, 'null'),
          coalesce(shop_address, 'null'), late_days, backup_time, backup_keep) FROM settings
        """,
        String.class);
  }

  /** What was written about the settings by the user of this test. */
  private List<String> logs() {
    return jdbc.query(
        """
        SELECT action, entity_id, old_values::text, new_values::text FROM audit_logs
        WHERE entity_type = 'SETTINGS' AND user_id = ? ORDER BY id
        """,
        (row, n) ->
            row.getString(1)
                + " "
                + row.getLong(2)
                + " "
                + row.getString(3)
                + " "
                + row.getString(4),
        actor.id());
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
