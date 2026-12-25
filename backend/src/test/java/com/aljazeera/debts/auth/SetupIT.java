package com.aljazeera.debts.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.users.Role;
import com.aljazeera.debts.users.User;
import com.aljazeera.debts.users.UserRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** The first account, on its own PostgreSQL because every test starts without users. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class SetupIT {

  private static final Instant NOW = Instant.parse("2026-12-25T21:30:00Z");
  private static final String PASSWORD = "Mahal-2026-pass";

  @TestBean private Clock clock;

  @Autowired private MockMvc mvc;
  @Autowired private SetupService setup;
  @Autowired private UserRepository users;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private TransactionTemplate tx;
  @Autowired private JdbcTemplate jdbc;

  static Clock clock() {
    return Clock.fixed(NOW, ClockConfiguration.ZONE);
  }

  @BeforeEach
  void removeUsers() {
    jdbc.update("DELETE FROM users");
  }

  @Test
  void theFirstAccountIsAnAdminWithAPermanentPassword(CapturedOutput output) throws Exception {
    mvc.perform(get("/api/setup"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").value(aMapWithSize(1)))
        .andExpect(jsonPath("$.required").value(true));

    submit(" صاحب المحل ", " Owner ", PASSWORD)
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));

    User admin = users.findByUsername("owner").orElseThrow();
    assertThat(admin.getFullName()).isEqualTo("صاحب المحل");
    assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
    assertThat(admin.isActive()).isTrue();
    assertThat(admin.isMustChangePassword()).isFalse();
    assertThat(admin.getCreatedAt()).isEqualTo(NOW);
    assertThat(admin.getPasswordHash()).startsWith("$2a$12$");
    assertThat(passwordEncoder.matches(PASSWORD, admin.getPasswordHash())).isTrue();
    assertThat(output.getAll()).doesNotContain(PASSWORD, admin.getPasswordHash());
    mvc.perform(get("/api/setup")).andExpect(jsonPath("$.required").value(false));
  }

  @Test
  void theAccountIsRecordedInTheAuditLogWithoutThePassword() throws Exception {
    submit("صاحب المحل", "owner", PASSWORD).andExpect(status().isNoContent());

    Long id = users.findByUsername("owner").orElseThrow().getId();
    Map<String, Object> log =
        jdbc.queryForMap(
            """
            SELECT user_id, action, old_values, new_values::text AS new_values, created_at
            FROM audit_logs WHERE entity_type = 'USER' AND entity_id = ?
            """,
            id);
    assertThat(log)
        .containsEntry("user_id", null)
        .containsEntry("action", "CREATE")
        .containsEntry("old_values", null)
        .containsEntry(
            "new_values",
            "{\"role\": \"ADMIN\", \"active\": true, \"fullName\": \"صاحب المحل\","
                + " \"username\": \"owner\", \"mustChangePassword\": false}");
    assertThat(log.get("created_at")).isEqualTo(Timestamp.from(NOW));
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogTheAccountIsNotSaved() {
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> 'CREATE') NOT VALID");
    try {
      assertThatThrownBy(() -> setup.createFirstAdmin(request("owner")))
          .isInstanceOf(DataIntegrityViolationException.class);
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }

    assertThat(users.count()).isZero();
  }

  /** TC-29. Any user closes the setup, even one that is not an active ADMIN. */
  @Test
  void itIsRefusedOnceAUserExists() throws Exception {
    users.save(new User("viewer", "hash", "موظف", Role.VIEWER, NOW));
    jdbc.update("UPDATE users SET is_active = false");

    mvc.perform(get("/api/setup")).andExpect(jsonPath("$.required").value(false));
    submit("صاحب المحل", "owner", PASSWORD)
        .andExpect(status().isConflict())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(409))
        .andExpect(jsonPath("$.code").value("SETUP_DONE"))
        .andExpect(jsonPath("$.detail").value("تم إعداد النظام سابقًا. سجّل الدخول بحسابك."))
        .andExpect(jsonPath("$.errors").doesNotExist());
    // Refused before anything about the fields is said
    submit("", "", "").andExpect(status().isConflict());

    assertThat(users.count()).isEqualTo(1);
  }

  /** The second request must wait for the first one in the database, not only fail fast. */
  @Test
  void aSecondRequestWaitsForTheFirstAndIsRefused() throws Exception {
    CountDownLatch created = new CountDownLatch(1);
    CountDownLatch commit = new CountDownLatch(1);
    try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
      Future<?> first =
          threads.submit(() ->
              tx.executeWithoutResult(status -> {
                setup.createFirstAdmin(request("first"));
                created.countDown();
                await(commit);
              }));
      try {
        await(created);
        CompletableFuture<Void> second =
            CompletableFuture.runAsync(() -> setup.createFirstAdmin(request("second")), threads);
        waitUntilBlockedOnUsers();
        assertThat(second).isNotDone();
        commit.countDown();

        assertThatThrownBy(() -> second.get(20, TimeUnit.SECONDS))
            .cause()
            .isInstanceOfSatisfying(
                ApiException.class, e -> assertThat(e.getCode()).isEqualTo("SETUP_DONE"));
        first.get(20, TimeUnit.SECONDS);
      } finally {
        commit.countDown();
      }
    }

    assertThat(users.findAll()).extracting(User::getUsername).containsExactly("first");
  }

  @Test
  void manyRequestsAtOnceCreateOneAccount() throws Exception {
    int requests = 8;
    long logsBefore = createdUserLogs();
    CyclicBarrier start = new CyclicBarrier(requests);
    List<Future<Integer>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(requests)) {
      for (int i = 0; i < requests; i++) {
        String username = "owner" + i;
        answers.add(
            threads.submit(() -> {
              start.await(20, TimeUnit.SECONDS);
              return submit("صاحب المحل", username, PASSWORD).andReturn().getResponse().getStatus();
            }));
      }
    }

    List<Integer> statuses = new ArrayList<>();
    for (Future<Integer> answer : answers) {
      statuses.add(answer.get());
    }
    assertThat(statuses).containsOnlyOnce(204).filteredOn(s -> s != 204).containsOnly(409);
    assertThat(users.count()).isEqualTo(1);
    assertThat(createdUserLogs() - logsBefore).isEqualTo(1);
  }

  @Test
  void everyWrongFieldIsReportedAtOnce() throws Exception {
    submit(" ", "صاحب", "123456789")
        .andExpect(status().isUnprocessableContent())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("راجع الحقول المحددة ثم حاول مرة أخرى."))
        .andExpect(jsonPath("$.errors").value(aMapWithSize(3)))
        .andExpect(jsonPath("$.errors.fullName").value("اكتب الاسم"))
        .andExpect(
            jsonPath("$.errors.username")
                .value("اسم المستخدم من 3 إلى 30 حرفًا إنجليزيًا أو رقمًا"))
        .andExpect(jsonPath("$.errors.password").value("كلمة السر 10 أحرف على الأقل"));
    send("{}").andExpect(jsonPath("$.errors").value(aMapWithSize(3)));

    assertThat(users.count()).isZero();
  }

  @Test
  void aPasswordBeyondTheLimitOfBcryptIsRefusedAndNotCut() throws Exception {
    submit("صاحب المحل", "owner", "س".repeat(37))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors").value(aMapWithSize(1)))
        .andExpect(jsonPath("$.errors.password").isNotEmpty());
    submit("صاحب المحل", "owner", "س".repeat(36)).andExpect(status().isNoContent());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "null", "{\"password\": Mahal-2026-pass}", "[]"})
  void anUnreadableBodyIsRefusedWithoutRepeatingIt(String body) throws Exception {
    send(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
        .andExpect(jsonPath("$.detail").value("صيغة البيانات المرسلة غير صحيحة."));
  }

  @Test
  void theRequestDoesNotPrintThePassword() {
    assertThat(request("owner").toString()).contains("owner").doesNotContain(PASSWORD);
  }

  private static SetupRequest request(String username) {
    return new SetupRequest("صاحب المحل", username, PASSWORD);
  }

  private ResultActions submit(String fullName, String username, String password) throws Exception {
    return send(
        "{\"fullName\": \"%s\", \"username\": \"%s\", \"password\": \"%s\"}"
            .formatted(fullName, username, password));
  }

  private ResultActions send(String body) throws Exception {
    return mvc.perform(
        post("/api/setup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private long createdUserLogs() {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE entity_type = 'USER' AND action = 'CREATE'",
        Long.class);
  }

  private void waitUntilBlockedOnUsers() throws InterruptedException {
    Instant limit = Instant.now().plus(Duration.ofSeconds(20));
    while (jdbc.queryForObject(
            "SELECT count(*) FROM pg_locks WHERE relation = 'users'::regclass AND NOT granted",
            Integer.class)
        == 0) {
      assertThat(Instant.now()).as("the second request never waited").isBefore(limit);
      Thread.sleep(20);
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }
}
