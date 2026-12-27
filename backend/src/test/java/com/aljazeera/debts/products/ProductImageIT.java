package com.aljazeera.debts.products;

import static com.aljazeera.debts.products.TestPhotos.quarters;
import static com.aljazeera.debts.products.TestPhotos.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.users.Role;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** The photo of a product (NFR-10): the row, its log and the files together. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProductImageIT {

  private static final byte[] PHOTO = quarters("jpeg", 800, 600);
  private static final String PASSWORD = "Mahal-2026-pass";

  @TempDir private static Path directory;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;
  @Autowired private ProductService products;
  @Autowired private PasswordEncoder passwordEncoder;
  @LocalServerPort private int port;

  private CurrentUser actor;
  private long product;

  @DynamicPropertySource
  static void images(DynamicPropertyRegistry properties) {
    // Not there yet: the application makes it
    properties.add("app.images-dir", () -> directory.resolve("images").toString());
  }

  @BeforeEach
  void oneProductWithoutAPhoto() {
    long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, must_change_password)
            VALUES ('photos-' || nextval('invoice_no_seq'), ?, 'سارة', 'ADMIN', false)
            RETURNING id
            """,
            Long.class,
            passwordEncoder.encode(PASSWORD));
    actor = new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
    product =
        jdbc.queryForObject(
            """
            INSERT INTO products (category_id, name, default_price)
            SELECT min(id), 'سلعة مصورة', 5 FROM categories RETURNING id
            """,
            Long.class);
  }

  @AfterEach
  void nothingStays() throws Exception {
    remove(product);
    jdbc.update("DELETE FROM products WHERE id = ?", product);
    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", actor.id());
    assertThat(files()).isEmpty();
  }

  // ---- upload and show

  @ParameterizedTest
  @ValueSource(strings = {"image/jpeg", "image/png", "text/html", "application/octet-stream"})
  void thePhotoIsSavedWhateverItsDeclaredType(String type) throws Exception {
    mvc.perform(
            put("/api/products/{id}/image", product)
                .with(authentication(token()))
                .with(csrf())
                .contentType(type)
                .content(PHOTO))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));

    String name = imagePath();
    // Only what the server chose
    assertThat(name).matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.jpg");
    assertThat(files()).containsExactly(name.replace(".jpg", "-thumb.jpg"), name);
    assertThat(read(show("").andReturn().getResponse().getContentAsByteArray()).getWidth())
        .isEqualTo(800);
    assertThat(read(show("thumb").andReturn().getResponse().getContentAsByteArray()).getWidth())
        .isEqualTo(400);
    mvc.perform(get("/api/products").param("q", "سلعة مصورة").with(authentication(token())))
        .andExpect(jsonPath("$.items[0].image").value(name));
  }

  @Test
  void theBrowserKeepsThePhotoButAsksEveryTime() throws Exception {
    save(PHOTO).andExpect(status().isNoContent());
    String old = imagePath();
    show("thumb")
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.IMAGE_JPEG))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("Cache-Control", "no-cache, private"))
        .andExpect(header().string("ETag", "\"" + old + "\""));
    showAgain(old).andExpect(status().isNotModified()).andExpect(content().string(""));

    save(quarters("png", 40, 30)).andExpect(status().isNoContent());
    byte[] shown =
        showAgain(old).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    assertThat(read(shown).getWidth()).isEqualTo(40);
  }

  private ResultActions showAgain(String known) throws Exception {
    return mvc.perform(
        get("/api/products/{id}/image?size=thumb", product)
            .header("If-None-Match", "\"" + known + "\"")
            .with(authentication(token())));
  }

  @Test
  void aNewPhotoReplacesTheFilesOfTheOldOne() throws Exception {
    save(PHOTO);
    String first = imagePath();
    save(TestPhotos.WEBP).andExpect(status().isNoContent());
    String second = imagePath();
    assertThat(second).isNotEqualTo(first);
    assertThat(files()).containsExactly(second.replace(".jpg", "-thumb.jpg"), second);
    assertThat(logs())
        .containsExactly(
            "UPDATE {\"image\": null} {\"image\": \"%s\"}".formatted(first),
            "UPDATE {\"image\": \"%s\"} {\"image\": \"%s\"}".formatted(first, second));
  }

  @Test
  void theOtherChangesKeepThePhoto() throws Exception {
    Instant seen =
        jdbc.queryForObject(
                "SELECT updated_at FROM products WHERE id = ?", Timestamp.class, product)
            .toInstant();
    save(PHOTO);
    String name = imagePath();
    long category =
        jdbc.queryForObject("SELECT category_id FROM products WHERE id = ?", Long.class, product);
    // As it was before the photo, which is not an edit of the product (#145)
    products.update(
        actor.id(),
        product,
        new ProductRequest("سلعة مصورة", category, null, null, null, "6", seen));
    products.changeStatus(actor.id(), product, false);
    assertThat(imagePath()).isEqualTo(name);
    show("").andExpect(status().isOk());
  }

  // ---- remove

  @Test
  void aRemovedPhotoLeavesNothingAndIsLoggedOnce() throws Exception {
    save(PHOTO);
    String name = imagePath();
    remove(product).andExpect(status().isNoContent()).andExpect(content().string(""));
    remove(product).andExpect(status().isNoContent());
    assertThat(imagePath()).isNull();
    assertThat(files()).isEmpty();
    notFound(show(""), "IMAGE_NOT_FOUND", "لا توجد صورة لهذه السلعة");
    assertThat(logs()).hasSize(2);
    assertThat(logs().getLast())
        .isEqualTo("UPDATE {\"image\": \"%s\"} {\"image\": null}".formatted(name));
  }

  @Test
  void whatDoesNotExistIsNotFound() throws Exception {
    notFound(show(""), "IMAGE_NOT_FOUND", "لا توجد صورة لهذه السلعة");
    for (MockHttpServletRequestBuilder request :
        List.of(
            get("/api/products/-1/image"),
            put("/api/products/-1/image").content(PHOTO),
            delete("/api/products/-1/image"))) {
      notFound(
          mvc.perform(request.with(authentication(token())).with(csrf())),
          "PRODUCT_NOT_FOUND",
          "السلعة غير موجودة");
    }
    assertThat(files()).isEmpty();
  }

  /** Only the database was restored, for example. The list then shows the placeholder. */
  @Test
  void aLostFileIsNotFoundAndCanBeReplaced() throws Exception {
    save(PHOTO);
    for (String file : files()) {
      Files.delete(directory.resolve("images", file));
    }
    notFound(show("thumb"), "IMAGE_NOT_FOUND", "لا توجد صورة لهذه السلعة");
    save(PHOTO).andExpect(status().isNoContent());
    show("thumb").andExpect(status().isOk());
  }

  // ---- refused

  /** TC-22 */
  @Test
  void aFileThatIsNotAPhotoIsRefusedAndTheOldPhotoStays() throws Exception {
    save(PHOTO);
    String name = imagePath();
    String message = "اختر صورة بصيغة JPG أو PNG أو WebP";
    save("<script>alert(1)</script>".getBytes())
        .andExpect(status().isUnprocessableContent())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("IMAGE_TYPE_NOT_ALLOWED"))
        .andExpect(jsonPath("$.detail").value(message))
        .andExpect(jsonPath("$.errors", is(Map.of("image", message))));
    assertThat(imagePath()).isEqualTo(name);
    assertThat(files()).hasSize(2);
    assertThat(logs()).hasSize(1);
  }

  /** The name comes with a form, and a form is not a photo. */
  @Test
  void aFormWithAFileNameIsRefused() throws Exception {
    mvc.perform(
            multipart(HttpMethod.PUT, "/api/products/{id}/image", product)
                .file(new MockMultipartFile("file", "../../etc/x.jpg", "image/jpeg", PHOTO))
                .with(authentication(token()))
                .with(csrf()))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("IMAGE_TYPE_NOT_ALLOWED"));
    assertThat(files()).isEmpty();
  }

  /** Through the real server, which may close the connection of a body that nobody reads. */
  @ParameterizedTest
  @ValueSource(ints = {5 * 1024 * 1024 + 1, 60 * 1024 * 1024})
  void aBigFileGetsAnArabicAnswer(int size) throws Exception {
    try (HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
      String username =
          jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, actor.id());
      byte[] login =
          "{\"username\": \"%s\", \"password\": \"%s\"}".formatted(username, PASSWORD).getBytes();
      assertThat(send(browser, "POST", "/api/auth/login", login).statusCode()).isEqualTo(204);

      HttpResponse<String> answer =
          send(browser, "PUT", "/api/products/" + product + "/image", new byte[size]);
      assertThat(answer.statusCode()).isEqualTo(422);
      assertThat(answer.body()).contains("IMAGE_TOO_BIG", "حجم الصورة أكبر من 5 ميجابايت");
      assertThat(send(browser, "PUT", "/api/products/" + product + "/image", PHOTO).statusCode())
          .isEqualTo(204);
    }
  }

  private HttpResponse<String> send(HttpClient browser, String method, String path, byte[] body)
      throws Exception {
    String server = "http://127.0.0.1:" + port;
    String csrf =
        browser
            .send(
                HttpRequest.newBuilder(URI.create(server + "/api/auth/csrf")).build(),
                BodyHandlers.ofString())
            .body();
    return browser.send(
        HttpRequest.newBuilder(URI.create(server + path))
            .header("X-CSRF-TOKEN", csrf.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1"))
            .header("Content-Type", path.endsWith("login") ? "application/json" : "image/jpeg")
            .method(method, BodyPublishers.ofByteArray(body))
            .build(),
        BodyHandlers.ofString());
  }

  // ---- the files follow the transaction

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogNeitherTheRowNorTheFilesChange() throws Exception {
    save(PHOTO);
    String name = imagePath();
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> 'UPDATE') NOT VALID");
    try {
      assertThat(catchThrowable(() -> save(TestPhotos.WEBP))).isNotNull();
      assertThat(catchThrowable(() -> remove(product))).isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    assertThat(imagePath()).isEqualTo(name);
    assertThat(files()).containsExactly(name.replace(".jpg", "-thumb.jpg"), name);
    show("").andExpect(status().isOk());
  }

  @Test
  void theOldFilesStayUntilTheCommit() throws Exception {
    save(PHOTO);
    tx.executeWithoutResult(status -> {
      products.saveImage(actor.id(), product, new ProductImage(PHOTO, PHOTO));
      assertThat(files()).hasSize(4);
      products.removeImage(actor.id(), product);
      assertThat(files()).hasSize(4);
      status.setRollbackOnly();
    });
    assertThat(files()).hasSize(2);
    show("").andExpect(status().isOk());
  }

  @Test
  void photosSavedAtOnceLeaveOnlyTheLast() throws Exception {
    List<Callable<Integer>> work = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      byte[] photo = quarters("png", 40 + i, 30);
      work.add(() -> save(photo).andReturn().getResponse().getStatus());
    }
    try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
      for (Future<Integer> answer : threads.invokeAll(work, 60, TimeUnit.SECONDS)) {
        assertThat(answer.get()).isEqualTo(204);
      }
    }
    assertThat(files()).hasSize(2).contains(imagePath());
    assertThat(logs()).hasSize(8);
  }

  // ---- helpers

  private ResultActions save(byte[] file) throws Exception {
    return mvc.perform(
        put("/api/products/{id}/image", product)
            .with(authentication(token()))
            .with(csrf())
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .content(file));
  }

  private ResultActions show(String size) throws Exception {
    return mvc.perform(
        get("/api/products/{id}/image", product).param("size", size).with(authentication(token())));
  }

  private ResultActions remove(long id) throws Exception {
    return mvc.perform(
        delete("/api/products/{id}/image", id).with(authentication(token())).with(csrf()));
  }

  private static void notFound(ResultActions answer, String code, String message) throws Exception {
    answer
        .andExpect(status().isNotFound())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value(code))
        .andExpect(jsonPath("$.detail").value(message));
  }

  private UsernamePasswordAuthenticationToken token() {
    return UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of());
  }

  private String imagePath() {
    return jdbc.queryForObject(
        "SELECT image_path FROM products WHERE id = ?", String.class, product);
  }

  /** In order: the thumbnail, then the photo. */
  private static List<String> files() {
    try (Stream<Path> files = Files.list(directory.resolve("images"))) {
      return files.map(file -> file.getFileName().toString()).sorted().toList();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private List<String> logs() {
    return jdbc.query(
        """
        SELECT action, old_values::text, new_values::text FROM audit_logs
        WHERE entity_type = 'PRODUCT' AND entity_id = ? AND user_id = ? ORDER BY id
        """,
        (row, n) -> row.getString(1) + " " + row.getString(2) + " " + row.getString(3),
        product,
        actor.id());
  }
}
