package com.aljazeera.debts.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.backup.FakeGoogle.Stored;
import com.aljazeera.debts.backup.FakeGoogle.Trouble;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** FR-25 against a Google on this computer. AccessIT tries the permissions. */
@SpringBootTest
// The requests of a failed test would be printed with the secret that they send
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import({TestcontainersConfiguration.class, RestoreDatabases.class, RestoreService.class})
@ExtendWith(OutputCaptureExtension.class)
class GoogleDriveIT {

  private static final Instant NOW = Instant.parse("2026-12-26T20:30:00Z");
  private static final MovableClock CLOCK = new MovableClock(NOW);
  private static final FakeGoogle GOOGLE = google();

  @TempDir private static Path directory;

  @TestBean private Clock clock;
  @MockitoSpyBean private AuditService auditService;

  @Autowired private MockMvc mvc;
  @Autowired private BackupService backups;
  @Autowired private BackupFiles files;
  @Autowired private GoogleUploads uploads;
  @Autowired private GoogleConnectionFile connections;
  @Autowired private RestoreService restores;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private PostgreSQLContainer postgres;

  private CurrentUser actor;

  static Clock clock() {
    return CLOCK;
  }

  private static FakeGoogle google() {
    try {
      return new FakeGoogle(0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @DynamicPropertySource
  static void places(DynamicPropertyRegistry properties) {
    properties.add("app.images-dir", () -> directory.resolve("images").toString());
    properties.add("app.backups-dir", () -> folder().toString());
    properties.add("app.google-dir", () -> directory.resolve("google").toString());
    properties.add("app.pg-dump", () -> directory.resolve("pg_dump").toString());
    properties.add("app.google-oauth-url", GOOGLE::url);
    properties.add("app.google-api-url", GOOGLE::url);
    properties.add("app.google-pause", () -> "1ms");
  }

  @BeforeEach
  void anAdmin() throws Exception {
    CLOCK.now = NOW;
    Path script = directory.resolve("pg_dump");
    Files.writeString(
        script,
        "#!/bin/sh\nexec docker exec -e PGUSER -e PGDATABASE -e PGPASSWORD %s pg_dump \"$@\"\n"
            .formatted(postgres.getContainerId()));
    Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
    actor = admin();
  }

  private CurrentUser admin() {
    long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('drive-' || nextval('invoice_no_seq'), 'hash', 'سارة', 'VIEWER') RETURNING id
            """,
            Long.class);
    return new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
  }

  @AfterEach
  void nothingStays() throws Exception {
    reset(auditService);
    GOOGLE.slow = false;
    uploads.cancel();
    connections.delete();
    // A start that was not finished
    call(delete("/api/google-drive/connection"));
    GOOGLE.reset();
    jdbc.update("DELETE FROM backups");
    if (Files.isDirectory(folder())) {
      for (Path file : inFolder()) {
        Files.delete(file);
      }
    }
  }

  @AfterAll
  static void stop() {
    GOOGLE.close();
  }

  // ---- without a connection

  /** Everything that runs by itself or on opening a page, with an ear on all web requests. */
  @Test
  void withoutAConnectionNothingGoesToTheInternet() throws Exception {
    List<URI> asked = new CopyOnWriteArrayList<>();
    ProxySelector before = ProxySelector.getDefault();
    ProxySelector.setDefault(
        new ProxySelector() {
          @Override
          public List<Proxy> select(URI uri) {
            if (uri.getScheme().startsWith("http")) {
              asked.add(uri);
            }
            return List.of(Proxy.NO_PROXY);
          }

          @Override
          public void connectFailed(URI uri, SocketAddress address, IOException e) {}
        });
    try {
      backups.createIfDue();
      new BackupSchedule(backups, uploads).lookForUpload();
      uploads.await(Duration.ofSeconds(10));
      call(get("/api/google-drive")).andExpect(jsonPath("$.state").value("NONE"));
      call(get("/api/backups/status")).andExpect(jsonPath("$.problem").isEmpty());
      call(post("/api/google-drive/upload"))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("GOOGLE_NOT_CONNECTED"));
    } finally {
      ProxySelector.setDefault(before);
    }
    assertThat(asked).isEmpty();
    assertThat(GOOGLE.requests()).isEmpty();
    assertThat(directory.resolve("google/connection.json")).doesNotExist();
  }

  // ---- connecting

  @Test
  void theConnectionIsCompleteOnlyAfterThePasswordIsSaved(CapturedOutput output) throws Exception {
    automatic();
    start()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.state").value("CODE"))
        .andExpect(jsonPath("$.code.userCode").value("GQVQ-JKEC"))
        .andExpect(jsonPath("$.code.address").value("https://www.google.com/device"))
        .andExpect(jsonPath("$.code.expiresAt").value("2026-12-26T21:00:00Z"));
    check().andExpect(jsonPath("$.state").value("CODE"));
    GOOGLE.answer = "slow_down";
    // The next question would wait five seconds more
    check().andExpect(jsonPath("$.state").value("CODE"));
    start();

    GOOGLE.answer = "";
    String answer =
        check()
            .andExpect(jsonPath("$.state").value("PASSWORD"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String password = JsonPath.read(answer, "$.password");
    assertThat(password).matches("([a-z2-9]{4}-){4}[a-z2-9]{4}");
    // Nothing is connected yet, and the password is not shown again
    assertThat(connections.read()).isNull();
    assertThat(GOOGLE.copies()).isEmpty();
    call(get("/api/google-drive"))
        .andExpect(jsonPath("$.state").value("PASSWORD"))
        .andExpect(jsonPath("$.password").isEmpty());
    check().andExpect(status().isConflict());

    String connected =
        call(post("/api/google-drive/connection/confirm"))
            .andExpect(jsonPath("$.state").value("CONNECTED"))
            .andExpect(jsonPath("$.account").value(FakeGoogle.ACCOUNT))
            .andExpect(jsonPath("$.password").isEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();
    uploads.await(Duration.ofSeconds(20));
    assertThat(GOOGLE.copies()).hasSize(1);
    assertThat(auditLines())
        .containsExactly("CONNECT null null {\"googleAccount\": \"shop@example.com\"}");

    // Where the secrets are, and where they are not
    Path file = directory.resolve("google/connection.json");
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
        .isEqualTo("rw-------");
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file.getParent())))
        .isEqualTo("rwx------");
    assertThat(Files.readString(file)).contains(FakeGoogle.REFRESH).doesNotContain(password);
    String key = JsonPath.read(Files.readString(file), "$.key.secret");
    String[] secrets = {
      password,
      key,
      FakeGoogle.REFRESH,
      FakeGoogle.ACCESS,
      FakeGoogle.CLIENT_SECRET,
      FakeGoogle.DEVICE,
      "/session/"
    };
    assertThat(output.getAll()).doesNotContain(secrets);
    assertThat(connected).doesNotContain(secrets);
    assertThat(connections.read().toString()).doesNotContain(secrets);
    assertThat(everyRow()).doesNotContain(secrets);
  }

  @Test
  void refusedExpiredAndWrongClientsLeaveNothing() throws Exception {
    start();
    GOOGLE.answer = "access_denied";
    check().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GOOGLE_REFUSED"));
    check().andExpect(jsonPath("$.code").value("GOOGLE_CODE_OVER"));

    start();
    GOOGLE.answer = "expired_token";
    check().andExpect(jsonPath("$.code").value("GOOGLE_CODE_OVER"));

    // Without asking Google
    start();
    CLOCK.now = NOW.plusSeconds(1800);
    int asked = GOOGLE.requests().size();
    call(get("/api/google-drive")).andExpect(jsonPath("$.state").value("NONE"));
    check().andExpect(jsonPath("$.code").value("GOOGLE_CODE_OVER"));
    assertThat(GOOGLE.requests()).hasSize(asked);

    // Approved, but without the permission for the files
    GOOGLE.answer = "";
    GOOGLE.scope = "openid";
    start();
    check().andExpect(jsonPath("$.code").value("GOOGLE_REFUSED"));
    GOOGLE.scope = GoogleClient.SCOPE;
    GOOGLE.driveOff = true;
    start();
    check().andExpect(jsonPath("$.code").value("GOOGLE_DRIVE_OFF"));

    start("999-other.apps.googleusercontent.com", FakeGoogle.CLIENT_SECRET)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("GOOGLE_CLIENT_REFUSED"));
    start(FakeGoogle.CLIENT_ID, "GOCSPX-another-secret");
    check().andExpect(jsonPath("$.code").value("GOOGLE_CLIENT_REFUSED"));
    asked = GOOGLE.requests().size();
    start("shop", "")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors.clientId").exists())
        .andExpect(jsonPath("$.errors.clientSecret").exists());
    assertThat(GOOGLE.requests()).hasSize(asked);

    assertThat(connections.read()).isNull();
    assertThat(auditLines()).isEmpty();
  }

  /** The password belongs to who started, and the last start counts. */
  @Test
  void anotherAdminCannotGoOnWithIt() throws Exception {
    CurrentUser first = actor;
    start();
    GOOGLE.answer = "";
    actor = admin();
    call(get("/api/google-drive")).andExpect(jsonPath("$.state").value("NONE"));
    check().andExpect(jsonPath("$.code").value("GOOGLE_CODE_OVER"));
    actor = first;
    check().andExpect(jsonPath("$.state").value("PASSWORD"));
    call(delete("/api/google-drive/connection")).andExpect(jsonPath("$.state").value("NONE"));
    call(post("/api/google-drive/connection/confirm")).andExpect(status().isConflict());
    assertThat(auditLines()).isEmpty();
  }

  @Test
  void withoutItsLineInTheLogNothingIsConnected() throws Exception {
    start();
    GOOGLE.answer = "";
    check();
    theLogFails();
    assertThatThrownBy(() -> call(post("/api/google-drive/connection/confirm")))
        .hasRootCauseMessage("no log");
    assertThat(connections.read()).isNull();
    reset(auditService);
    call(post("/api/google-drive/connection/confirm")).andExpect(status().isOk());

    theLogFails();
    assertThatThrownBy(() -> call(delete("/api/google-drive/connection")))
        .hasRootCauseMessage("no log");
    assertThat(connections.read()).isNotNull();
  }

  @Test
  void disconnectingForgetsTheKeysAndLeavesTheCopies() throws Exception {
    automatic();
    connect();
    call(delete("/api/google-drive/connection")).andExpect(jsonPath("$.state").value("NONE"));
    assertThat(directory.resolve("google/connection.json")).doesNotExist();
    assertThat(GOOGLE.copies()).hasSize(1);
    assertThat(auditLines()).last().asString().startsWith("DISCONNECT null {");
    int asked = GOOGLE.requests().size();
    CLOCK.now = NOW.plus(Duration.ofDays(5));
    automatic();
    due();
    assertThat(GOOGLE.requests()).hasSize(asked);
  }

  // ---- uploading

  @Test
  void eachAutomaticBackupIsUploadedOnceAndRestoresTheSameFile() throws Exception {
    automatic();
    String password = connect();
    due();
    due();
    assertThat(GOOGLE.copies()).hasSize(1);
    assertThat(GOOGLE.files.values().stream().filter(file -> file.type().contains("folder")))
        .hasSize(1);
    CLOCK.now = NOW.plus(Duration.ofDays(1));
    String name = automatic();
    due();
    due();

    assertThat(GOOGLE.copies()).hasSize(2);
    Stored copy = GOOGLE.copies().getLast();
    assertThat(copy.name()).isEqualTo(name + ".enc");
    byte[] original = Files.readAllBytes(folder().resolve(name));
    // The dump is compressed, and the names inside a ZIP are not
    assertThat(new String(copy.content(), StandardCharsets.ISO_8859_1))
        .doesNotContain("database.dump", "manifest.json");
    call(get("/api/google-drive"))
        .andExpect(jsonPath("$.uploadedAt").value(CLOCK.now.toString()))
        .andExpect(jsonPath("$.uploadedBackupAt").value(CLOCK.now.toString()))
        .andExpect(jsonPath("$.failure").isEmpty());
    assertThat(inFolder()).noneMatch(file -> file.toString().endsWith(".part"));

    // On another computer: the folder has only what was downloaded
    Files.delete(folder().resolve(name));
    Path downloaded = folder().resolve(copy.name());
    Files.write(downloaded, copy.content());
    List<Path> before = inFolder();
    assertThatThrownBy(() -> restores.open(copy.name(), () -> "wrong", _ -> {}))
        .hasMessageContaining("كلمة سر التشفير غير صحيحة");
    byte[] changed = copy.content().clone();
    changed[changed.length - 1] ^= 1;
    Files.write(downloaded, changed);
    assertThatThrownBy(() -> restores.open(copy.name(), () -> password, _ -> {}))
        .hasMessageContaining("ناقص أو تالف");
    assertThat(inFolder()).isEqualTo(before);

    Files.write(downloaded, copy.content());
    assertThat(restores.open(copy.name(), () -> password, _ -> {})).isEqualTo(name);
    assertThat(Files.readAllBytes(folder().resolve(name))).isEqualTo(original);
    assertThat(downloaded).doesNotExist();
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(folder().resolve(name))))
        .isEqualTo("rw-------");

    // Again beside the same file, and beside a damaged one with its name
    Files.write(downloaded, copy.content());
    assertThat(restores.open(copy.name(), () -> password, _ -> {})).isEqualTo(name);
    Files.write(downloaded, copy.content());
    Files.write(folder().resolve(name), new byte[] {1});
    assertThatThrownBy(() -> restores.open(copy.name(), () -> password, _ -> {}))
        .hasMessageContaining("محتوى مختلف");
    assertThat(folder().resolve(name)).hasBinaryContent(new byte[] {1});
    assertThatThrownBy(() -> restores.open("../x.zip.enc", () -> password, _ -> {}))
        .isInstanceOf(BackupException.class);
    assertThatThrownBy(() -> restores.open(name, () -> password, _ -> {}))
        .isInstanceOf(BackupException.class);
  }

  @ParameterizedTest
  @EnumSource(Trouble.class)
  void anInterruptedUploadGoesOnAndEndsWithOneGoodCopy(Trouble trouble) throws Exception {
    automatic();
    // Three parts
    photo(2_500_000);
    CLOCK.now = NOW.plusSeconds(60);
    connect();
    GOOGLE.files.clear();
    CLOCK.now = NOW.plus(Duration.ofDays(1));
    automatic();
    GOOGLE.troubles.add(Trouble.HALF);
    GOOGLE.troubles.add(trouble);
    due();
    if (trouble == Trouble.DAMAGED) {
      // It does not stay, and the next attempt is a new one
      assertThat(GOOGLE.copies()).isEmpty();
      call(get("/api/google-drive")).andExpect(jsonPath("$.failure").isNotEmpty());
      due();
      assertThat(GOOGLE.copies()).isEmpty();
      CLOCK.now = CLOCK.now.plus(GoogleUploads.RETRY_AFTER);
      due();
    }
    oneGoodCopy();
    call(get("/api/google-drive")).andExpect(jsonPath("$.failure").isEmpty());
  }

  @Test
  void theLastAnswerIsLostAndTheCopyIsNotSentTwice() throws Exception {
    automatic();
    GOOGLE.troubles.add(Trouble.ANSWER_LOST);
    connect();
    oneGoodCopy();
    // The same after a restart between the last byte and the note of it
    connections.update(
        connections.read().installation(),
        state ->
            state.renewed(
                FakeGoogle.CLIENT_ID, FakeGoogle.CLIENT_SECRET, FakeGoogle.REFRESH, "", NOW));
    due();
    oneGoodCopy();
    assertThat(connections.read().uploadedBackupAt()).isNotNull();
    assertThat(GOOGLE.requests()).filteredOn("POST /upload/drive/v3/files"::equals).hasSize(1);
  }

  /** The process ends in the middle: its thread is gone and its unfinished file is still there. */
  @Test
  void aRestartDuringAnUploadStartsItAgain() throws Exception {
    connect();
    automatic();
    GOOGLE.slow = true;
    uploads.startIfDue();
    anUploadStarted();
    uploads.cancel();
    GOOGLE.forgetUploads();
    Files.writeString(folder().resolve("google-upload.part"), "half");
    GOOGLE.slow = false;

    GoogleUploads restarted =
        new GoogleUploads(
            new GoogleClient(GOOGLE.url(), GOOGLE.url()),
            connections,
            backups,
            files,
            CLOCK,
            Duration.ofMillis(1));
    restarted.startIfDue();
    restarted.await(Duration.ofSeconds(20));
    restarted.stop();
    oneGoodCopy();
    assertThat(inFolder()).noneMatch(file -> file.toString().endsWith(".part"));

    // The stopped one can still arrive. The next upload leaves one of the two
    Stored copy = GOOGLE.copies().getFirst();
    GOOGLE.store(copy.name(), copy.type(), copy.properties(), copy.content());
    CLOCK.now = NOW.plus(Duration.ofDays(1));
    String next = automatic();
    due();
    assertThat(GOOGLE.copies())
        .extracting(Stored::name)
        .containsExactlyInAnyOrder(copy.name(), next + ".enc");
  }

  /** While Google does not answer, the shop sells, backs up and reads its pages. */
  @Test
  void aSlowUploadHoldsNothing() throws Exception {
    connect();
    automatic();
    GOOGLE.slow = true;
    uploads.startIfDue();
    assertThat(uploads.isRunning()).isTrue();
    CLOCK.now = NOW.plus(Duration.ofDays(1));
    automatic();
    assertThat(jdbc.update("UPDATE settings SET backup_keep = backup_keep")).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM pg_stat_activity WHERE state LIKE 'idle in transaction%'",
                Long.class))
        .isZero();
    call(get("/api/google-drive")).andExpect(jsonPath("$.uploading").value(true));
    GOOGLE.slow = false;
    uploads.await(Duration.ofSeconds(20));
    due();
    assertThat(GOOGLE.copies()).hasSize(2);
  }

  @Test
  void withoutInternetItTriesAgainAndWarnsAfterTwoDays() throws Exception {
    connect();
    automatic();
    GoogleUploads offline =
        new GoogleUploads(
            new GoogleClient("http://localhost:1", "http://localhost:1"),
            connections,
            backups,
            files,
            CLOCK,
            Duration.ofMillis(1));
    offline.startIfDue();
    offline.await(Duration.ofSeconds(20));
    offline.stop();
    call(get("/api/google-drive"))
        .andExpect(jsonPath("$.failure").value(GoogleProblem.UNREACHABLE.text()))
        .andExpect(jsonPath("$.problem").isEmpty());
    problem(null);

    CLOCK.now = NOW.plus(Duration.ofDays(2));
    automatic();
    problem("DRIVE_LATE");
    // The line is back
    due();
    problem(null);
    assertThat(GOOGLE.copies()).hasSize(1);
  }

  @Test
  void aFullAccountAndAnEndedPermissionAreSaidAtOnce() throws Exception {
    connect();
    automatic();
    GOOGLE.full = true;
    due();
    problem("DRIVE_FULL");
    GOOGLE.full = false;
    CLOCK.now = NOW.plus(GoogleUploads.RETRY_AFTER);
    due();
    assertThat(GOOGLE.copies()).isEmpty();
    CLOCK.now = NOW.plus(GoogleUploads.RETRY_FULL_AFTER);
    due();
    problem(null);
    assertThat(GOOGLE.copies()).hasSize(1);

    GOOGLE.revoked = true;
    CLOCK.now = NOW.plus(Duration.ofDays(1));
    automatic();
    due();
    problem("DRIVE_ENDED");
    // It asks no more until an ADMIN connects again
    int asked = GOOGLE.requests().size();
    CLOCK.now = NOW.plus(Duration.ofDays(1)).plus(Duration.ofHours(5));
    due();
    assertThat(GOOGLE.requests()).hasSize(asked);

    // With the saved client, and the password of before
    GOOGLE.revoked = false;
    String before = connections.read().installation();
    byte[] key = connections.read().key().secret();
    start(null, null).andExpect(jsonPath("$.state").value("CODE"));
    GOOGLE.answer = "";
    check()
        .andExpect(jsonPath("$.state").value("CONNECTED"))
        .andExpect(jsonPath("$.password").isEmpty());
    uploads.await(Duration.ofSeconds(20));
    problem(null);
    assertThat(connections.read().installation()).isEqualTo(before);
    assertThat(connections.read().key().secret()).isEqualTo(key);
    assertThat(GOOGLE.copies()).hasSize(2);
  }

  /** One warning: a USB disk that stays behind is no danger while Drive has the copies. */
  @Test
  void driveAndTheDiskGiveOneWarning() throws Exception {
    automatic();
    Path mark = folder().resolve("last-copy");
    Files.createFile(mark);
    Files.setLastModifiedTime(mark, FileTime.from(NOW.minus(Duration.ofDays(3))));
    problem("NOT_COPIED");
    connect();
    problem(null);
    Files.writeString(directory.resolve("google/connection.json"), "{\"refreshToken\": \"x");
    problem("DRIVE_ENDED");
    call(get("/api/google-drive"))
        .andExpect(jsonPath("$.state").value("NONE"))
        .andExpect(jsonPath("$.problem").value("DRIVE_ENDED"));
    call(delete("/api/google-drive/connection"));
    problem("NOT_COPIED");
  }

  @Test
  void theButtonUploadsTheNewestOfAnyKind() throws Exception {
    connect();
    call(post("/api/google-drive/upload"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("NO_BACKUP"));
    automatic();
    CLOCK.now = NOW.plusSeconds(60);
    String manual = backups.create(BackupKind.MANUAL, actor.id()).orElseThrow().getFileName();
    call(post("/api/google-drive/upload"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.uploading").value(false))
        .andExpect(jsonPath("$.uploadedAt").value(CLOCK.now.toString()));
    assertThat(GOOGLE.copies()).extracting(Stored::name).containsExactly(manual + ".enc");
    // The older automatic one adds nothing
    due();
    assertThat(GOOGLE.copies()).hasSize(1);
  }

  // ---- old copies

  @Test
  void onlyOldCopiesOfThisInstallationAreDeleted() throws Exception {
    connect();
    String mine = connections.read().installation();
    List<String> old = new ArrayList<>();
    for (int day = 1; day <= 500; day++) {
      old.add(remote(mine, NOW.minus(Duration.ofDays(day)), true));
    }
    String cloud = remote("another-installation", NOW.minus(Duration.ofDays(499)), true);
    String half = remote(mine, NOW.minus(Duration.ofDays(498)), false);
    String ownPhoto = GOOGLE.store("photo.jpg", "image/jpeg", Map.of(), new byte[] {1});
    String unknown = GOOGLE.store("x", "text/plain", Map.of("installation", mine), new byte[] {1});
    automatic();
    due();

    // As in BackupRetentionTest: 30 days, and the last of each of the months before them
    List<String> kept = old.stream().filter(GOOGLE.files::containsKey).toList();
    assertThat(kept).hasSize(29 + 11).startsWith(old.subList(0, 29).toArray(String[]::new));
    assertThat(GOOGLE.files).containsKeys(cloud, half, ownPhoto, unknown);
  }

  /** The copy counts although the old ones stay for the next time. */
  @Test
  void nothingIsDeletedBeforeTheNewCopyIsGood() throws Exception {
    connect();
    String mine = connections.read().installation();
    for (int day = 1; day <= 50; day++) {
      remote(mine, NOW.minus(Duration.ofDays(day)), true);
    }
    automatic();
    GOOGLE.full = true;
    due();
    assertThat(GOOGLE.copies()).hasSize(50);
  }

  private static String remote(String installation, Instant createdAt, boolean complete) {
    byte[] content = createdAt.toString().getBytes(StandardCharsets.UTF_8);
    return GOOGLE.store(
        "debts.zip.enc",
        "application/octet-stream",
        new TreeMap<>(
            Map.of(
                "installation",
                installation,
                "backup",
                createdAt.toString(),
                "createdAt",
                createdAt.toString(),
                "md5",
                complete ? FakeGoogle.md5(content) : "other")),
        content);
  }

  // ---- helpers

  /** Behind its proxy, which would already refuse to be prepared without a transaction. */
  private void theLogFails() {
    AuditService log = AopTestUtils.getUltimateTargetObject(auditService);
    doThrow(new IllegalStateException("no log"))
        .when(log)
        .record(any(), any(), any(), any(), any(), any());
  }

  private String automatic() throws Exception {
    Backup backup = backups.create(BackupKind.AUTO, null).orElseThrow();
    assertThat(backup.getStatus()).isEqualTo(BackupStatus.DONE);
    return backup.getFileName();
  }

  /** Not a real photo, only a file that the backup takes with it. */
  private void photo(int size) throws IOException {
    String name = UUID.randomUUID() + ".jpg";
    Files.createDirectories(directory.resolve("images"));
    byte[] content = new byte[size];
    new Random(1).nextBytes(content);
    Files.write(directory.resolve("images").resolve(name), content);
    jdbc.update(
        "UPDATE products SET image_path = ? WHERE id = (SELECT min(id) FROM products)", name);
  }

  private String connect() throws Exception {
    start();
    GOOGLE.answer = "";
    String password =
        JsonPath.read(check().andReturn().getResponse().getContentAsString(), "$.password");
    call(post("/api/google-drive/connection/confirm"))
        .andExpect(jsonPath("$.state").value("CONNECTED"));
    uploads.await(Duration.ofSeconds(20));
    return password;
  }

  private void due() throws InterruptedException {
    uploads.startIfDue();
    uploads.await(Duration.ofSeconds(30));
  }

  private void oneGoodCopy() {
    assertThat(GOOGLE.copies()).hasSize(1);
    Stored copy = GOOGLE.copies().getFirst();
    assertThat(FakeGoogle.md5(copy.content())).isEqualTo(copy.properties().get("md5"));
  }

  private void anUploadStarted() throws InterruptedException {
    // The held part is not written down before it is let go, and the start of its upload is
    for (int i = 0; i < 500; i++) {
      if (GOOGLE.requests().contains("POST /upload/drive/v3/files")) {
        return;
      }
      Thread.sleep(20);
    }
    throw new AssertionError("No upload started");
  }

  private ResultActions start() throws Exception {
    return start(FakeGoogle.CLIENT_ID, FakeGoogle.CLIENT_SECRET);
  }

  private ResultActions start(String clientId, String clientSecret) throws Exception {
    return call(
        post("/api/google-drive/connection")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                clientId == null
                    ? "{}"
                    : "{\"clientId\": \" %s \", \"clientSecret\": \"%s\"}"
                        .formatted(clientId, clientSecret)));
  }

  private ResultActions check() throws Exception {
    return call(post("/api/google-drive/connection/check"));
  }

  private void problem(String expected) throws Exception {
    call(get("/api/backups/status")).andExpect(jsonPath("$.problem").value(expected));
  }

  private ResultActions call(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(
        request
            .with(
                authentication(
                    UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of())))
            .with(csrf()));
  }

  private List<String> auditLines() {
    return jdbc.queryForList(
        """
        SELECT concat_ws(' ', action, coalesce(entity_id::text, 'null'),
          coalesce(old_values::text, 'null'), coalesce(new_values::text, 'null'))
        FROM audit_logs WHERE entity_type = 'GOOGLE_DRIVE' AND user_id = ? ORDER BY id
        """,
        String.class,
        actor.id());
  }

  /** What a backup would have. */
  private String everyRow() {
    StringBuilder rows = new StringBuilder();
    for (String table :
        jdbc.queryForList(
            "SELECT tablename FROM pg_tables WHERE schemaname = 'public'", String.class)) {
      rows.append(
          jdbc.queryForObject(
              "SELECT coalesce(string_agg(t::text, '\n'), '') FROM " + table + " t", String.class));
    }
    return rows.toString();
  }

  private static Path folder() {
    return directory.resolve("backups");
  }

  private static List<Path> inFolder() throws IOException {
    try (Stream<Path> found = Files.list(folder())) {
      return found.sorted().toList();
    }
  }
}
