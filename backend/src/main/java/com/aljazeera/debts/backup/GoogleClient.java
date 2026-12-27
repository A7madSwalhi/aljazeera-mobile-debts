package com.aljazeera.debts.backup;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The only place that talks to the internet: signing in with a code (OAuth for limited input
 * devices) and the files of Google Drive. It decides nothing, and nothing calls it while no ADMIN
 * is connecting or connected.
 *
 * <p>No address, token or answer goes into an exception or a log.
 */
@Component
class GoogleClient {

  /** Only the files that this application made. */
  static final String SCOPE = "https://www.googleapis.com/auth/drive.file";

  private static final Duration WAIT = Duration.ofSeconds(30);

  /** For one part of an upload, on a slow line. */
  private static final Duration UPLOAD_WAIT = Duration.ofMinutes(3);

  private static final String FILE = "id,name,size,md5Checksum,appProperties";
  private static final JsonMapper JSON = new JsonMapper();

  private final String oauth;
  private final String api;
  private final HttpClient http;

  GoogleClient(
      @Value("${app.google-oauth-url}") String oauth, @Value("${app.google-api-url}") String api) {
    this.oauth = oauth;
    this.api = api;
    // Opens no connection yet. Redirects are not followed: 308 has a meaning of its own here
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(15))
            .build();
  }

  // ---- signing in

  /**
   * @param deviceCode asks for the answer of the user. Secret
   * @param userCode the user types it at the address
   */
  record Code(String deviceCode, String userCode, String address, int expiresIn, int interval) {}

  record Token(String access, int expiresIn, String refresh, String scope) {}

  Code requestCode(String clientId) throws IOException, InterruptedException {
    JsonNode answer = signIn("/device/code", Map.of("client_id", clientId, "scope", SCOPE));
    return new Code(
        required(answer, "device_code"),
        required(answer, "user_code"),
        required(answer, "verification_url"),
        answer.path("expires_in").asInt(1800),
        answer.path("interval").asInt(5));
  }

  /** Refused with the reason authorization_pending until the user has answered. */
  Token redeem(String clientId, String clientSecret, String deviceCode)
      throws IOException, InterruptedException {
    JsonNode answer =
        signIn(
            "/token",
            Map.of(
                "client_id", clientId,
                "client_secret", clientSecret,
                "device_code", deviceCode,
                "grant_type", "urn:ietf:params:oauth:grant-type:device_code"));
    required(answer, "refresh_token");
    return token(answer);
  }

  Token refresh(GoogleConnection connection) throws IOException, InterruptedException {
    return token(
        signIn(
            "/token",
            Map.of(
                "client_id", connection.clientId(),
                "client_secret", connection.clientSecret(),
                "refresh_token", connection.refreshToken(),
                "grant_type", "refresh_token")));
  }

  private static Token token(JsonNode answer) throws GoogleException {
    return new Token(
        required(answer, "access_token"),
        answer.path("expires_in").asInt(3600),
        answer.path("refresh_token").asString(null),
        answer.path("scope").asString(""));
  }

  private JsonNode signIn(String path, Map<String, String> form)
      throws IOException, InterruptedException {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create(oauth + path))
            .timeout(WAIT)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString(query(form)))
            .build();
    return json(expect(send(request), 200));
  }

  // ---- files

  /**
   * @param properties written by us, and only seen by the application
   */
  record RemoteFile(
      String id, String name, long size, String md5, Map<String, String> properties) {}

  /** The address of the account, to show which one it is. */
  String account(String token) throws IOException, InterruptedException {
    JsonNode answer = get(token, "/drive/v3/about", Map.of("fields", "user(emailAddress)"));
    return answer.path("user").path("emailAddress").asString("");
  }

  List<RemoteFile> find(String token, String query) throws IOException, InterruptedException {
    List<RemoteFile> found = new ArrayList<>();
    String page = "";
    do {
      JsonNode answer =
          get(
              token,
              "/drive/v3/files",
              Map.of(
                  "q",
                  query,
                  "pageSize",
                  "1000",
                  "pageToken",
                  page,
                  "fields",
                  "nextPageToken,files(" + FILE + ")"));
      for (JsonNode file : answer.path("files")) {
        found.add(remoteFile(file));
      }
      page = answer.path("nextPageToken").asString("");
    } while (!page.isEmpty());
    return found;
  }

  RemoteFile file(String token, String id) throws IOException, InterruptedException {
    return remoteFile(get(token, "/drive/v3/files/" + encode(id), Map.of("fields", FILE)));
  }

  /** Returns its number. */
  String createFolder(String token, String name, Map<String, String> properties)
      throws IOException, InterruptedException {
    Map<String, Object> folder =
        Map.of(
            "name", name,
            "mimeType", "application/vnd.google-apps.folder",
            "appProperties", properties);
    HttpRequest request =
        drive(token, "/drive/v3/files?fields=id")
            .header("Content-Type", "application/json; charset=UTF-8")
            .POST(BodyPublishers.ofString(JSON.writeValueAsString(folder)))
            .build();
    return required(json(expect(send(request), 200)), "id");
  }

  /** For good, and not into the bin, where it would still use the space of the account. */
  void delete(String token, String id) throws IOException, InterruptedException {
    expect(send(drive(token, "/drive/v3/files/" + encode(id)).DELETE().build()), 200, 204, 404);
  }

  /** Returns the address that takes the parts for a week. Whoever has it can write the file. */
  URI startUpload(
      String token, String name, String folder, long size, Map<String, String> properties)
      throws IOException, InterruptedException {
    Map<String, Object> file =
        Map.of("name", name, "parents", List.of(folder), "appProperties", properties);
    HttpRequest request =
        drive(token, "/upload/drive/v3/files?uploadType=resumable&fields=id")
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("X-Upload-Content-Type", "application/octet-stream")
            .header("X-Upload-Content-Length", String.valueOf(size))
            .POST(BodyPublishers.ofString(JSON.writeValueAsString(file)))
            .build();
    String address =
        expect(send(request), 200)
            .headers()
            .firstValue("Location")
            .orElseThrow(() -> new GoogleException(GoogleProblem.BUSY, 200, "no address"));
    try {
      return URI.create(address);
    } catch (IllegalArgumentException e) {
      throw new GoogleException(GoogleProblem.BUSY, 200, "bad address");
    }
  }

  /**
   * @param received how many bytes of the file are there. The next part starts with them
   * @param id of the file when all of it is there, null before
   */
  record Progress(long received, String id) {}

  Progress sendPart(URI upload, byte[] part, int length, long from, long size)
      throws IOException, InterruptedException {
    return progress(
        upload,
        "bytes %d-%d/%d".formatted(from, from + length - 1, size),
        BodyPublishers.ofByteArray(part, 0, length),
        size);
  }

  /** After an interruption: only Google knows what arrived. */
  Progress ask(URI upload, long size) throws IOException, InterruptedException {
    return progress(upload, "bytes */" + size, BodyPublishers.noBody(), size);
  }

  private Progress progress(URI upload, String range, BodyPublisher body, long size)
      throws IOException, InterruptedException {
    HttpRequest request =
        HttpRequest.newBuilder(upload)
            .timeout(UPLOAD_WAIT)
            .header("Content-Range", range)
            .PUT(body)
            .build();
    HttpResponse<String> answer = expect(send(request), 200, 201, 308);
    if (answer.statusCode() != 308) {
      return new Progress(size, required(json(answer), "id"));
    }
    // Such as bytes=0-524287, or missing while nothing arrived
    String received = answer.headers().firstValue("Range").orElse("");
    try {
      return new Progress(
          received.isEmpty()
              ? 0
              : Long.parseLong(received.substring(received.lastIndexOf('-') + 1)) + 1,
          null);
    } catch (NumberFormatException e) {
      throw new GoogleException(GoogleProblem.BUSY, 308, "bad range");
    }
  }

  // ---- requests

  private JsonNode get(String token, String path, Map<String, String> parameters)
      throws IOException, InterruptedException {
    return json(expect(send(drive(token, path + "?" + query(parameters)).GET().build()), 200));
  }

  private HttpRequest.Builder drive(String token, String path) {
    return HttpRequest.newBuilder(URI.create(api + path))
        .timeout(WAIT)
        .header("Authorization", "Bearer " + token);
  }

  private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
    try {
      return http.send(request, BodyHandlers.ofString());
    } catch (IOException e) {
      // Not as the cause: its message may hold the address
      throw new GoogleException(GoogleProblem.UNREACHABLE, 0, e.getClass().getSimpleName());
    }
  }

  private static HttpResponse<String> expect(HttpResponse<String> answer, Integer... good)
      throws GoogleException {
    int status = answer.statusCode();
    if (List.of(good).contains(status)) {
      return answer;
    }
    String reason = reason(answer.body());
    throw new GoogleException(problem(status, reason), status, reason);
  }

  private static GoogleProblem problem(int status, String reason) {
    return switch (reason) {
      case "storageQuotaExceeded" -> GoogleProblem.FULL;
      case "accessNotConfigured" -> GoogleProblem.DRIVE_OFF;
      case "invalid_grant", "invalid_client", "unauthorized_client", "deleted_client" ->
          GoogleProblem.ENDED;
      case "rateLimitExceeded",
          "userRateLimitExceeded",
          "dailyLimitExceeded",
          "rate_limit_exceeded" ->
          GoogleProblem.BUSY;
      default ->
          status >= 500 || status == 429 || status == 408
              ? GoogleProblem.BUSY
              // A network that wants its own login first. Google does not redirect here
              : status < 400 ? GoogleProblem.UNREACHABLE : GoogleProblem.REFUSED;
    };
  }

  /** The sign-in answers {"error": "…"}, and Drive {"error": {"errors": [{"reason": "…"}]}}. */
  private static String reason(String body) {
    try {
      JsonNode answer = JSON.readTree(body);
      JsonNode error = answer.path("error");
      String reason =
          error.isObject()
              ? error.path("errors").path(0).path("reason").asString("")
              : error.asString(answer.path("error_code").asString(""));
      // A word of theirs, and nothing that could be a value
      return reason.matches("[A-Za-z_]{1,60}") ? reason : "unknown";
    } catch (JacksonException e) {
      return "unknown";
    }
  }

  private static JsonNode json(HttpResponse<String> answer) throws GoogleException {
    try {
      return JSON.readTree(answer.body());
    } catch (JacksonException e) {
      // Such as the login page of a hotel network
      throw new GoogleException(GoogleProblem.UNREACHABLE, answer.statusCode(), "not JSON");
    }
  }

  private static String required(JsonNode answer, String field) throws GoogleException {
    String value = answer.path(field).asString("");
    if (value.isEmpty()) {
      throw new GoogleException(GoogleProblem.BUSY, 200, "no " + field);
    }
    return value;
  }

  private static RemoteFile remoteFile(JsonNode file) throws GoogleException {
    Map<String, String> properties =
        file.path("appProperties").properties().stream()
            .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().asString("")));
    return new RemoteFile(
        required(file, "id"),
        file.path("name").asString(""),
        // A number as text
        file.path("size").asLong(0),
        file.path("md5Checksum").asString(""),
        properties);
  }

  private static String query(Map<String, String> values) {
    return values.entrySet().stream()
        .filter(entry -> !entry.getValue().isEmpty())
        .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
        .collect(Collectors.joining("&"));
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
