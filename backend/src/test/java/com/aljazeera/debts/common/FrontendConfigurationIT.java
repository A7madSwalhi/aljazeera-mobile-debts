package com.aljazeera.debts.common;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Uses the small index.html and app.js in src/test/resources/static. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class FrontendConfigurationIT {

  @Autowired private MockMvc mvc;

  @Test
  void homeIsTheIndexPage() throws Exception {
    mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"/customers", "/customers/", "/invoices/new", "/customers/12", "/no-such-page"})
  void pageAddressesOpenTheIndexPage(String path) throws Exception {
    mvc.perform(get(path))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
        .andExpect(content().string(containsString("test index")));
  }

  @Test
  void existingFilesAreServed() throws Exception {
    mvc.perform(get("/assets/app.js"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("test asset")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/actuator",
        "/actuator/env",
        "/assets/old-build.js",
        "/assets/old-build",
        "/favicon.ico",
        "/customers/photo.png"
      })
  void everythingElseMissingStaysNotFound(String path) throws Exception {
    mvc.perform(get(java.net.URI.create(path)).accept(MediaType.TEXT_HTML))
        .andExpect(status().isNotFound())
        .andExpect(content().string(not(containsString("test index"))));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api", "/api/", "/api/no-such-endpoint", "/api/no-such-endpoint/12"})
  void aMissingApiAddressIsNeverThePage(String path) throws Exception {
    mvc.perform(get(path).with(user("owner")).accept(MediaType.TEXT_HTML))
        .andExpect(status().isNotFound())
        .andExpect(content().string(not(containsString("test index"))));
  }

  /** Spring Security refuses the address itself, before any file is looked up. */
  @ParameterizedTest
  @ValueSource(strings = {"/../application.yaml", "/%2e%2e/application.yaml"})
  void leavingTheFolderIsRefused(String path) throws Exception {
    mvc.perform(get(java.net.URI.create(path)).accept(MediaType.TEXT_HTML))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(""));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/assets/app.js", "/customers"})
  void theBrowserKeepsFilesButChecksThem(String path) throws Exception {
    mvc.perform(get(path)).andExpect(header().string("Cache-Control", "no-cache"));
  }

  @Test
  void postingToAPageAddressIsRefused() throws Exception {
    mvc.perform(post("/customers").with(csrf())).andExpect(status().isMethodNotAllowed());
  }
}
