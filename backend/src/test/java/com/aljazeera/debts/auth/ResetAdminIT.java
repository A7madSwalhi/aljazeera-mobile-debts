package com.aljazeera.debts.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.users.AccountRules;
import com.aljazeera.debts.users.Role;
import com.aljazeera.debts.users.User;
import com.aljazeera.debts.users.UserRepository;
import jakarta.servlet.http.Cookie;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The command in a process of its own, as in the image, on the PostgreSQL of a running application.
 * The script and the options of Java are tried with the image itself.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ResetAdminIT {

  private static final String OLD = "Forgotten-2026";

  /** The password alone on its line, with nothing before the text that announces it. */
  private static final Pattern SUCCESS =
      Pattern.compile(
          "كلمة السر المؤقتة:\n\n([a-z2-9]{4}(?:-[a-z2-9]{4}){3})\n\n.*", Pattern.DOTALL);

  private record Outcome(int exitCode, String out, String err) {

    String password() {
      assertThat(err).isEmpty();
      assertThat(exitCode).isZero();
      Matcher matcher = SUCCESS.matcher(out);
      assertThat(matcher.matches()).as(out).isTrue();
      return matcher.group(1);
    }

    void refusedWith(String message) {
      assertThat(err).startsWith(message);
      assertThat(out).isEmpty();
      assertThat(exitCode).isEqualTo(1);
    }
  }

  @Autowired private MockMvc mvc;
  @Autowired private UserRepository users;
  @Autowired private UserSessions sessions;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private TransactionTemplate transaction;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private JdbcConnectionDetails database;
  @Autowired private ApplicationContext context;

  @TempDir private Path directory;

  private long saraId;

  @BeforeEach
  void anAdminAndAViewer() {
    jdbc.update("DELETE FROM spring_session");
    // The logs of the previous test point to its users and cannot be deleted
    jdbc.update("UPDATE users SET username = 'old-' || id");
    String hash = passwordEncoder.encode(OLD);
    saraId = users.save(User.firstAdmin("sara", hash, "سارة", Instant.now())).getId();
    users.save(new User("omar", hash, "عمر", Role.VIEWER, Instant.now()));
  }

  // ---- the reset

  @Test
  void theTemporaryPasswordOpensALockedAccount() throws Exception {
    Cookie phone = signIn("sara", OLD);
    Cookie computer = signIn("sara", OLD);
    Cookie omar = signIn("omar", OLD);
    for (int i = 0; i < User.MAX_FAILED_ATTEMPTS; i++) {
      login("sara", "Wrong-password").andExpect(status().isUnprocessableContent());
    }
    login("sara", OLD).andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

    // The name as someone may type it, like at the login
    Outcome outcome = command(" Sara ");

    String password = outcome.password();
    assertThat(outcome.out().split(password, -1)).hasSize(2);
    me(phone).andExpect(status().isUnauthorized());
    me(computer).andExpect(status().isUnauthorized());
    me(omar).andExpect(status().isOk());
    assertThat(sara().getFailedAttempts()).isZero();
    assertThat(sara().getLockedUntil()).isNull();
    assertThat(sara().getPasswordHash()).startsWith("$2a$12$");
    login("sara", OLD).andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    Cookie renewed = signIn("sara", password);
    me(renewed).andExpect(jsonPath("$.mustChangePassword").value(true));
    mvc.perform(get("/api/customers").cookie(renewed))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
  }

  /** The page that changes the password counts and locks like the login (TC-40, TC-45). */
  @Test
  void afterALockFromTheChangePageTheTemporaryPasswordWorksThereToo() throws Exception {
    Cookie cookie = signIn("sara", OLD);
    login("sara", "Wrong-password").andExpect(status().isUnprocessableContent());
    login("sara", "Wrong-password").andExpect(status().isUnprocessableContent());
    for (int i = 2; i < User.MAX_FAILED_ATTEMPTS; i++) {
      change(cookie, "Wrong-password", "Chosen-2026").andExpect(status().isUnprocessableContent());
    }
    change(cookie, OLD, "Chosen-2026").andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

    String password = command("sara").password();

    assertThat(sara().getFailedAttempts()).isZero();
    change(signIn("sara", password), password, "Chosen-2026").andExpect(status().isNoContent());
    assertThat(sara().isMustChangePassword()).isFalse();
    signIn("sara", "Chosen-2026");
  }

  @Test
  void itIsRecordedWithoutThePassword() throws Exception {
    jdbc.update("UPDATE users SET locked_until = '2030-01-01T00:00:00Z' WHERE id = ?", saraId);

    String password = command("sara").password();

    Map<String, Object> log =
        jdbc.queryForMap(
            """
            SELECT user_id, action, entity_type, old_values::text AS before,
              new_values::text AS after
            FROM audit_logs WHERE entity_id = ? AND action = 'PASSWORD_CHANGE'
            """,
            saraId);
    assertThat(log)
        .containsEntry("user_id", null)
        .containsEntry("entity_type", "USER")
        .containsEntry(
            "before", "{\"lockedUntil\": \"2030-01-01T00:00:00Z\", \"mustChangePassword\": false}")
        .containsEntry("after", "{\"lockedUntil\": null, \"mustChangePassword\": true}");
    assertThat(jdbc.queryForList("SELECT a::text FROM audit_logs a", String.class))
        .noneMatch(row -> row.contains(password) || row.contains("$2a$"));
  }

  @Test
  void ofTwoCommandsAtOnceTheLastPasswordWorks() throws Exception {
    Process first = start(environment(), "first", "sara");
    Process second = start(environment(), "second", "sara");
    List<String> passwords =
        List.of(finish(first, "first").password(), finish(second, "second").password());

    assertThat(passwords)
        .filteredOn(password -> passwordEncoder.matches(password, sara().getPasswordHash()))
        .hasSize(1);
    assertThat(logs()).isEqualTo(2);
  }

  // ---- refusals

  @ParameterizedTest
  @CsvSource({
    "nobody, لا يوجد حساب بهذا الاسم. لم يتغير شيء.",
    "--spring.main.banner-mode=console, لا يوجد حساب بهذا الاسم. لم يتغير شيء.",
    "omar, هذا الأمر لحسابات ADMIN فقط. لم يتغير شيء.",
    "stopped, هذا الحساب موقوف، ولا يفتحه هذا الأمر. لم يتغير شيء."
  })
  void anotherAccountIsRefused(String username, String message) throws Exception {
    User stopped = User.firstAdmin("stopped", "hash", "موقوف", Instant.now());
    users.save(stopped);
    jdbc.update("UPDATE users SET is_active = false WHERE username = 'stopped'");
    signIn("omar", OLD);
    List<Map<String, Object>> before = everything();

    command(username).refusedWith(message);

    assertThat(everything()).isEqualTo(before);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "sara,omar"})
  void oneNameIsNeeded(String arguments) throws Exception {
    List<Map<String, Object>> before = everything();
    String[] names = arguments.isEmpty() ? new String[0] : arguments.split(",");

    command(names).refusedWith("اكتب اسم مستخدم واحدًا بعد الأمر");

    assertThat(everything()).isEqualTo(before);
  }

  @Test
  void withoutADatabaseTheMessageIsClear() throws Exception {
    Map<String, String> environment =
        Map.of("SPRING_DATASOURCE_URL", "jdbc:postgresql://127.0.0.1:1/debts");

    finish(start(environment, "no-database", "sara"), "no-database")
        .refusedWith("قاعدة البيانات لا ترد.");
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogNothingChanges() throws Exception {
    Cookie cookie = signIn("sara", OLD);
    jdbc.execute(
        """
        ALTER TABLE audit_logs
        ADD CONSTRAINT no_logs CHECK (action <> 'PASSWORD_CHANGE') NOT VALID
        """);
    try {
      Outcome outcome = command("sara");
      outcome.refusedWith("لم يكتمل الأمر بسبب خطأ غير متوقع.");
      assertThat(outcome.err()).endsWith("org.postgresql.util.PSQLException\n");
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }

    assertThat(sara().isMustChangePassword()).isFalse();
    me(cookie).andExpect(status().isOk());
    signIn("sara", OLD);
  }

  // ---- ending the sessions

  @Test
  void theSessionsEndOnlyWithTheirTransaction() throws Exception {
    Cookie cookie = signIn("sara", OLD);

    transaction.executeWithoutResult(status -> {
      sessions.endAll("sara");
      status.setRollbackOnly();
    });
    me(cookie).andExpect(status().isOk());
    assertThatThrownBy(() -> sessions.endAll("sara"))
        .isInstanceOf(IllegalTransactionStateException.class);

    transaction.executeWithoutResult(status -> sessions.endAll("sara"));
    me(cookie).andExpect(status().isUnauthorized());
    assertThat(jdbc.queryForObject("SELECT count(*) FROM spring_session_attributes", Long.class))
        .isZero();
  }

  // ---- the web

  /** AccessIT has the list of all the endpoints, and none of them is this one. */
  @Test
  void theWebApplicationDoesNotContainIt() throws Exception {
    assertThat(context.getBeanNamesForType(ResetAdminService.class)).isEmpty();
    assertThat(context.getBeanNamesForType(ResetAdminCommand.class)).isEmpty();
    assertThat(context.getBeanNamesForType(ResetAdminCommand.Beans.class)).isEmpty();
    Cookie admin = signIn("sara", OLD);
    String hash = sara().getPasswordHash();
    for (String path : List.of("/api/reset-admin", "/api/auth/reset-admin", "/reset-admin")) {
      for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.POST)) {
        int status =
            mvc.perform(request(method, path).param("username", "sara").cookie(admin).with(csrf()))
                .andReturn()
                .getResponse()
                .getStatus();
        // GET /reset-admin is an address of the frontend, which answers with its page
        assertThat(status).isIn(path.startsWith("/api") ? Set.of(404) : Set.of(200, 404, 405));
      }
    }
    assertThat(sara().getPasswordHash()).isEqualTo(hash);
  }

  // ---- the password

  @Test
  void thePasswordsFollowTheRulesAndDiffer() {
    Set<String> passwords = new HashSet<>();
    for (int i = 0; i < 1000; i++) {
      String password = ResetAdminService.randomPassword();
      assertThat(password).matches("[a-hjkmnp-z2-9]{4}(-[a-hjkmnp-z2-9]{4}){3}");
      assertThat(AccountRules.checkPassword(password)).isEmpty();
      passwords.add(password);
    }
    assertThat(passwords).hasSize(1000);
  }

  // ---- helpers

  private Map<String, String> environment() {
    return Map.of(
        "SPRING_DATASOURCE_URL", database.getJdbcUrl(),
        "SPRING_DATASOURCE_USERNAME", database.getUsername(),
        "SPRING_DATASOURCE_PASSWORD", database.getPassword());
  }

  private Outcome command(String... arguments) throws Exception {
    return finish(start(environment(), "command", arguments), "command");
  }

  private Process start(Map<String, String> environment, String name, String... arguments)
      throws Exception {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    // The coverage agent of this process, if there is one
    ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
        .filter(argument -> argument.startsWith("-javaagent:") && argument.contains("jacoco"))
        .forEach(command::add);
    command.addAll(
        List.of(
            "-Dstdout.encoding=UTF-8",
            "-Dstderr.encoding=UTF-8",
            "-cp",
            System.getProperty("java.class.path"),
            ResetAdminCommand.class.getName()));
    command.addAll(List.of(arguments));
    ProcessBuilder builder =
        new ProcessBuilder(command)
            .redirectOutput(directory.resolve(name + ".out").toFile())
            .redirectError(directory.resolve(name + ".err").toFile());
    builder.environment().putAll(environment);
    return builder.start();
  }

  private Outcome finish(Process process, String name) throws Exception {
    try {
      assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
    } finally {
      process.destroyForcibly();
    }
    return new Outcome(
        process.exitValue(),
        Files.readString(directory.resolve(name + ".out"), StandardCharsets.UTF_8),
        Files.readString(directory.resolve(name + ".err"), StandardCharsets.UTF_8));
  }

  private ResultActions login(String username, String password) throws Exception {
    return mvc.perform(
        post("/api/auth/login")
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\": \"%s\", \"password\": \"%s\"}".formatted(username, password)));
  }

  private Cookie signIn(String username, String password) throws Exception {
    return login(username, password)
        .andExpect(status().isNoContent())
        .andReturn()
        .getResponse()
        .getCookie("SESSION");
  }

  private ResultActions change(Cookie cookie, String current, String next) throws Exception {
    return mvc.perform(
        post("/api/auth/password")
            .cookie(cookie)
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"currentPassword\": \"%s\", \"newPassword\": \"%s\"}".formatted(current, next)));
  }

  private ResultActions me(Cookie cookie) throws Exception {
    return mvc.perform(get("/api/auth/me").cookie(cookie));
  }

  private User sara() {
    return users.findById(saraId).orElseThrow();
  }

  private long logs() {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE entity_id = ? AND action = 'PASSWORD_CHANGE'",
        Long.class,
        saraId);
  }

  /** All that the command could change. */
  private List<Map<String, Object>> everything() {
    return jdbc.queryForList(
        """
        SELECT u::text AS row FROM users u
        UNION ALL SELECT a::text FROM audit_logs a
        UNION ALL SELECT session_id FROM spring_session
        ORDER BY 1
        """);
  }
}
