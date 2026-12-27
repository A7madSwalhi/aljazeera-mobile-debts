package com.aljazeera.debts.backup;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Google on this computer, as its documentation describes it: signing in with a code, and the part
 * of Drive that we use. Nothing in the tests reaches the real one.
 *
 * <p>With {@link #main} it runs alone, for a try of the whole system without internet.
 */
final class FakeGoogle implements AutoCloseable {

  static final String CLIENT_ID = "1234567890-abc123def456.apps.googleusercontent.com";
  static final String CLIENT_SECRET = "GOCSPX-fake_client-secret";
  static final String REFRESH = "1//fake-refresh-token";
  static final String ACCESS = "ya29.fake-access-token";
  static final String DEVICE = "fake-device-code";
  static final String ACCOUNT = "shop@example.com";
  private static final String FOLDER = "application/vnd.google-apps.folder";
  private static final JsonMapper JSON = new JsonMapper();

  /** What happens to the next part of an upload. */
  enum Trouble {
    /** Half of it arrives, and then the line breaks. */
    CUT,
    /** All of it arrives, and only the answer is lost. */
    ANSWER_LOST,
    /** Half of it counts, as Google may decide. */
    HALF,
    UNAVAILABLE,
    /** The upload is forgotten. */
    FORGOTTEN,
    /** A byte changes on the way. */
    DAMAGED
  }

  record Stored(
      String id, String name, String type, Map<String, String> properties, byte[] content) {}

  private record Upload(JsonNode file, long size, ByteArrayOutputStream received) {}

  final Map<String, Stored> files = new LinkedHashMap<>();
  final List<String> requests = new ArrayList<>();
  final Deque<Trouble> troubles = new ArrayDeque<>();

  /** authorization_pending, slow_down, access_denied, expired_token, or empty for approved. */
  String answer = "authorization_pending";

  String scope = GoogleClient.SCOPE;
  boolean revoked;
  boolean full;
  boolean driveOff;

  /** Holds the parts of uploads, to look at the rest of the system meanwhile. */
  volatile boolean slow;

  private final Map<String, Upload> uploads = new LinkedHashMap<>();
  private final HttpServer server;
  private int number;

  FakeGoogle(int port) throws IOException {
    server = HttpServer.create(new InetSocketAddress(port), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext("/", this::handle);
    server.start();
  }

  String url() {
    return "http://localhost:" + server.getAddress().getPort();
  }

  @Override
  public void close() {
    server.stop(0);
  }

  synchronized void reset() {
    files.clear();
    requests.clear();
    troubles.clear();
    uploads.clear();
    answer = "authorization_pending";
    scope = GoogleClient.SCOPE;
    revoked = false;
    full = false;
    driveOff = false;
    slow = false;
  }

  synchronized String store(
      String name, String type, Map<String, String> properties, byte[] content) {
    String id = "file-" + ++number;
    files.put(id, new Stored(id, name, type, properties, content));
    return id;
  }

  /** What was sent until now never becomes a file. */
  synchronized void forgetUploads() {
    uploads.clear();
  }

  /** Without the folders. */
  synchronized List<Stored> copies() {
    return files.values().stream().filter(file -> !file.type().equals(FOLDER)).toList();
  }

  synchronized List<String> requests() {
    return List.copyOf(requests);
  }

  private void handle(HttpExchange exchange) throws IOException {
    try (exchange) {
      byte[] body = exchange.getRequestBody().readAllBytes();
      String path = exchange.getRequestURI().getPath();
      while (slow && path.startsWith("/session/")) {
        Thread.sleep(20);
      }
      synchronized (this) {
        requests.add(exchange.getRequestMethod() + " " + path);
        Map<String, String> query = form(exchange.getRequestURI().getRawQuery());
        if (path.startsWith("/session/")) {
          part(exchange, path.substring("/session/".length()), body);
        } else if (path.equals("/device/code") || path.equals("/token")) {
          signIn(exchange, path, form(new String(body, StandardCharsets.UTF_8)));
        } else if (path.startsWith("/fake/")) {
          answer = path.equals("/fake/approve") ? "" : answer;
          reply(exchange, 200, Map.of("copies", copies().stream().map(Stored::name).toList()));
        } else if (!("Bearer " + ACCESS)
            .equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
          refuse(exchange, 401, "authError");
        } else if (driveOff) {
          refuse(exchange, 403, "accessNotConfigured");
        } else {
          drive(exchange, path, query, body);
        }
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void signIn(HttpExchange exchange, String path, Map<String, String> form)
      throws IOException {
    if (!CLIENT_ID.equals(form.get("client_id"))) {
      reply(exchange, 401, Map.of("error", "invalid_client"));
    } else if (path.equals("/device/code")) {
      reply(
          exchange,
          200,
          Map.of(
              "device_code",
              DEVICE,
              "user_code",
              "GQVQ-JKEC",
              "verification_url",
              "https://www.google.com/device",
              "expires_in",
              1800,
              "interval",
              0));
    } else if (!CLIENT_SECRET.equals(form.get("client_secret"))) {
      reply(exchange, 401, Map.of("error", "invalid_client"));
    } else if ("refresh_token".equals(form.get("grant_type"))) {
      if (revoked || !REFRESH.equals(form.get("refresh_token"))) {
        reply(exchange, 400, Map.of("error", "invalid_grant"));
      } else {
        reply(exchange, 200, Map.of("access_token", ACCESS, "expires_in", 3600, "scope", scope));
      }
    } else if (!DEVICE.equals(form.get("device_code"))) {
      reply(exchange, 400, Map.of("error", "invalid_grant"));
    } else if (!answer.isEmpty()) {
      int status = answer.equals("authorization_pending") ? 428 : 403;
      reply(exchange, status, Map.of("error", answer, "error_description", "Precondition"));
    } else {
      reply(
          exchange,
          200,
          Map.of(
              "access_token", ACCESS,
              "expires_in", 3600,
              "refresh_token", REFRESH,
              "scope", scope,
              "token_type", "Bearer"));
    }
  }

  private void drive(HttpExchange exchange, String path, Map<String, String> query, byte[] body)
      throws IOException {
    String method = exchange.getRequestMethod();
    String id = path.substring(path.lastIndexOf('/') + 1);
    if (path.equals("/drive/v3/about")) {
      reply(exchange, 200, Map.of("user", Map.of("emailAddress", ACCOUNT)));
    } else if (path.equals("/upload/drive/v3/files")) {
      if (full) {
        refuse(exchange, 403, "storageQuotaExceeded");
        return;
      }
      String session = "s" + ++number;
      uploads.put(
          session,
          new Upload(
              JSON.readTree(body),
              Long.parseLong(exchange.getRequestHeaders().getFirst("X-Upload-Content-Length")),
              new ByteArrayOutputStream()));
      exchange.getResponseHeaders().set("Location", url() + "/session/" + session);
      exchange.sendResponseHeaders(200, -1);
    } else if (path.equals("/drive/v3/files") && method.equals("POST")) {
      JsonNode folder = JSON.readTree(body);
      reply(
          exchange,
          200,
          Map.of(
              "id",
              store(folder.path("name").asString(), FOLDER, properties(folder), new byte[0])));
    } else if (path.equals("/drive/v3/files")) {
      list(exchange, query);
    } else if (!files.containsKey(id)) {
      refuse(exchange, 404, "notFound");
    } else if (method.equals("DELETE")) {
      files.remove(id);
      exchange.sendResponseHeaders(204, -1);
    } else {
      reply(exchange, 200, describe(files.get(id)));
    }
  }

  /** Two on a page, so that the second page is needed. */
  private void list(HttpExchange exchange, Map<String, String> query) throws IOException {
    String q = query.get("q");
    if (!q.contains("trashed = false")) {
      refuse(exchange, 400, "badRequest");
      return;
    }
    String value = q.replaceAll(".*key='installation' and value='([^']*)'.*", "$1");
    boolean folders = q.contains("mimeType = ");
    List<Stored> found =
        files.values().stream()
            .filter(file -> value.equals(file.properties().get("installation")))
            .filter(file -> file.type().equals(FOLDER) == folders)
            .toList();
    int from = Integer.parseInt(query.getOrDefault("pageToken", "0"));
    int to = Math.min(from + 2, found.size());
    Map<String, Object> answer = new TreeMap<>();
    answer.put("files", found.subList(from, to).stream().map(FakeGoogle::describe).toList());
    if (to < found.size()) {
      answer.put("nextPageToken", String.valueOf(to));
    }
    reply(exchange, 200, answer);
  }

  private void part(HttpExchange exchange, String session, byte[] body) throws IOException {
    Upload upload = uploads.get(session);
    if (upload == null) {
      refuse(exchange, 404, "notFound");
      return;
    }
    String range = exchange.getRequestHeaders().getFirst("Content-Range");
    Trouble trouble = body.length == 0 ? null : troubles.poll();
    if (body.length > 0) {
      long from = Long.parseLong(range.substring("bytes ".length(), range.indexOf('-')));
      if (from != upload.received().size()) {
        refuse(exchange, 400, "badRequest");
        return;
      }
      if (trouble == Trouble.UNAVAILABLE) {
        refuse(exchange, 503, "backendError");
        return;
      }
      if (trouble == Trouble.FORGOTTEN) {
        uploads.remove(session);
        refuse(exchange, 404, "notFound");
        return;
      }
      if (trouble == Trouble.DAMAGED) {
        body[0] ^= 1;
      }
      boolean half = trouble == Trouble.CUT || trouble == Trouble.HALF;
      upload.received().write(body, 0, half ? body.length / 2 : body.length);
    }
    String id = null;
    if (upload.received().size() == upload.size()) {
      id = "of-" + session;
      files.putIfAbsent(
          id,
          new Stored(
              id,
              upload.file().path("name").asString(),
              "application/octet-stream",
              properties(upload.file()),
              upload.received().toByteArray()));
    }
    if (trouble == Trouble.CUT || trouble == Trouble.ANSWER_LOST) {
      // Closed without an answer
      return;
    }
    if (id != null) {
      reply(exchange, 200, Map.of("id", id));
      return;
    }
    if (upload.received().size() > 0) {
      exchange.getResponseHeaders().set("Range", "bytes=0-" + (upload.received().size() - 1));
    }
    exchange.sendResponseHeaders(308, -1);
  }

  private static Map<String, Object> describe(Stored file) {
    Map<String, Object> answer = new TreeMap<>();
    answer.put("id", file.id());
    answer.put("name", file.name());
    answer.put("appProperties", file.properties());
    if (!file.type().equals(FOLDER)) {
      answer.put("size", String.valueOf(file.content().length));
      answer.put("md5Checksum", md5(file.content()));
    }
    return answer;
  }

  static String md5(byte[] content) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(content));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Map<String, String> properties(JsonNode file) {
    Map<String, String> properties = new TreeMap<>();
    file.path("appProperties")
        .properties()
        .forEach(entry -> properties.put(entry.getKey(), entry.getValue().asString()));
    return properties;
  }

  private static void refuse(HttpExchange exchange, int status, String reason) throws IOException {
    reply(
        exchange,
        status,
        Map.of("error", Map.of("code", status, "errors", List.of(Map.of("reason", reason)))));
  }

  private static void reply(HttpExchange exchange, int status, Object answer) throws IOException {
    byte[] body = JSON.writeValueAsBytes(answer);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, body.length);
    exchange.getResponseBody().write(body);
  }

  private static Map<String, String> form(String text) {
    Map<String, String> values = new TreeMap<>();
    for (String pair : text == null ? new String[0] : text.split("&")) {
      int split = pair.indexOf('=');
      if (split > 0) {
        values.put(
            URLDecoder.decode(pair.substring(0, split), StandardCharsets.UTF_8),
            URLDecoder.decode(pair.substring(split + 1), StandardCharsets.UTF_8));
      }
    }
    return values;
  }

  /** The port and a folder that gets every copy. GET /fake/approve approves the code. */
  public static void main(String[] args) throws Exception {
    Path folder = Path.of(args[1]);
    try (FakeGoogle google = new FakeGoogle(Integer.parseInt(args[0]))) {
      while (true) {
        Thread.sleep(500);
        google
            .copies()
            .forEach(copy -> {
              try {
                Files.write(folder.resolve(copy.name()), copy.content());
              } catch (IOException e) {
                throw new UncheckedIOException(e);
              }
            });
      }
    }
  }
}
