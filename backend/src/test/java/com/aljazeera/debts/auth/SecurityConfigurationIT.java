package com.aljazeera.debts.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SecurityConfigurationIT {

  @LocalServerPort private int port;
  @Autowired private MockMvc mvc;
  @Autowired private ObjectProvider<UserDetailsService> generatedUsers;

  /** Over real HTTP, as the frontend does it: a token first, then the request that carries it. */
  @Test
  void theTokenFromTheServerOpensAChangingRequest() throws Exception {
    try (HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
      HttpResponse<String> answer =
          browser.send(
              HttpRequest.newBuilder(uri("/api/auth/csrf")).build(), BodyHandlers.ofString());
      assertThat(answer.statusCode()).isEqualTo(200);
      assertThat(answer.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
      assertThat(answer.headers().firstValue("Set-Cookie").orElseThrow())
          .startsWith("SESSION=")
          .contains("HttpOnly", "SameSite=Lax");
      JsonNode csrf = new JsonMapper().readTree(answer.body());
      assertThat(csrf.propertyNames()).containsExactlyInAnyOrder("headerName", "token");
      assertThat(csrf.get("headerName").asString()).isEqualTo("X-CSRF-TOKEN");

      HttpRequest.Builder setup =
          HttpRequest.newBuilder(uri("/api/setup"))
              .header("Content-Type", "application/json")
              .POST(BodyPublishers.ofString("{}"));
      assertThat(browser.send(setup.build(), BodyHandlers.ofString()).statusCode()).isEqualTo(403);
      setup.header("X-CSRF-TOKEN", csrf.get("token").asString());
      // The token is accepted, so the answer is now about the empty fields
      assertThat(browser.send(setup.build(), BodyHandlers.ofString()).statusCode()).isEqualTo(422);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "DELETE", "PATCH"})
  void aChangingRequestWithoutAValidTokenIsRefused(String method) throws Exception {
    for (var attempt :
        new RequestBuilder[] {
          request(HttpMethod.valueOf(method), "/api/setup"),
          request(HttpMethod.valueOf(method), "/api/setup").with(csrf().useInvalidToken())
        }) {
      mvc.perform(attempt)
          .andExpect(status().isForbidden())
          .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.code").value("CSRF_INVALID"))
          .andExpect(jsonPath("$.detail").value("انتهت صلاحية الطلب. حاول مرة أخرى."));
    }
  }

  @ParameterizedTest
  @CsvSource({
    "GET, /api",
    "GET, /api/",
    "GET, /api/customers",
    "GET, /api/no-such-endpoint",
    "GET, /api/setup/more",
    "GET, /api/auth/me",
    "GET, /api/auth/login",
    "POST, /api/auth/logout",
    "POST, /api/auth/csrf",
    "PUT, /api/setup",
    "DELETE, /api/setup"
  })
  void everyOtherApiAddressNeedsAUser(String method, String path) throws Exception {
    mvc.perform(request(HttpMethod.valueOf(method), path).with(csrf()).accept("text/html"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
        .andExpect(jsonPath("$.detail").value("سجّل الدخول للمتابعة."));
  }

  /** Pages, files, answers and refusals alike. */
  @ParameterizedTest
  @ValueSource(strings = {"/", "/customers", "/assets/app.js", "/api/setup", "/api/customers"})
  void everyAnswerCarriesTheSecurityHeaders(String path) throws Exception {
    mvc.perform(get(path))
        .andExpect(
            header()
                .string(
                    "Content-Security-Policy",
                    "default-src 'self'; img-src 'self' blob:; font-src 'self' data:; object-src 'none';"
                        + " base-uri 'none'; form-action 'self'; frame-ancestors 'none'"))
        .andExpect(header().string("Referrer-Policy", "same-origin"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("X-Frame-Options", "DENY"));
  }

  @Test
  void aBodyThatIsTooLongIsRefusedBeforeItFillsTheMemory() throws Exception {
    mvc.perform(login("a".repeat(900_000))).andExpect(status().isUnprocessableContent());
    mvc.perform(login("a".repeat(1_100_000)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
  }

  /** A form that cannot be decoded shows it: whoever reads it answers with an error. */
  @Test
  void aFormIsNotReadBeforeTheSecurityChecks() throws Exception {
    mvc.perform(
            put("/api/setup").contentType(MediaType.APPLICATION_FORM_URLENCODED).content("a=%zz"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
  }

  private static RequestBuilder login(String username) {
    return post("/api/auth/login")
        .with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"username\":\"" + username + "\"}");
  }

  @Test
  void aSignedInUserPassesAndGetsTheRealAnswer() throws Exception {
    mvc.perform(get("/api/no-such-endpoint").with(user("owner"))).andExpect(status().isNotFound());
  }

  @Test
  void thereIsNoGeneratedUserLoginFormOrLogoutAddress() throws Exception {
    assertThat(generatedUsers.getIfAvailable()).isNull();
    mvc.perform(get("/login")).andExpect(status().isOk());
    mvc.perform(post("/login").with(csrf())).andExpect(status().isMethodNotAllowed());
    mvc.perform(post("/logout").with(csrf())).andExpect(status().isMethodNotAllowed());
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }
}
