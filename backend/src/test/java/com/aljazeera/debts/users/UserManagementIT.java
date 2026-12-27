package com.aljazeera.debts.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** The accounts and their permissions (FR-18, UC-12), with real logins on a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class UserManagementIT {

  private static final String PASSWORD = "Mahal-2026-pass";
  private static final String TEMPORARY = "Temporary-2026";
  private static final String SELLER = "\"CUSTOMERS:view\", \"CUSTOMERS:create\"";

  /** Slow to compute, so once for all the tests. */
  private static String passwordHash;

  @Autowired private MockMvc mvc;
  @Autowired private UserRepository users;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private TransactionTemplate tx;

  private long ownerId;
  private Cookie owner;

  @BeforeEach
  void oneAdmin() throws Exception {
    jdbc.update("DELETE FROM spring_session");
    // The logs of the previous test point to its users and cannot be deleted
    jdbc.update("UPDATE users SET username = 'old-' || id, is_active = false");
    if (passwordHash == null) {
      passwordHash = passwordEncoder.encode(PASSWORD);
    }
    ownerId = insert("owner", Role.ADMIN);
    owner = signIn("owner", PASSWORD);
  }

  // ---- list

  @Test
  void theListShowsEveryUserWithoutSecrets() throws Exception {
    long id = insert("sara", Role.CUSTOM);
    jdbc.update(
        """
        INSERT INTO user_permissions (user_id, resource, can_view, can_create)
        VALUES (?, 'REPORTS', true, false), (?, 'PAYMENTS', true, true)
        """,
        id,
        id);
    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", id);

    String sara = "$[?(@.id == %d)]".formatted(id);
    mvc.perform(get("/api/users").cookie(owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.id == %d)].role".formatted(ownerId)).value("ADMIN"))
        .andExpect(jsonPath(sara, contains(aMapWithSize(7))))
        .andExpect(jsonPath(sara + ".username").value("sara"))
        .andExpect(jsonPath(sara + ".fullName").value("sara"))
        .andExpect(jsonPath(sara + ".role").value("CUSTOM"))
        .andExpect(jsonPath(sara + ".active").value(false))
        .andExpect(
            jsonPath(
                sara + ".permissions[*]",
                contains("PAYMENTS:view", "PAYMENTS:create", "REPORTS:view")))
        .andExpect(result ->
            assertThat(result.getResponse().getContentAsString())
                .doesNotContain("$2a$")
                .doesNotContainIgnoringCase("password"));
  }

  // ---- create

  @Test
  void aNewUserSignsInWithATemporaryPassword(CapturedOutput output) throws Exception {
    create(body(" سارة ", " Sara ", TEMPORARY, "CUSTOM", "\"PAYMENTS:create\""))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));

    User sara = users.findByUsername("sara").orElseThrow();
    assertThat(sara.getFullName()).isEqualTo("سارة");
    assertThat(sara.isActive()).isTrue();
    assertThat(passwordEncoder.matches(TEMPORARY, sara.getPasswordHash())).isTrue();
    me(signIn("sara", TEMPORARY))
        .andExpect(jsonPath("$.role").value("CUSTOM"))
        .andExpect(jsonPath("$.mustChangePassword").value(true))
        // BR-14
        .andExpect(jsonPath("$.permissions", contains("PAYMENTS:view", "PAYMENTS:create")));
    assertThat(logs(sara.getId()))
        .containsExactly(
            "CREATE null {\"role\": \"CUSTOM\", \"active\": true, \"fullName\": \"سارة\","
                + " \"username\": \"sara\", \"permissions\": [\"PAYMENTS:view\","
                + " \"PAYMENTS:create\"], \"mustChangePassword\": true}");
    assertThat(output.getAll()).doesNotContain(TEMPORARY, sara.getPasswordHash(), owner.getValue());
  }

  @Test
  void everyWrongFieldIsReportedAtOnce() throws Exception {
    create("{}")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors").value(aMapWithSize(4)))
        .andExpect(jsonPath("$.errors.fullName").value("اكتب الاسم"))
        .andExpect(jsonPath("$.errors.username").isNotEmpty())
        .andExpect(jsonPath("$.errors.password").value("كلمة السر 10 أحرف على الأقل"))
        .andExpect(jsonPath("$.errors.role").value("اختر نوع الحساب"));
    assertThat(activeUsers()).isEqualTo(1);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "[]                                     | اختر صلاحية واحدة على الأقل",
        "null                                   | اختر صلاحية واحدة على الأقل",
        "[\"REPORTS:view\", \"REPORTS:create\"] | إحدى الصلاحيات المختارة غير متاحة",
        "[\"AUDIT_LOGS:edit\"]                  | إحدى الصلاحيات المختارة غير متاحة",
        "[\"USERS:view\"]                       | إحدى الصلاحيات المختارة غير متاحة",
        "[null]                                 | إحدى الصلاحيات المختارة غير متاحة",
      })
  void anImpossibleChoiceOfPermissionsIsRefused(String permissions, String message)
      throws Exception {
    long id = insert("sara", Role.VIEWER);
    String request =
        """
        {"fullName": "سارة", "username": "%s", "password": "Temporary-2026", "role": "CUSTOM",
         "permissions": %s}
        """;
    for (ResultActions answer :
        List.of(
            create(request.formatted("mona", permissions)),
            update(id, request.formatted("sara", permissions)))) {
      answer
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.errors").value(aMapWithSize(1)))
          .andExpect(jsonPath("$.errors.permissions").value(message));
    }
    assertThat(user(id).getRole()).isEqualTo(Role.VIEWER);
    assertThat(users.findByUsername("mona")).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"sara", "SARA", " Sara "})
  void aUsernameIsUniqueWhateverItsCase(String username) throws Exception {
    insert("sara", Role.VIEWER);
    long mona = insert("mona", Role.VIEWER);
    Cookie session = signIn("mona", PASSWORD);

    for (ResultActions answer :
        List.of(
            create(body("سارة 2", username, TEMPORARY, "VIEWER", "")),
            update(mona, body("سارة 2", username, TEMPORARY, "ADMIN", "")))) {
      answer
          .andExpect(status().isConflict())
          .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"))
          .andExpect(jsonPath("$.errors.username").value("اسم المستخدم مستخدم لحساب آخر"));
    }

    assertThat(user(mona).getRole()).isEqualTo(Role.VIEWER);
    assertThat(logs(mona)).isEmpty();
    me(session).andExpect(status().isOk());
  }

  // ---- at most 7 active users

  @Test
  void theEighthActiveUserIsRefused() throws Exception {
    long inactive = insert("inactive", Role.VIEWER);
    setActive(inactive, false).andExpect(status().isNoContent());
    for (int i = 2; i <= 7; i++) {
      create(body("موظف", "user" + i, TEMPORARY, "VIEWER", "")).andExpect(status().isNoContent());
    }

    for (ResultActions answer :
        List.of(
            create(body("موظف", "user8", TEMPORARY, "VIEWER", "")), setActive(inactive, true))) {
      answer
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.code").value("USER_LIMIT"))
          .andExpect(jsonPath("$.detail").value("الحد الأقصى 7 مستخدمين فعالين"));
    }
    assertThat(activeUsers()).isEqualTo(7);

    // One leaves, so there is a place
    setActive(users.findByUsername("user7").orElseThrow().getId(), false)
        .andExpect(status().isNoContent());
    setActive(inactive, true).andExpect(status().isNoContent());
  }

  @Test
  void ofManyRequestsAtOnceOnlySevenUsersBecomeActive() throws Exception {
    List<Callable<Integer>> requests = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      long inactive = insert("inactive" + i, Role.VIEWER);
      jdbc.update("UPDATE users SET is_active = false WHERE id = ?", inactive);
      requests.add(() -> code(setActive(inactive, true)));
      String request = body("موظف", "new" + i, TEMPORARY, "VIEWER", "");
      requests.add(() -> code(create(request)));
    }

    List<Integer> answers = together(requests);

    // The owner and six of the eight
    assertThat(answers).containsOnly(204, 422);
    assertThat(answers).filteredOn(status -> status == 204).hasSize(6);
    assertThat(activeUsers()).isEqualTo(7);
  }

  @Test
  void ofTwoUsersWithOneNameAtOnceOneIsCreated() throws Exception {
    assertThat(
            together(
                List.of(
                    () -> code(create(body("سارة", "sara", TEMPORARY, "VIEWER", ""))),
                    () -> code(create(body("سارة", "SARA", TEMPORARY, "VIEWER", ""))))))
        .containsExactlyInAnyOrder(204, 409);
  }

  // ---- the last active ADMIN

  /** TC-19 */
  @Test
  void theLastActiveAdminStays() throws Exception {
    long formerAdmin = insert("former", Role.ADMIN);
    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", formerAdmin);

    setActive(ownerId, false)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("LAST_ADMIN"))
        .andExpect(jsonPath("$.detail").value("لا يمكن إيقاف آخر حساب بصلاحية كاملة"));
    update(ownerId, body("المالك", "owner", "", "VIEWER", ""))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("LAST_ADMIN"))
        .andExpect(jsonPath("$.detail").value("هذا آخر حساب بصلاحية كاملة، ولا يمكن تغيير نوعه"));

    assertThat(user(ownerId).isActive()).isTrue();
    assertThat(user(ownerId).getRole()).isEqualTo(Role.ADMIN);
    assertThat(user(ownerId).getFullName()).isEqualTo("owner");
    me(owner).andExpect(status().isOk());
    // One that is not active does not count, so its role may change
    update(formerAdmin, body("سابق", "former", "", "VIEWER", "")).andExpect(status().isNoContent());
  }

  @ParameterizedTest
  @CsvSource({"true, true", "false, false", "true, false"})
  void ofTwoAdminsLeavingAtOnceOneStays(boolean firstStops, boolean secondStops) throws Exception {
    long secondId = insert("second", Role.ADMIN);
    Cookie second = signIn("second", PASSWORD);

    // Each removes the other
    List<Integer> answers =
        together(
            List.of(
                () -> code(leave(second, ownerId, "owner", firstStops)),
                () -> code(leave(owner, secondId, "second", secondStops))));

    assertThat(answers).containsExactlyInAnyOrder(204, 422);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM users WHERE is_active AND role = 'ADMIN'", Integer.class))
        .isEqualTo(1);
  }

  private ResultActions leave(Cookie actor, long id, String username, boolean stops)
      throws Exception {
    return stops
        ? send(post("/api/users/{id}/status", id), actor, "{\"active\": false}")
        : update(id, actor, body(username, username, "", "VIEWER", ""), seen(id));
  }

  // ---- update

  @Test
  void aNewNameAloneKeepsTheSession() throws Exception {
    update(ownerId, body("أبو أحمد", "owner", "", "ADMIN", "")).andExpect(status().isNoContent());

    me(owner).andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("أبو أحمد"));
    assertThat(logs(ownerId))
        .containsExactly("UPDATE {\"fullName\": \"owner\"} {\"fullName\": \"أبو أحمد\"}");
  }

  @Test
  void theSameValuesChangeNothing() throws Exception {
    long id = seller("sara");
    Cookie sara = signIn("sara", PASSWORD);

    update(id, body("sara", "sara", null, "CUSTOM", SELLER)).andExpect(status().isNoContent());

    me(sara).andExpect(status().isOk());
    assertThat(logs(id)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "sara | VIEWER | ''",
        "sara | ADMIN  | ''",
        "sara | CUSTOM | \"CUSTOMERS:view\"",
        "sara | CUSTOM | \"CUSTOMERS:create\", \"REPORTS:view\"",
        "mona | CUSTOM | \"CUSTOMERS:create\"",
      })
  void aChangeOfRightsOrUsernameEndsEverySession(String username, String role, String permissions)
      throws Exception {
    long id = seller("sara");
    List<Cookie> devices = List.of(signIn("sara", PASSWORD), signIn("sara", PASSWORD));

    update(id, body("sara", username, "", role, permissions)).andExpect(status().isNoContent());

    for (Cookie device : devices) {
      me(device).andExpect(status().isUnauthorized());
    }
    me(owner).andExpect(status().isOk());
    // The password is the same one, and not temporary
    me(signIn(username, PASSWORD)).andExpect(jsonPath("$.mustChangePassword").value(false));
  }

  @Test
  void theLogShowsTheRightsBeforeAndAfter() throws Exception {
    long id = seller("sara");

    update(id, body("sara", "sara", "", "VIEWER", "")).andExpect(status().isNoContent());

    assertThat(logs(id))
        .containsExactly(
            "UPDATE {\"role\": \"CUSTOM\","
                + " \"permissions\": [\"CUSTOMERS:view\", \"CUSTOMERS:create\"]}"
                + " {\"role\": \"VIEWER\", \"permissions\": []}");
  }

  @Test
  void permissionsOfAnEarlierRoleDoNotComeBack() throws Exception {
    long id = seller("sara");
    update(id, body("sara", "sara", "", "VIEWER", SELLER)).andExpect(status().isNoContent());
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM user_permissions WHERE user_id = ?", Integer.class, id))
        .isZero();

    update(id, body("sara", "sara", "", "CUSTOM", "\"REPORTS:view\""))
        .andExpect(status().isNoContent());

    me(signIn("sara", PASSWORD)).andExpect(jsonPath("$.permissions", contains("REPORTS:view")));
  }

  @Test
  void aTemporaryPasswordOpensTheLockAndEndsTheSessions(CapturedOutput output) throws Exception {
    long id = seller("sara");
    Cookie sara = signIn("sara", PASSWORD);
    jdbc.update(
        """
        UPDATE users SET failed_attempts = 5, locked_until = now() + interval '1 hour'
        WHERE id = ?
        """,
        id);

    update(id, body("sara", "sara", TEMPORARY, "CUSTOM", SELLER)).andExpect(status().isNoContent());

    me(sara).andExpect(status().isUnauthorized());
    login("sara", PASSWORD).andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    me(signIn("sara", TEMPORARY)).andExpect(jsonPath("$.mustChangePassword").value(true));
    assertThat(logs(id))
        .startsWith(
            "PASSWORD_CHANGE {\"mustChangePassword\": false} {\"mustChangePassword\": true}");
    assertThat(output.getAll()).doesNotContain(TEMPORARY, PASSWORD, "$2a$12$", sara.getValue());
  }

  @Test
  void anAdminResetsTheirOwnPasswordLikeAnyOther() throws Exception {
    update(ownerId, body("owner", "owner", TEMPORARY, "ADMIN", ""))
        .andExpect(status().isNoContent());

    me(owner).andExpect(status().isUnauthorized());
    me(signIn("owner", TEMPORARY)).andExpect(jsonPath("$.mustChangePassword").value(true));
  }

  @Test
  void aWeakTemporaryPasswordIsRefused() throws Exception {
    long id = seller("sara");
    update(id, body("sara", "sara", "123456789", "CUSTOM", SELLER))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors.password").value("كلمة السر 10 أحرف على الأقل"));
  }

  // ---- two admins on the same account (#151)

  @Test
  void ofTwoEditsAtOnceTheSecondErasesNothing() throws Exception {
    long id = seller("sara");
    String seen = seen(id);

    List<Integer> answers =
        together(
            List.of(
                () -> code(update(id, body("سارة", "sara", "", "CUSTOM", SELLER), seen)),
                () ->
                    code(
                        update(id, body("sara", "sara", "", "CUSTOM", "\"REPORTS:view\""), seen))));

    assertThat(answers).containsExactlyInAnyOrder(204, 409);
    boolean firstWon = answers.getFirst() == 204;
    assertThat(user(id).getFullName()).isEqualTo(firstWon ? "سارة" : "sara");
    me(signIn("sara", PASSWORD))
        .andExpect(jsonPath("$.permissions.length()").value(firstWon ? 2 : 1));
    assertThat(logs(id)).hasSize(1);
  }

  /** The other ADMIN only corrects the name, from a form that still has the old rights. */
  @Test
  void aRemovedPermissionDoesNotComeBackFromAnOldForm() throws Exception {
    long id = seller("sara");
    String list =
        mvc.perform(get("/api/users").cookie(owner)).andReturn().getResponse().getContentAsString();
    String seen =
        JsonPath.<List<String>>read(list, "$[?(@.id == %d)].updatedAt".formatted(id)).getFirst();
    update(id, body("sara", "sara", "", "CUSTOM", "\"CUSTOMERS:view\""), seen)
        .andExpect(status().isNoContent());
    Cookie sara = signIn("sara", PASSWORD);
    String mine = body("سارة", "sara", TEMPORARY, "CUSTOM", SELLER);

    update(id, mine, seen)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("USER_CHANGED"))
        .andExpect(jsonPath("$.data.current").value(aMapWithSize(5)))
        .andExpect(jsonPath("$.data.current.fullName").value("sara"))
        .andExpect(jsonPath("$.data.current.username").value("sara"))
        .andExpect(jsonPath("$.data.current.role").value("CUSTOM"))
        .andExpect(jsonPath("$.data.current.permissions", contains("CUSTOMERS:view")))
        .andExpect(jsonPath("$.data.current.updatedAt").value(seen(id)));
    // Nor the password, and the session goes on
    me(sara)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mustChangePassword").value(false))
        .andExpect(jsonPath("$.permissions", contains("CUSTOMERS:view")));
    assertThat(logs(id)).hasSize(1);

    // On purpose, after seeing the present values
    update(id, mine).andExpect(status().isNoContent());
    me(signIn("sara", TEMPORARY)).andExpect(jsonPath("$.permissions.length()").value(2));
  }

  /** The answer to the first was lost. */
  @Test
  void theSameEditAgainSucceedsAndIsLoggedOnce() throws Exception {
    long id = seller("sara");
    String seen = seen(id);
    for (int i = 0; i < 2; i++) {
      update(id, body("سارة", "sara", "", "VIEWER", ""), seen).andExpect(status().isNoContent());
    }
    assertThat(logs(id)).hasSize(1);
  }

  /** None of them changes what the form sends back. */
  @Test
  void aLoginAPasswordAndTheStatusAreNotAnEdit() throws Exception {
    long id = seller("sara");
    String seen = seen(id);
    signIn("sara", PASSWORD);
    update(id, body("sara", "sara", TEMPORARY, "CUSTOM", SELLER)).andExpect(status().isNoContent());
    setActive(id, false).andExpect(status().isNoContent());

    update(id, body("سارة", "sara", "", "CUSTOM", SELLER), seen).andExpect(status().isNoContent());
    assertThat(user(id).getFullName()).isEqualTo("سارة");
    assertThat(user(id).isActive()).isFalse();
  }

  @Test
  void anEditWithoutWhatTheAdminSawIsMalformed() throws Exception {
    long id = seller("sara");
    update(id, body("سارة", "sara", "", "VIEWER", ""), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    assertThat(user(id).getRole()).isEqualTo(Role.CUSTOM);
  }

  // ---- status

  @Test
  void aDeactivatedUserIsOutAtOnceAndComesBackWithTheSameRights() throws Exception {
    long id = seller("sara");
    Cookie sara = signIn("sara", PASSWORD);

    setActive(id, false).andExpect(status().isNoContent()).andExpect(content().string(""));
    me(sara).andExpect(status().isUnauthorized());
    login("sara", PASSWORD).andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    // A second click
    setActive(id, false).andExpect(status().isNoContent());

    setActive(id, true).andExpect(status().isNoContent());
    me(sara).andExpect(status().isUnauthorized());
    me(signIn("sara", PASSWORD))
        .andExpect(jsonPath("$.permissions", contains("CUSTOMERS:view", "CUSTOMERS:create")));
    assertThat(logs(id))
        .filteredOn(log -> !log.startsWith("LOGIN"))
        .containsExactly(
            "DEACTIVATE {\"active\": true} {\"active\": false}",
            "ACTIVATE {\"active\": false} {\"active\": true}");
  }

  @Test
  void anAdminMayLeaveWhileAnotherStays() throws Exception {
    insert("second", Role.ADMIN);

    setActive(ownerId, false).andExpect(status().isNoContent());

    me(owner).andExpect(status().isUnauthorized());
  }

  @Test
  void anUnknownUserOrAnEmptyRequestIsRefused() throws Exception {
    for (ResultActions answer :
        List.of(setActive(-1, false), update(-1, body("سارة", "sara", "", "VIEWER", "")))) {
      answer.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
    }
    send(post("/api/users/{id}/status", ownerId), owner, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
  }

  // ---- together with other work

  /** A login locks the row of its user and then changes it, and so does every change here. */
  @Test
  void aLoginAtTheSameTimeDoesNotBlockAChange() throws Exception {
    long id = seller("sara");

    List<Integer> answers =
        together(
            List.of(
                () -> code(login("sara", "Wrong-password")),
                () -> code(login("owner", "Wrong-password")),
                () -> code(update(id, body("سارة", "mona", "", "VIEWER", "")))));

    assertThat(answers).containsExactly(422, 422, 204);
    assertThat(user(id).getFailedAttempts()).isEqualTo(1);
    assertThat(user(id).getUsername()).isEqualTo("mona");
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @ParameterizedTest
  @ValueSource(strings = {"CREATE", "UPDATE", "PASSWORD_CHANGE", "DEACTIVATE"})
  void withoutItsLogNothingChanges(String action) throws Exception {
    long id = seller("sara");
    Cookie sara = signIn("sara", PASSWORD);
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> '%s') NOT VALID"
            .formatted(action));
    try {
      assertThat(
              catchThrowable(() -> {
                switch (action) {
                  case "CREATE" -> create(body("منى", "mona", TEMPORARY, "VIEWER", ""));
                  case "DEACTIVATE" -> setActive(id, false);
                  default -> update(id, body("سارة", "sara", TEMPORARY, "VIEWER", ""));
                }
              }))
          .isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }

    assertThat(users.findByUsername("mona")).isEmpty();
    assertThat(logs(id)).filteredOn(log -> !log.startsWith("LOGIN")).isEmpty();
    me(sara)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fullName").value("sara"))
        .andExpect(jsonPath("$.mustChangePassword").value(false))
        .andExpect(jsonPath("$.permissions", contains("CUSTOMERS:view", "CUSTOMERS:create")));
  }

  @Test
  void theRequestDoesNotPrintThePassword() {
    assertThat(new UserRequest("سارة", "sara", TEMPORARY, Role.VIEWER, null, null))
        .hasToString("UserRequest[username=sara]");
  }

  // ---- helpers

  /** An active user with a password of their own. */
  private long insert(String username, Role role) {
    return jdbc.queryForObject(
        """
        INSERT INTO users (username, password_hash, full_name, role, must_change_password)
        VALUES (?, ?, ?, ?, false) RETURNING id
        """,
        Long.class,
        username,
        passwordHash,
        username,
        role.name());
  }

  private long seller(String username) {
    long id = insert(username, Role.CUSTOM);
    jdbc.update(
        """
        INSERT INTO user_permissions (user_id, resource, can_view, can_create)
        VALUES (?, 'CUSTOMERS', true, true)
        """,
        id);
    return id;
  }

  /** All the requests wait for the table at the same moment, and then go on together. */
  private List<Integer> together(List<Callable<Integer>> requests) throws Exception {
    List<Future<Integer>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
      tx.executeWithoutResult(status -> {
        users.lockTable();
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

  private ResultActions create(String body) throws Exception {
    return send(post("/api/users"), owner, body);
  }

  private ResultActions update(long id, String body) throws Exception {
    return update(id, body, seen(id));
  }

  private ResultActions update(long id, String body, String seen) throws Exception {
    return update(id, owner, body, seen);
  }

  private ResultActions update(long id, Cookie actor, String body, String seen) throws Exception {
    Map<String, Object> edit = new HashMap<>(JsonPath.<Map<String, Object>>read(body, "$"));
    edit.put("updatedAt", seen);
    return send(put("/api/users/{id}", id), actor, new JsonMapper().writeValueAsString(edit));
  }

  /** The moment in the row, which the list gives to the form. */
  private String seen(long id) {
    return users.findById(id).map(User::getUpdatedAt).orElse(Instant.EPOCH).toString();
  }

  private ResultActions setActive(long id, boolean active) throws Exception {
    return send(post("/api/users/{id}/status", id), owner, "{\"active\": %s}".formatted(active));
  }

  private ResultActions send(MockHttpServletRequestBuilder request, Cookie actor, String body)
      throws Exception {
    return mvc.perform(
        request.cookie(actor).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  /**
   * @param permissions the content of the JSON list
   */
  private static String body(
      String fullName, String username, String password, String role, String permissions) {
    return """
    {"fullName": "%s", "username": "%s", "password": %s, "role": "%s", "permissions": [%s]}
    """
        .formatted(
            fullName, username, new JsonMapper().writeValueAsString(password), role, permissions);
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

  private ResultActions me(Cookie cookie) throws Exception {
    return mvc.perform(get("/api/auth/me").cookie(cookie));
  }

  private User user(long id) {
    return users.findById(id).orElseThrow();
  }

  private int activeUsers() {
    return jdbc.queryForObject("SELECT count(*) FROM users WHERE is_active", Integer.class);
  }

  /** What the owner did to this user, with the values before and after. */
  private List<String> logs(long id) {
    return jdbc.query(
        """
        SELECT action, old_values::text, new_values::text FROM audit_logs
        WHERE entity_type = 'USER' AND entity_id = ? AND action <> 'LOGIN'
        ORDER BY id
        """,
        (row, n) -> row.getString(1) + " " + row.getString(2) + " " + row.getString(3),
        id);
  }
}
