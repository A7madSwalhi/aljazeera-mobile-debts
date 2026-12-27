package com.aljazeera.debts.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.users.Role;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** NFR-09: every role against every endpoint, and no endpoint without a declared permission. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
  TestcontainersConfiguration.class,
  AccessIT.Examples.class,
  AccessIT.StopBeforeTheController.class
})
class AccessIT {

  /**
   * The permission column of docs/03-system-design/api.md. A new endpoint adds its line here, and
   * the tests below try it as every role. Its controller does not run, so it needs no data.
   */
  private static final String ENDPOINTS =
      """
      GET  /api/setup             PUBLIC
      POST /api/setup             PUBLIC
      GET  /api/auth/csrf         PUBLIC
      POST /api/auth/login        PUBLIC
      POST /api/auth/logout       ANY_USER
      GET  /api/auth/me           ANY_USER
      POST /api/auth/password     ANY_USER
      GET  /api/users             ADMIN
      POST /api/users             ADMIN
      PUT  /api/users/{id}        ADMIN
      POST /api/users/{id}/status ADMIN
      GET  /api/customers         CUSTOMERS_VIEW
      GET  /api/customers/{id}    CUSTOMERS_VIEW
      POST /api/customers         CUSTOMERS_CREATE
      PUT  /api/customers/{id}    CUSTOMERS_EDIT
      POST /api/customers/{id}/status CUSTOMERS_EDIT
      POST /api/customers/{id}/opening-balances ADMIN
      GET  /api/invoices          INVOICES_VIEW
      POST /api/invoices          INVOICES_CREATE
      GET  /api/invoices/customers INVOICES_CREATE
      GET  /api/invoices/products INVOICES_CREATE
      GET  /api/invoices/drafts   INVOICES_CREATE
      POST /api/invoices/drafts   INVOICES_CREATE
      GET  /api/invoices/drafts/{id} INVOICES_CREATE
      DELETE /api/invoices/drafts/{id} INVOICES_CREATE
      GET  /api/invoices/{id}     INVOICES_VIEW
      GET  /api/invoices/{id}/pdf INVOICES_VIEW
      GET  /api/debtors           CUSTOMERS_VIEW
      GET  /api/audit-logs        AUDIT_LOGS_VIEW
      GET  /api/audit-logs/users  AUDIT_LOGS_VIEW
      GET  /api/reports/customers REPORTS_VIEW
      GET  /api/reports/invoices  REPORTS_VIEW
      GET  /api/reports/collection REPORTS_VIEW
      GET  /api/reports/ageing    REPORTS_VIEW
      GET  /api/reports/customer-details REPORTS_VIEW
      GET  /api/reports/customers.pdf REPORTS_VIEW
      GET  /api/reports/invoices.pdf REPORTS_VIEW
      GET  /api/reports/collection.pdf REPORTS_VIEW
      GET  /api/reports/ageing.pdf REPORTS_VIEW
      GET  /api/reports/customer-details.pdf REPORTS_VIEW
      POST /api/invoices/{id}/void INVOICES_EDIT
      POST /api/invoices/{id}/correct INVOICES_EDIT
      POST /api/payments          PAYMENTS_CREATE
      POST /api/payments/preview  PAYMENTS_CREATE
      GET  /api/payments/{id}     PAYMENTS_VIEW
      GET  /api/payments/{id}/pdf PAYMENTS_VIEW
      POST /api/payments/{id}/void PAYMENTS_EDIT
      POST /api/payments/{id}/correct PAYMENTS_EDIT
      POST /api/payments/{id}/correct/preview PAYMENTS_EDIT
      GET  /api/payments/customers PAYMENTS_CREATE
      GET  /api/payments/customers/{id} PAYMENTS_CREATE
      GET  /api/settings          ADMIN
      PUT  /api/settings          ADMIN
      GET  /api/brand-names       ADMIN
      PUT  /api/brand-names       ADMIN
      GET  /api/backups           ADMIN
      GET  /api/backups/status    ADMIN
      GET  /api/checks            ADMIN
      POST /api/backups           ADMIN
      GET  /api/backups/{id}/file ADMIN
      GET  /api/google-drive      ADMIN
      POST /api/google-drive/connection ADMIN
      POST /api/google-drive/connection/check ADMIN
      POST /api/google-drive/connection/confirm ADMIN
      DELETE /api/google-drive/connection ADMIN
      POST /api/google-drive/upload ADMIN
      GET  /api/categories        PRODUCTS_VIEW
      POST /api/categories        PRODUCTS_CREATE
      PUT  /api/categories/{id}   PRODUCTS_EDIT
      DELETE /api/categories/{id} PRODUCTS_EDIT
      GET  /api/products          PRODUCTS_VIEW
      POST /api/products          PRODUCTS_CREATE
      PUT  /api/products/{id}     PRODUCTS_EDIT
      POST /api/products/{id}/status PRODUCTS_EDIT
      GET  /api/products/{id}/image PRODUCTS_VIEW
      PUT  /api/products/{id}/image PRODUCTS_EDIT
      DELETE /api/products/{id}/image PRODUCTS_EDIT
      """;

  /** The endpoints of {@link Examples}, one for each kind of permission. */
  private static final String EXAMPLES =
      """
      GET  /api/examples/customers          CUSTOMERS_VIEW
      POST /api/examples/invoices           INVOICES_CREATE
      POST /api/examples/payments           PAYMENTS_CREATE
      POST /api/examples/payments/{id}/void PAYMENTS_EDIT
      GET  /api/examples/reports            REPORTS_VIEW
      GET  /api/examples/settings           ADMIN
      """;

  private static final String STOP = "stopBeforeTheController";

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private PasswordEncoder passwordEncoder;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping mapping;

  // ---- every endpoint is declared

  @Test
  void everyEndpointDeclaresThePermissionOfTheList() {
    assertThat(declared(false)).isEqualTo(parse(ENDPOINTS));
  }

  /** The proof that the test above fails for a forgotten permission: the same search finds one. */
  @Test
  void anEndpointWithoutAPermissionIsFound() {
    Map<String, String> expected = parse(EXAMPLES);
    expected.put("GET /api/examples/forgotten", "NOT DECLARED");
    assertThat(declared(true)).isEqualTo(expected);
  }

  @Test
  void anEndpointWithoutAPermissionIsRefusedForEveryone() throws Exception {
    for (Role role : Role.values()) {
      refused(get("/api/examples/forgotten"), CurrentUserTest.user(role, Set.of()));
    }
  }

  // ---- the matrix

  static Stream<String> endpoints() {
    return Stream.of(ENDPOINTS, EXAMPLES).flatMap(String::lines);
  }

  @ParameterizedTest
  @MethodSource("endpoints")
  void everyRoleAgainstEveryEndpoint(String line) throws Exception {
    String[] parts = line.split(" +");
    Permission permission = Permission.valueOf(parts[2]);
    Set<Permission> choices = EnumSet.range(Permission.CUSTOMERS_VIEW, Permission.AUDIT_LOGS_VIEW);
    boolean choice = choices.remove(permission);
    boolean anyUser = permission == Permission.PUBLIC || permission == Permission.ANY_USER;

    int withoutLogin =
        mvc.perform(call(parts).with(anonymous())).andReturn().getResponse().getStatus();
    assertThat(withoutLogin).isEqualTo(permission == Permission.PUBLIC ? 202 : 401);
    check(parts, Role.ADMIN, Set.of(), true);
    check(parts, Role.VIEWER, Set.of(), anyUser || parts[2].endsWith("_VIEW"));
    check(parts, Role.CUSTOM, Set.of(), anyUser);
    // All the other permissions together do not open it
    check(parts, Role.CUSTOM, choices, anyUser);
    if (choice) {
      check(parts, Role.CUSTOM, Set.of(permission), true);
    }
  }

  /** Before every other check, so the answer is the same for whoever may not use the endpoint. */
  @ParameterizedTest
  @MethodSource("endpoints")
  void aTemporaryPasswordOpensOnlyItsChangeAndTheWayOut(String line) throws Exception {
    String[] parts = line.split(" +");
    boolean open =
        Set.of(
                "GET /api/auth/csrf",
                "GET /api/auth/me",
                "POST /api/auth/password",
                "POST /api/auth/logout")
            .contains(parts[0] + " " + parts[1]);
    for (Role role : Role.values()) {
      CurrentUser user = new CurrentUser(1L, "sara", "سارة", role, true, List.of());
      ResultActions answer = perform(call(parts), user);
      if (open) {
        answer.andExpect(status().isAccepted());
      } else {
        answer
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
      }
    }
  }

  private void check(String[] parts, Role role, Set<Permission> permissions, boolean allowed)
      throws Exception {
    CurrentUser user = CurrentUserTest.user(role, permissions);
    if (allowed) {
      perform(call(parts), user).andExpect(status().isAccepted());
    } else {
      refused(call(parts), user);
    }
  }

  private static MockHttpServletRequestBuilder call(String[] parts) {
    String path = parts[1].replaceAll("\\{\\w+}", "1");
    return request(HttpMethod.valueOf(parts[0]), path).with(csrf()).requestAttr(STOP, true);
  }

  // ---- details

  /** A user who may not call it learns nothing from the check of the content. */
  @Test
  void thePermissionIsCheckedBeforeTheBody() throws Exception {
    MockHttpServletRequestBuilder broken =
        post("/api/examples/invoices")
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{");
    refused(broken, CurrentUserTest.user(Role.VIEWER, Set.of()));
    perform(broken, CurrentUserTest.user(Role.ADMIN, Set.of())).andExpect(status().isBadRequest());
  }

  /** As a first payment with an invoice, which needs a second permission. */
  @Test
  void aControllerCanRequireAnotherPermission() throws Exception {
    MockHttpServletRequestBuilder invoice =
        post("/api/examples/invoices")
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}");
    refused(invoice, CurrentUserTest.user(Role.CUSTOM, Set.of(Permission.INVOICES_CREATE)));
    perform(
            invoice,
            CurrentUserTest.user(
                Role.CUSTOM, Set.of(Permission.INVOICES_CREATE, Permission.PAYMENTS_CREATE)))
        .andExpect(status().isOk());
  }

  /** With a real login and the rows of the database. */
  @Test
  void aPermissionTakenAwayIsRefusedInTheOpenSession() throws Exception {
    Long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, must_change_password)
            VALUES ('sara', ?, 'سارة', 'CUSTOM', false) RETURNING id
            """,
            Long.class,
            passwordEncoder.encode("Mahal-2026-pass"));
    jdbc.update(
        """
        INSERT INTO user_permissions (user_id, resource, can_view, can_create)
        VALUES (?, 'PAYMENTS', true, true)
        """,
        id);
    Cookie session =
        mvc.perform(
                post("/api/auth/login")
                    .with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\": \"sara\", \"password\": \"Mahal-2026-pass\"}"))
            .andExpect(status().isNoContent())
            .andReturn()
            .getResponse()
            .getCookie("SESSION");

    MockHttpServletRequestBuilder pay = post("/api/examples/payments").with(csrf()).cookie(session);
    mvc.perform(pay).andExpect(status().isOk());
    // TC-21
    mvc.perform(post("/api/examples/payments/1/void").with(csrf()).cookie(session))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

    jdbc.update("UPDATE user_permissions SET can_create = false WHERE user_id = ?", id);
    mvc.perform(pay)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
  }

  // ---- helpers

  private ResultActions perform(MockHttpServletRequestBuilder request, CurrentUser user)
      throws Exception {
    return mvc.perform(
        request.with(
            authentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()))));
  }

  private void refused(MockHttpServletRequestBuilder request, CurrentUser user) throws Exception {
    perform(request, user)
        .andExpect(status().isForbidden())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
        .andExpect(jsonPath("$.detail").value("لا تملك صلاحية لهذه العملية."));
  }

  /** What the controllers declare, read from Spring itself so that no endpoint can hide. */
  private Map<String, String> declared(boolean examples) {
    Map<String, String> found = new TreeMap<>();
    mapping
        .getHandlerMethods()
        .forEach((info, method) -> {
          boolean example = method.getBeanType() == Examples.class;
          // Only the error page of Spring Boot is not ours
          if (example == examples && !info.getPatternValues().contains("/error")) {
            for (String endpoint : names(info)) {
              found.put(endpoint, permissionOf(method));
            }
          }
        });
    return found;
  }

  private static List<String> names(RequestMappingInfo info) {
    // An endpoint without a method would answer all of them, and matches no line of the list
    Set<?> methods = info.getMethodsCondition().getMethods();
    return info.getPatternValues().stream()
        .flatMap(
            path -> (methods.isEmpty() ? Set.of("ANY") : methods).stream().map(m -> m + " " + path))
        .toList();
  }

  private static String permissionOf(HandlerMethod method) {
    Access access = method.getMethodAnnotation(Access.class);
    return access == null ? "NOT DECLARED" : access.value().name();
  }

  private static Map<String, String> parse(String list) {
    Map<String, String> endpoints = new TreeMap<>();
    list.lines()
        .map(line -> line.split(" +"))
        .forEach(parts -> endpoints.put(parts[0] + " " + parts[1], parts[2]));
    return endpoints;
  }

  /** Stands for the business endpoints of later stories. It is only in this test. */
  @RestController
  static class Examples {

    @GetMapping("/api/examples/customers")
    @Access(Permission.CUSTOMERS_VIEW)
    void customers() {}

    @PostMapping("/api/examples/invoices")
    @Access(Permission.INVOICES_CREATE)
    void invoiceWithPayment(
        @RequestBody Map<String, String> body, @AuthenticationPrincipal CurrentUser user) {
      user.require(Permission.PAYMENTS_CREATE);
    }

    @PostMapping("/api/examples/payments")
    @Access(Permission.PAYMENTS_CREATE)
    void pay() {}

    @PostMapping("/api/examples/payments/{id}/void")
    @Access(Permission.PAYMENTS_EDIT)
    void voidPayment() {}

    @GetMapping("/api/examples/reports")
    @Access(Permission.REPORTS_VIEW)
    void reports() {}

    @GetMapping("/api/examples/settings")
    @Access(Permission.ADMIN)
    void settings() {}

    @GetMapping("/api/examples/forgotten")
    void forgotten() {}
  }

  /** Answers 202 in place of the controller, after all the checks have passed. */
  @TestConfiguration(proxyBeanMethods = false)
  static class StopBeforeTheController implements WebMvcConfigurer, HandlerInterceptor {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
      registry.addInterceptor(this).order(Ordered.LOWEST_PRECEDENCE);
    }

    @Override
    public boolean preHandle(
        HttpServletRequest request, HttpServletResponse response, Object handler) {
      if (request.getAttribute(STOP) == null) {
        return true;
      }
      response.setStatus(HttpServletResponse.SC_ACCEPTED);
      return false;
    }
  }
}
