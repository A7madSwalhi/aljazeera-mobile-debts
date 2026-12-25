package com.aljazeera.debts.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.users.Role;
import com.aljazeera.debts.users.User;
import com.aljazeera.debts.users.UserRepository;
import jakarta.servlet.http.Cookie;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** Login, lock, session and logout (UC-01) on a PostgreSQL that holds one account. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class LoginIT {

  private static final Instant NOW = Instant.parse("2026-12-25T09:30:00Z");
  private static final String PASSWORD = "Mahal-2026-pass";
  private static final String WRONG = "Mahal-2025-pass";

  private static final MovableClock CLOCK = new MovableClock();

  @TestBean private Clock clock;
  @MockitoSpyBean private PasswordEncoder passwordEncoder;

  @LocalServerPort private int port;
  @Autowired private MockMvc mvc;
  @Autowired private UserRepository users;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private FindByIndexNameSessionRepository<?> sessions;

  private long userId;
  private long lastLogBefore;

  static Clock clock() {
    return CLOCK;
  }

  @BeforeEach
  void oneAccount() {
    CLOCK.now = NOW;
    jdbc.update("DELETE FROM spring_session");
    // The logs of the previous test point to its user and cannot be deleted
    jdbc.update("UPDATE users SET username = 'old-' || id WHERE username = 'owner'");
    String hash = passwordEncoder.encode(PASSWORD);
    userId = users.save(User.firstAdmin("owner", hash, "صاحب المحل", NOW)).getId();
    lastLogBefore = jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM audit_logs", Long.class);
    clearInvocations(passwordEncoder);
  }

  // ---- signing in

  @Test
  void aCorrectPasswordOpensASessionInTheDatabase(CapturedOutput output) throws Exception {
    Cookie cookie = signIn(" Owner ", PASSWORD);

    mvc.perform(get("/api/auth/me").cookie(cookie))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").value(aMapWithSize(6)))
        .andExpect(jsonPath("$.id").value(userId))
        .andExpect(jsonPath("$.username").value("owner"))
        .andExpect(jsonPath("$.fullName").value("صاحب المحل"))
        .andExpect(jsonPath("$.role").value("ADMIN"))
        .andExpect(jsonPath("$.mustChangePassword").value(false))
        .andExpect(jsonPath("$.permissions").isEmpty());
    assertThat(jdbc.queryForMap("SELECT principal_name, max_inactive_interval FROM spring_session"))
        .containsEntry("principal_name", "owner")
        .containsEntry("max_inactive_interval", 30 * 60);
    assertThat(logs()).containsExactly(log("LOGIN", null));
    assertThat(output.getAll()).doesNotContain(PASSWORD, "$2a$12$", cookie.getValue(), sessionId());
  }

  /** Over real HTTP: the new id, and a token that is needed before and after the login. */
  @Test
  void theSessionIdChangesAndEveryChangeStillNeedsAToken() throws Exception {
    CookieManager cookies = new CookieManager();
    try (HttpClient browser = HttpClient.newBuilder().cookieHandler(cookies).build()) {
      String body = body("owner", PASSWORD);
      assertThat(send(browser, "/api/auth/login", null, body).statusCode()).isEqualTo(403);

      String tokenBefore = token(browser);
      String idBefore = cookie(cookies);
      HttpResponse<String> login = send(browser, "/api/auth/login", tokenBefore, body);
      assertThat(login.statusCode()).isEqualTo(204);
      assertThat(login.headers().allValues("Set-Cookie"))
          .singleElement()
          .asString()
          .startsWith("SESSION=")
          .contains("HttpOnly", "SameSite=Lax")
          .doesNotContain("Secure", "Expires", "Max-Age");
      assertThat(cookie(cookies)).isNotEqualTo(idBefore);
      // The session from before the login is gone, not only renamed
      mvc.perform(get("/api/auth/me").cookie(new Cookie("SESSION", idBefore)))
          .andExpect(status().isUnauthorized());
      assertThat(count("spring_session")).isEqualTo(1);

      assertThat(send(browser, "/api/auth/logout", null, "").statusCode()).isEqualTo(403);
      assertThat(send(browser, "/api/auth/logout", tokenBefore, "").statusCode()).isEqualTo(403);
      assertThat(count("spring_session")).isEqualTo(1);
      assertThat(send(browser, "/api/auth/logout", token(browser), "").statusCode()).isEqualTo(204);
      assertThat(count("spring_session")).isZero();
    }
  }

  @Test
  void theCookieIsSecureOverHttps() throws Exception {
    String cookie =
        mvc.perform(login("owner", PASSWORD).secure(true))
            .andReturn()
            .getResponse()
            .getHeader("Set-Cookie");
    assertThat(cookie).contains("; Secure");
  }

  // ---- refusals

  @Test
  void anUnknownNameAWrongPasswordAndADeactivatedUserLookTheSame() throws Exception {
    String wrong = refusal("owner", WRONG);
    verify(passwordEncoder, times(1)).matches(any(), any());

    clearInvocations(passwordEncoder);
    assertThat(refusal("nobody", PASSWORD)).isEqualTo(wrong);
    verify(passwordEncoder, times(1)).matches(any(), any());

    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", userId);
    for (int attempt = 1; attempt <= 6; attempt++) {
      clearInvocations(passwordEncoder);
      assertThat(refusal("owner", attempt == 6 ? PASSWORD : WRONG)).isEqualTo(wrong);
      verify(passwordEncoder, times(1)).matches(any(), any());
    }
    assertThat(wrong).contains("BAD_CREDENTIALS", "اسم المستخدم أو كلمة السر غير صحيحة");
    assertThat(count("spring_session")).isZero();
    assertThat(logs()).filteredOn(log -> log.equals(log("LOGIN_FAILED", null))).hasSize(7);
  }

  /** People type their password in the name field by mistake. */
  @ParameterizedTest
  @ValueSource(strings = {"nobody", "Secret-typed-here", "a\\u0000b", "صاحب المحل"})
  void anUnknownNameIsRecordedWithoutTheName(String name) throws Exception {
    refusal(name, PASSWORD);

    assertThat(
            jdbc.queryForList(
                """
                SELECT user_id, entity_id, old_values, new_values
                FROM audit_logs WHERE id > ? AND action = 'LOGIN_FAILED'
                """,
                lastLogBefore))
        .singleElement()
        .satisfies(log -> assertThat(log.values()).containsOnlyNulls());
  }

  @Test
  void emptyFieldsAreReportedAndNotCounted() throws Exception {
    mvc.perform(login(" ", ""))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors.username").value("أدخل اسم المستخدم"))
        .andExpect(jsonPath("$.errors.password").value("أدخل كلمة السر"));
    mvc.perform(login("owner", "")).andExpect(jsonPath("$.errors").value(aMapWithSize(1)));
    mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json").content("{}"))
        .andExpect(jsonPath("$.errors").value(aMapWithSize(2)));

    assertThat(owner().getFailedAttempts()).isZero();
    assertThat(logs()).isEmpty();
  }

  @Test
  void theRequestPrintsNothing() {
    assertThat(new LoginRequest("owner", PASSWORD).toString()).isEqualTo("LoginRequest[]");
  }

  // ---- lock

  @Test
  void theFifthWrongPasswordLocksForFifteenMinutes() throws Exception {
    for (int attempt = 1; attempt <= 4; attempt++) {
      refused(WRONG, "BAD_CREDENTIALS");
    }
    refused(WRONG, "ACCOUNT_LOCKED")
        .andExpect(
            jsonPath("$.detail").value("الحساب مقفل مؤقتًا بعد 5 محاولات. حاول بعد 15 دقيقة."));
    // The correct password is refused too, until the last moment, and does not extend the lock
    refused(PASSWORD, "ACCOUNT_LOCKED");
    CLOCK.now = NOW.plus(Duration.ofMinutes(15)).minusMillis(1);
    refused(PASSWORD, "ACCOUNT_LOCKED");
    refused(WRONG, "ACCOUNT_LOCKED");
    CLOCK.now = NOW.plus(Duration.ofMinutes(15));
    signIn("owner", PASSWORD);

    assertThat(owner().getFailedAttempts()).isZero();
    assertThat(owner().getLockedUntil()).isNull();
    List<String> expected = new ArrayList<>();
    for (int attempt = 1; attempt <= 5; attempt++) {
      expected.add(log("LOGIN_FAILED", null));
    }
    expected.add(log("LOCK", "{\"lockedUntil\": \"2026-12-25T09:45:00Z\"}"));
    for (int attempt = 1; attempt <= 3; attempt++) {
      expected.add(log("LOGIN_FAILED", null));
    }
    expected.add(log("LOGIN", null));
    assertThat(logs()).containsExactlyElementsOf(expected);
  }

  @Test
  void afterALockTheCountStartsAgain() throws Exception {
    failTimes(5);
    CLOCK.now = NOW.plus(Duration.ofMinutes(15));

    refused(WRONG, "BAD_CREDENTIALS");
    assertThat(owner().getFailedAttempts()).isEqualTo(1);
    assertThat(owner().getLockedUntil()).isNull();
  }

  @Test
  void aCorrectFifthAttemptEntersAndResetsTheCount() throws Exception {
    failTimes(4);
    signIn("owner", PASSWORD);
    failTimes(4);
    signIn("owner", PASSWORD);

    assertThat(owner().getFailedAttempts()).isZero();
  }

  @Test
  void attemptsAtTheSameTimeAreAllCounted() throws Exception {
    int attempts = 8;
    CyclicBarrier start = new CyclicBarrier(attempts);
    List<Future<String>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(attempts)) {
      for (int i = 0; i < attempts; i++) {
        answers.add(
            threads.submit(() -> {
              start.await(20, TimeUnit.SECONDS);
              return refusal("owner", WRONG);
            }));
      }
    }

    int locked = 0;
    for (Future<String> answer : answers) {
      locked += answer.get().contains("ACCOUNT_LOCKED") ? 1 : 0;
    }
    assertThat(locked).isEqualTo(attempts - 4);
    assertThat(owner().getFailedAttempts()).isEqualTo(5);
    assertThat(logs()).filteredOn(log -> log.startsWith("LOGIN_FAILED")).hasSize(attempts);
    assertThat(logs()).filteredOn(log -> log.startsWith("LOCK")).hasSize(1);
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogThereIsNoLogin() {
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> 'LOGIN') NOT VALID");
    try {
      assertThat(catchThrowable(() -> signIn("owner", PASSWORD))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    assertThat(count("spring_session")).isZero();
  }

  // ---- the open session

  @Test
  void logoutEndsTheSessionOnTheServer() throws Exception {
    Cookie cookie = signIn("owner", PASSWORD);
    Cookie otherDevice = signIn("owner", PASSWORD);

    mvc.perform(post("/api/auth/logout").with(csrf()).cookie(cookie))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));

    signedOut(cookie);
    mvc.perform(post("/api/auth/logout").with(csrf()).cookie(cookie))
        .andExpect(status().isUnauthorized());
    signedInAs(otherDevice, "owner");
  }

  @Test
  void thirtyMinutesWithoutActivityEndTheSession() throws Exception {
    Cookie cookie = signIn("owner", PASSWORD);

    idle(Duration.ofMinutes(29));
    signedInAs(cookie, "owner");
    // The request above was activity, so the half hour started again
    idle(Duration.ofMinutes(29));
    signedInAs(cookie, "owner");
    idle(Duration.ofMinutes(30));
    signedOut(cookie);
  }

  @Test
  void aRequestWithoutASessionDoesNotOpenOne() throws Exception {
    mvc.perform(get("/api/auth/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(result -> assertThat(result.getResponse().getCookies()).isEmpty());
    assertThat(count("spring_session")).isZero();
  }

  @Test
  void aChangeByAnAdminTakesEffectOnTheNextRequest() throws Exception {
    Cookie cookie = signIn("owner", PASSWORD);

    jdbc.update(
        """
        INSERT INTO user_permissions (user_id, resource, can_view, can_create, can_edit)
        VALUES (?, 'PAYMENTS', true, true, false), (?, 'CUSTOMERS', true, false, true)
        """,
        userId,
        userId);
    signedInAs(cookie, "owner").andExpect(jsonPath("$.permissions").isEmpty());
    jdbc.update(
        "UPDATE users SET role = ?, must_change_password = true WHERE id = ?",
        Role.CUSTOM.name(),
        userId);
    MvcResult me =
        signedInAs(cookie, "owner")
            .andExpect(jsonPath("$.role").value("CUSTOM"))
            .andExpect(jsonPath("$.mustChangePassword").value(true))
            .andReturn();
    assertThat(me.getResponse().getContentAsString())
        .contains("[\"CUSTOMERS:view\",\"CUSTOMERS:edit\",\"PAYMENTS:view\",\"PAYMENTS:create\"]");

    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", userId);
    signedOut(cookie);
  }

  /** What S-08, S-09 and S-12 use to end the sessions of a user. */
  @Test
  void theSessionsOfAUserAreFoundByName() throws Exception {
    Cookie phone = signIn("owner", PASSWORD);
    Cookie computer = signIn("owner", PASSWORD);

    assertThat(sessions.findByPrincipalName("owner")).hasSize(2);
    sessions.findByPrincipalName("owner").keySet().forEach(sessions::deleteById);

    signedOut(phone);
    signedOut(computer);
  }

  /** Only plain values and the token, so an update of the application can still read them. */
  @Test
  void theSessionHoldsNoObjectOfTheApplication() throws Exception {
    signIn("owner", PASSWORD);

    assertThat(
            jdbc.queryForList("SELECT attribute_name FROM spring_session_attributes", String.class))
        .containsExactlyInAnyOrder(
            "userId",
            FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
            "org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository.CSRF_TOKEN");
  }

  // ---- helpers

  private Cookie signIn(String username, String password) throws Exception {
    Cookie cookie =
        mvc.perform(login(username, password))
            .andExpect(status().isNoContent())
            .andExpect(content().string(""))
            .andReturn()
            .getResponse()
            .getCookie("SESSION");
    assertThat(cookie).isNotNull();
    return cookie;
  }

  private String refusal(String username, String password) throws Exception {
    return mvc.perform(login(username, password))
        .andExpect(status().isUnprocessableContent())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private ResultActions refused(String password, String code) throws Exception {
    return mvc.perform(login("owner", password))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value(code));
  }

  private void failTimes(int attempts) throws Exception {
    for (int attempt = 1; attempt <= attempts; attempt++) {
      refusal("owner", WRONG);
    }
  }

  private static MockHttpServletRequestBuilder login(String username, String password) {
    return post("/api/auth/login")
        .with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body(username, password));
  }

  private static String body(String username, String password) {
    return "{\"username\": \"%s\", \"password\": \"%s\"}".formatted(username, password);
  }

  private ResultActions signedInAs(Cookie cookie, String username) throws Exception {
    return mvc.perform(get("/api/auth/me").cookie(cookie))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value(username));
  }

  private void signedOut(Cookie cookie) throws Exception {
    mvc.perform(get("/api/auth/me").cookie(cookie))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
  }

  /** Spring Session reads the time of the computer, so the last use moves back instead. */
  private void idle(Duration time) {
    jdbc.update(
        """
        UPDATE spring_session
        SET last_access_time = last_access_time - ?, expiry_time = expiry_time - ?
        """,
        time.toMillis(),
        time.toMillis());
  }

  private User owner() {
    return users.findById(userId).orElseThrow();
  }

  private String sessionId() {
    return jdbc.queryForObject("SELECT session_id FROM spring_session", String.class);
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }

  /** The logs of this account in this test, in order, each by its own user. */
  private List<String> logs() {
    return jdbc.query(
        """
        SELECT action, old_values::text, new_values::text FROM audit_logs
        WHERE id > ? AND entity_type = 'USER' AND entity_id = ? AND user_id = entity_id
        ORDER BY id
        """,
        (row, n) -> row.getString(1) + " " + row.getString(2) + " " + row.getString(3),
        lastLogBefore,
        userId);
  }

  private static String log(String action, String newValues) {
    return action + " null " + newValues;
  }

  private String token(HttpClient browser) throws Exception {
    HttpResponse<String> answer =
        browser.send(
            HttpRequest.newBuilder(uri("/api/auth/csrf")).build(), BodyHandlers.ofString());
    return new JsonMapper().readTree(answer.body()).get("token").asString();
  }

  private HttpResponse<String> send(HttpClient browser, String path, String token, String body)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(uri(path))
            .header("Content-Type", "application/json")
            .POST(BodyPublishers.ofString(body));
    if (token != null) {
      request.header("X-CSRF-TOKEN", token);
    }
    return browser.send(request.build(), BodyHandlers.ofString());
  }

  private static String cookie(CookieManager cookies) {
    List<HttpCookie> all = cookies.getCookieStore().getCookies();
    assertThat(all).singleElement().extracting(HttpCookie::getName).isEqualTo("SESSION");
    return all.getFirst().getValue();
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  private static final class MovableClock extends Clock {

    private volatile Instant now = NOW;

    @Override
    public ZoneId getZone() {
      return ClockConfiguration.ZONE;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return Clock.fixed(now, zone);
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
