package com.aljazeera.debts.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.users.User;
import com.aljazeera.debts.users.UserRepository;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** Changing the password, and what a temporary one may reach (FR-19), on a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class PasswordChangeIT {

  private static final String TEMPORARY = "Temporary-2026";
  private static final String NEW = "كلمة سر جديدة";
  private static final String WRONG = "Temporary-2025";
  private static final Instant NOW = Instant.parse("2026-12-25T09:30:00Z");

  private static final MovableClock CLOCK = new MovableClock(NOW);

  @TestBean private Clock clock;

  @MockitoSpyBean private PasswordEncoder passwordEncoder;

  @Autowired private MockMvc mvc;
  @Autowired private UserRepository users;
  @Autowired private JdbcTemplate jdbc;

  private long userId;

  static Clock clock() {
    return CLOCK;
  }

  @BeforeEach
  void oneAccountWithATemporaryPassword() {
    CLOCK.now = NOW;
    jdbc.update("DELETE FROM spring_session");
    // The logs of the previous test point to its user and cannot be deleted
    jdbc.update("UPDATE users SET username = 'old-' || id WHERE username = 'sara'");
    String hash = passwordEncoder.encode(TEMPORARY);
    userId = users.save(User.firstAdmin("sara", hash, "سارة", NOW)).getId();
    jdbc.update("UPDATE users SET must_change_password = true WHERE id = ?", userId);
  }

  // ---- changing it

  @Test
  void theNewPasswordReplacesTheTemporaryOne(CapturedOutput output) throws Exception {
    Cookie before = signIn(TEMPORARY);

    Cookie after = changed(before, TEMPORARY, NEW);

    assertThat(sara().isMustChangePassword()).isFalse();
    login(TEMPORARY).andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    signIn(NEW);
    assertThat(passwordLogs())
        .containsExactly("{\"mustChangePassword\": true} {\"mustChangePassword\": false}");
    assertThat(output.getAll())
        .doesNotContain(TEMPORARY, NEW, "$2a$12$", before.getValue(), after.getValue());
  }

  @Test
  void onlyThisSessionStaysOpenAndItsIdChanges() throws Exception {
    Cookie phone = signIn(TEMPORARY);
    Cookie computer = signIn(TEMPORARY);
    Cookie tablet = signIn(TEMPORARY);
    String token = token(computer);

    Cookie renewed = changed(computer, TEMPORARY, NEW);

    assertThat(renewed.getValue()).isNotEqualTo(computer.getValue());
    me(renewed).andExpect(status().isOk()).andExpect(jsonPath("$.mustChangePassword").value(false));
    for (Cookie ended : List.of(phone, tablet, computer)) {
      me(ended).andExpect(status().isUnauthorized());
    }
    // A second tab that already asked for its token can still use it
    mvc.perform(
            post("/api/auth/password")
                .cookie(renewed)
                .header("X-CSRF-TOKEN", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("", "")))
        .andExpect(status().isUnprocessableContent());
    // The next change finds the renewed session, and not a temporary password this time
    changed(renewed, NEW, "Another-2026");
    assertThat(passwordLogs()).hasSize(2).last().isEqualTo("null null");
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "null",
      value = {
        "Wrong-password-1, Long-enough-1, WRONG_PASSWORD, currentPassword, كلمة السر الحالية غير صحيحة",
        "'', Long-enough-1, VALIDATION_FAILED, currentPassword, أدخل كلمة السر الحالية",
        "null, Long-enough-1, VALIDATION_FAILED, currentPassword, أدخل كلمة السر الحالية",
        "Temporary-2026, Temporary-2026, VALIDATION_FAILED, newPassword, اختر كلمة سر مختلفة عن الحالية",
        "Temporary-2026, 123456789, VALIDATION_FAILED, newPassword, كلمة السر 10 أحرف على الأقل",
        "Temporary-2026, null, VALIDATION_FAILED, newPassword, كلمة السر 10 أحرف على الأقل",
      })
  void aRefusalChangesNothing(
      String current, String next, String code, String field, String message) throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    Cookie other = signIn(TEMPORARY);
    String hash = sara().getPasswordHash();

    change(cookie, current, next)
        .andExpect(status().isUnprocessableContent())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value(code))
        .andExpect(jsonPath("$.errors").value(aMapWithSize(1)))
        .andExpect(jsonPath("$.errors." + field).value(message));

    assertThat(sara().getPasswordHash()).isEqualTo(hash);
    assertThat(sara().isMustChangePassword()).isTrue();
    assertThat(sara().getFailedAttempts()).isEqualTo(code.equals("WRONG_PASSWORD") ? 1 : 0);
    assertThat(passwordLogs()).isEmpty();
    me(cookie).andExpect(status().isOk());
    me(other).andExpect(status().isOk());
  }

  @Test
  void aSessionAndATokenAreNeeded() throws Exception {
    mvc.perform(post("/api/auth/password").with(csrf()).contentType("application/json"))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/api/auth/password")
                .cookie(signIn(TEMPORARY))
                .contentType("application/json")
                .content(body(TEMPORARY, NEW)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    assertThat(passwordLogs()).isEmpty();
  }

  @Test
  void theRequestPrintsNothing() {
    assertThat(new PasswordChangeRequest(TEMPORARY, NEW)).hasToString("PasswordChangeRequest[]");
  }

  // ---- at the same time

  @Test
  void ofTwoChangesAtOnceOneIsAccepted() throws Exception {
    List<Cookie> devices = List.of(signIn(TEMPORARY), signIn(TEMPORARY));
    CyclicBarrier start = new CyclicBarrier(2);
    // Both have compared the temporary password before either of them saves
    doAnswer(
            call -> {
              Object hash = call.callRealMethod();
              start.await(20, TimeUnit.SECONDS);
              return hash;
            })
        .when(passwordEncoder)
        .encode(any());

    List<Future<Integer>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
      for (Cookie device : devices) {
        answers.add(
            threads.submit(() ->
                change(device, TEMPORARY, "New-from-" + device.getValue())
                    .andReturn()
                    .getResponse()
                    .getStatus()));
      }
    }

    assertThat(List.of(answers.get(0).get(), answers.get(1).get()))
        .containsExactlyInAnyOrder(204, 422);
    assertThat(passwordLogs()).hasSize(1);
  }

  @Test
  void aLockInTheMeantimeRefusesTheChange() throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    whileHashing(
        """
        UPDATE users SET failed_attempts = 5, locked_until = '2026-12-25T09:45:00Z' WHERE id = ?
        """);

    locked(change(cookie, TEMPORARY, NEW));

    assertThat(sara().isMustChangePassword()).isTrue();
    assertThat(sara().getFailedAttempts()).isEqualTo(5);
  }

  @Test
  void aPasswordSetByAnAdminInTheMeantimeIsKept() throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    whileHashing("UPDATE users SET password_hash = 'set by the admin' WHERE id = ?");

    change(cookie, TEMPORARY, NEW).andExpect(jsonPath("$.code").value("WRONG_PASSWORD"));

    assertThat(sara().getPasswordHash()).isEqualTo("set by the admin");
    assertThat(sara().getFailedAttempts()).isZero();
  }

  @Test
  void aWrongPasswordIsNotCountedAgainstOneSetInTheMeantime() throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    doAnswer(
            call -> {
              jdbc.update("UPDATE users SET password_hash = 'other' WHERE id = ?", userId);
              return false;
            })
        .when(passwordEncoder)
        .matches(any(), any());

    change(cookie, WRONG, NEW).andExpect(jsonPath("$.code").value("WRONG_PASSWORD"));

    assertThat(sara().getFailedAttempts()).isZero();
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogNothingChanges() throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    Cookie other = signIn(TEMPORARY);
    jdbc.execute(
        """
        ALTER TABLE audit_logs
        ADD CONSTRAINT no_logs CHECK (action <> 'PASSWORD_CHANGE') NOT VALID
        """);
    try {
      assertThat(catchThrowable(() -> change(cookie, TEMPORARY, NEW))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }

    assertThat(sara().isMustChangePassword()).isTrue();
    me(other).andExpect(status().isOk());
    signIn(TEMPORARY);
  }

  // ---- the lock, shared with the login

  /** L is a wrong password at login, and C on changing it. */
  @ParameterizedTest
  @ValueSource(strings = {"CCCCC", "LLLLC", "CCCCL", "LCLCC"})
  void theFifthWrongPasswordLocksWhereverItIsTyped(String attempts, CapturedOutput output)
      throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    Cookie other = signIn(TEMPORARY);
    for (char place : attempts.substring(0, 4).toCharArray()) {
      wrong(place, cookie)
          .andExpect(jsonPath("$.code").value(place == 'L' ? "BAD_CREDENTIALS" : "WRONG_PASSWORD"));
    }
    locked(wrong(attempts.charAt(4), cookie));

    // The correct password is refused too, until the last moment, and does not extend the lock
    locked(change(cookie, TEMPORARY, NEW));
    CLOCK.now = NOW.plus(Duration.ofMinutes(15)).minusMillis(1);
    locked(change(cookie, TEMPORARY, NEW));
    locked(change(cookie, WRONG, NEW));
    locked(login(TEMPORARY));
    assertThat(sara().getFailedAttempts()).isEqualTo(5);
    assertThat(lockLogs()).containsExactly("null {\"lockedUntil\": \"2026-12-25T09:45:00Z\"}");
    assertThat(passwordLogs()).isEmpty();
    // The open sessions stay open
    me(cookie).andExpect(status().isOk());
    me(other).andExpect(status().isOk());

    CLOCK.now = NOW.plus(Duration.ofMinutes(15));
    changed(cookie, TEMPORARY, NEW);
    assertThat(sara().getFailedAttempts()).isZero();
    assertThat(sara().getLockedUntil()).isNull();
    assertThat(output.getAll()).doesNotContain(TEMPORARY, WRONG, NEW, "$2a$12$");
  }

  @Test
  void afterALockTheCountStartsAgain() throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    wrongTimes(5, cookie);
    CLOCK.now = NOW.plus(Duration.ofMinutes(15));

    change(cookie, WRONG, NEW).andExpect(jsonPath("$.code").value("WRONG_PASSWORD"));

    assertThat(sara().getFailedAttempts()).isEqualTo(1);
    assertThat(sara().getLockedUntil()).isNull();
  }

  @Test
  void aSuccessInEitherPlaceResetsTheCount() throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    wrongTimes(4, cookie);
    signIn(TEMPORARY);
    assertThat(sara().getFailedAttempts()).isZero();
    wrongTimes(4, cookie);
    changed(cookie, TEMPORARY, NEW);

    assertThat(sara().getFailedAttempts()).isZero();
    login(WRONG).andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    assertThat(lockLogs()).isEmpty();
  }

  @Test
  void wrongPasswordsAtTheSameTimeInBothPlacesAreAllCounted() throws Exception {
    int attempts = 8;
    Cookie cookie = signIn(TEMPORARY);
    CyclicBarrier compared = new CyclicBarrier(attempts);
    // All have compared the password before any of them is counted
    doAnswer(
            call -> {
              Object matches = call.callRealMethod();
              compared.await(20, TimeUnit.SECONDS);
              return matches;
            })
        .when(passwordEncoder)
        .matches(any(), any());

    List<Future<String>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(attempts)) {
      for (int i = 0; i < attempts; i++) {
        char place = i % 2 == 0 ? 'L' : 'C';
        Callable<String> attempt =
            () -> wrong(place, cookie).andReturn().getResponse().getContentAsString();
        answers.add(threads.submit(attempt));
      }
    }

    int locked = 0;
    for (Future<String> answer : answers) {
      locked += answer.get().contains("ACCOUNT_LOCKED") ? 1 : 0;
    }
    assertThat(locked).isEqualTo(attempts - 4);
    assertThat(sara().getFailedAttempts()).isEqualTo(5);
    assertThat(lockLogs()).hasSize(1);
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogThereIsNoLock() throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    wrongTimes(4, cookie);
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> 'LOCK') NOT VALID");
    try {
      assertThat(catchThrowable(() -> change(cookie, WRONG, NEW))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }

    assertThat(sara().getFailedAttempts()).isEqualTo(4);
    assertThat(sara().getLockedUntil()).isNull();
  }

  // ---- what a temporary password reaches

  /** AccessIT tries every endpoint. These are the addresses that have none, and a real login. */
  @ParameterizedTest
  @CsvSource({
    "GET, /api/customers",
    "POST, /api/invoices",
    "GET, /api/products",
    "GET, /api/no-such-endpoint",
    "GET, /api/setup",
    "POST, /api/setup",
    "POST, /api/auth/login",
    "GET, /api/auth/password",
    "GET, /api/auth/me/",
    "DELETE, /api/auth/me"
  })
  void everyOtherAddressIsRefused(String method, String path) throws Exception {
    refused(signIn(TEMPORARY), method, path);
  }

  @Test
  void theOpenAddressesAndThePagesWork() throws Exception {
    Cookie cookie = signIn(TEMPORARY);

    me(cookie).andExpect(status().isOk()).andExpect(jsonPath("$.mustChangePassword").value(true));
    mvc.perform(get("/").cookie(cookie)).andExpect(status().isOk());
    mvc.perform(post("/api/auth/logout").cookie(cookie).header("X-CSRF-TOKEN", token(cookie)))
        .andExpect(status().isNoContent());
    me(cookie).andExpect(status().isUnauthorized());
  }

  @Test
  void theOtherAddressesOpenAfterTheChange() throws Exception {
    Cookie cookie = signIn(TEMPORARY);
    refused(cookie, "GET", "/api/no-such-endpoint");

    Cookie renewed = changed(cookie, TEMPORARY, NEW);

    mvc.perform(get("/api/no-such-endpoint").cookie(renewed)).andExpect(status().isNotFound());
  }

  // ---- helpers

  private ResultActions login(String password) throws Exception {
    return mvc.perform(
        post("/api/auth/login")
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\": \"sara\", \"password\": \"%s\"}".formatted(password)));
  }

  private Cookie signIn(String password) throws Exception {
    return login(password)
        .andExpect(status().isNoContent())
        .andReturn()
        .getResponse()
        .getCookie("SESSION");
  }

  private ResultActions me(Cookie cookie) throws Exception {
    return mvc.perform(get("/api/auth/me").cookie(cookie));
  }

  /** As the frontend does it: a token of the session first, then the request that carries it. */
  private ResultActions change(Cookie cookie, String current, String next) throws Exception {
    return mvc.perform(
        post("/api/auth/password")
            .cookie(cookie)
            .header("X-CSRF-TOKEN", token(cookie))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body(current, next)));
  }

  /** The cookie of the renewed session. */
  private Cookie changed(Cookie cookie, String current, String next) throws Exception {
    Cookie renewed =
        change(cookie, current, next)
            .andExpect(status().isNoContent())
            .andExpect(content().string(""))
            .andReturn()
            .getResponse()
            .getCookie("SESSION");
    assertThat(renewed).isNotNull();
    return renewed;
  }

  private ResultActions wrong(char place, Cookie cookie) throws Exception {
    return place == 'L' ? login(WRONG) : change(cookie, WRONG, NEW);
  }

  private void wrongTimes(int attempts, Cookie cookie) throws Exception {
    for (int attempt = 1; attempt <= attempts; attempt++) {
      change(cookie, WRONG, NEW).andExpect(status().isUnprocessableContent());
    }
  }

  private static void locked(ResultActions answer) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
        .andExpect(
            jsonPath("$.detail").value("الحساب مقفل مؤقتًا بعد 5 محاولات. حاول بعد 15 دقيقة."));
  }

  private void refused(Cookie cookie, String method, String path) throws Exception {
    mvc.perform(
            request(HttpMethod.valueOf(method), path)
                .cookie(cookie)
                .header("X-CSRF-TOKEN", token(cookie)))
        .andExpect(status().isForbidden())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"))
        .andExpect(jsonPath("$.detail").value("غيّر كلمة السر المؤقتة للمتابعة."));
  }

  private String token(Cookie cookie) throws Exception {
    String answer =
        mvc.perform(get("/api/auth/csrf").cookie(cookie))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return new JsonMapper().readTree(answer).get("token").asString();
  }

  private static String body(String current, String next) {
    return "{\"currentPassword\": %s, \"newPassword\": %s}".formatted(json(current), json(next));
  }

  private static String json(String text) {
    return text == null ? "null" : "\"" + text + "\"";
  }

  /** Another request changes the row after the comparison and before the lock. */
  private void whileHashing(String sql) {
    doAnswer(
            call -> {
              reset(passwordEncoder);
              jdbc.update(sql, userId);
              return "new hash";
            })
        .when(passwordEncoder)
        .encode(any());
  }

  private User sara() {
    return users.findById(userId).orElseThrow();
  }

  /** The values before and after, of every change by the user of this test. */
  private List<String> passwordLogs() {
    return logs("PASSWORD_CHANGE");
  }

  private List<String> lockLogs() {
    return logs("LOCK");
  }

  private List<String> logs(String action) {
    return jdbc.query(
        """
        SELECT old_values::text, new_values::text FROM audit_logs
        WHERE action = ? AND entity_type = 'USER'
          AND entity_id = ? AND user_id = entity_id
        ORDER BY id
        """,
        (row, n) -> row.getString(1) + " " + row.getString(2),
        action,
        userId);
  }
}
