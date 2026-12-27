package com.aljazeera.debts.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.TestcontainersConfiguration;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.List;
import java.util.stream.Stream;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.apache.catalina.connector.Connector;
import org.apache.coyote.http11.AbstractHttp11Protocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The two doors of the shop's network setup: HTTPS for the devices, HTTP for the computer. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"server.ssl.bundle=test", "app.http-port=0"})
@Import(TestcontainersConfiguration.class)
class PlainHttpConfigurationIT {

  private static final String PASSWORD = "only-for-this-test";

  @TempDir static Path folder;

  @Autowired private ServletWebServerApplicationContext context;

  @DynamicPropertySource
  static void certificate(DynamicPropertyRegistry properties) {
    properties.add("spring.ssl.bundle.jks.test.keystore.location", () -> newKeyStore().toUri());
    properties.add("spring.ssl.bundle.jks.test.keystore.password", () -> PASSWORD);
  }

  @Test
  void overHttpsTheSessionIsSecureAndTheBrowserIsToldToStay() throws Exception {
    HttpResponse<String> answer = get(connector(true), "/api/auth/csrf");

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.headers().firstValue("Set-Cookie").orElseThrow())
        .startsWith("SESSION=")
        .contains("Secure", "HttpOnly", "SameSite=Lax");
    assertThat(answer.headers().firstValue("Strict-Transport-Security")).isPresent();
  }

  /** A Secure cookie would never come back over HTTP, and nobody could sign in on the computer. */
  @Test
  void overHttpItWorksAsWithoutTheNetwork() throws Exception {
    HttpResponse<String> answer = get(connector(false), "/api/auth/csrf");

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.headers().firstValue("Set-Cookie").orElseThrow())
        .startsWith("SESSION=")
        .contains("HttpOnly", "SameSite=Lax")
        .doesNotContain("Secure");
    assertThat(answer.headers().firstValue("Strict-Transport-Security")).isEmpty();
    assertThat(get(connector(false), "/actuator/health").body()).contains("UP");
  }

  @Test
  void bothHaveTheServerSettingsOfTheApplication() {
    assertThat(Stream.of(connector(true), connector(false)).map(this::maxSwallowSize))
        .containsExactly(100 * 1024 * 1024, 100 * 1024 * 1024);
  }

  private int maxSwallowSize(Connector connector) {
    return ((AbstractHttp11Protocol<?>) connector.getProtocolHandler()).getMaxSwallowSize();
  }

  private Connector connector(boolean https) {
    TomcatWebServer server = (TomcatWebServer) context.getWebServer();
    List<Connector> found =
        Stream.of(server.getTomcat().getService().findConnectors())
            .filter(connector ->
                ((AbstractHttp11Protocol<?>) connector.getProtocolHandler()).isSSLEnabled()
                    == https)
            .toList();
    assertThat(found).hasSize(1);
    return found.getFirst();
  }

  private static HttpResponse<String> get(Connector connector, String path) throws Exception {
    boolean https = ((AbstractHttp11Protocol<?>) connector.getProtocolHandler()).isSSLEnabled();
    URI uri =
        URI.create((https ? "https" : "http") + "://localhost:" + connector.getLocalPort() + path);
    try (HttpClient client = HttpClient.newBuilder().sslContext(trustingTheTest()).build()) {
      return client.send(HttpRequest.newBuilder(uri).build(), BodyHandlers.ofString());
    }
  }

  private static SSLContext trustingTheTest() throws Exception {
    KeyStore store = KeyStore.getInstance("PKCS12");
    try (InputStream file = Files.newInputStream(folder.resolve("test.p12"))) {
      store.load(file, PASSWORD.toCharArray());
    }
    KeyStore trusted = KeyStore.getInstance("PKCS12");
    trusted.load(null, null);
    trusted.setCertificateEntry("test", store.getCertificate("test"));
    TrustManagerFactory trust =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    trust.init(trusted);
    SSLContext context = SSLContext.getInstance("TLS");
    context.init(null, trust.getTrustManagers(), null);
    return context;
  }

  /** Made for each run: no key is kept in the repository. */
  private static Path newKeyStore() {
    Path file = folder.resolve("test.p12");
    if (Files.exists(file)) {
      return file;
    }
    try {
      Process keytool =
          new ProcessBuilder(
                  Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                  "-genkeypair",
                  "-alias",
                  "test",
                  "-keyalg",
                  "EC",
                  "-dname",
                  "CN=localhost",
                  "-ext",
                  "san=dns:localhost",
                  "-validity",
                  "2",
                  "-storetype",
                  "PKCS12",
                  "-storepass",
                  PASSWORD,
                  "-keystore",
                  file.toString())
              .redirectErrorStream(true)
              .start();
      String output = new String(keytool.getInputStream().readAllBytes());
      assertThat(keytool.waitFor()).as(output).isZero();
      return file;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
