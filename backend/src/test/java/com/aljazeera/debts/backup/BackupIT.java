package com.aljazeera.debts.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.backup.BackupArchive.Manifest;
import com.aljazeera.debts.common.MovableClock;
import com.aljazeera.debts.users.Role;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Backups of a real PostgreSQL with the real pg_dump, which here runs inside the container of the
 * database because the computer of a developer may have none. AccessIT tries the permissions.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class BackupIT {

  /** 26/12/2026 14:30 in Amman. The last time for a backup was yesterday at 23:00. */
  private static final Instant NOW = Instant.parse("2026-12-26T11:30:00Z");

  private static final Instant TONIGHT = Instant.parse("2026-12-26T20:00:00Z");
  private static final MovableClock CLOCK = new MovableClock(NOW);

  @TempDir private static Path directory;

  @TestBean private Clock clock;
  @MockitoSpyBean private BackupFiles files;

  @Autowired private MockMvc mvc;
  @Autowired private BackupService service;
  @Autowired private BackupRepository backups;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private PostgreSQLContainer postgres;

  private CurrentUser actor;
  private long customer;
  private long product;

  static Clock clock() {
    return CLOCK;
  }

  @DynamicPropertySource
  static void folders(DynamicPropertyRegistry properties) {
    properties.add("app.images-dir", () -> directory.resolve("images").toString());
    // Not there yet: the first backup makes it
    properties.add("app.backups-dir", () -> folder().toString());
    properties.add("app.pg-dump", () -> directory.resolve("pg_dump").toString());
  }

  /** The files hold and fail are for the tests. What it was given is written down. */
  @BeforeEach
  void aShopWithADebtAndAPhoto() throws Exception {
    CLOCK.now = NOW;
    Path script = directory.resolve("pg_dump");
    Files.writeString(
        script,
        """
        #!/bin/sh
        cd '%s'
        env > environment
        echo "$@" > arguments
        touch started
        while [ -e hold ]; do sleep 0.05; done
        if [ -e fail ]; then
          echo half of a dump
          echo 'pg_dump: error: the server went away' >&2
          echo 'CONTEXT: COPY customers, line 1: سارة حداد' >&2
          exit 1
        fi
        exec docker exec -e PGUSER -e PGDATABASE -e PGPASSWORD %s pg_dump "$@"
        """
            .formatted(directory, postgres.getContainerId()));
    Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));

    long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('backup-' || nextval('invoice_no_seq'), 'secret-hash', 'سارة', 'VIEWER')
            RETURNING id
            """,
            Long.class);
    actor = new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
    customer =
        jdbc.queryForObject(
            "INSERT INTO customers (full_name, phone) VALUES ('سارة حداد', '0790000101') RETURNING id",
            Long.class);
    product =
        jdbc.queryForObject(
            """
            INSERT INTO products (category_id, name, default_price)
            SELECT min(id), 'سلعة ' || nextval('invoice_no_seq'), 250 FROM categories RETURNING id
            """,
            Long.class);
    sell("250.000", "60.000");
    photo(product);
  }

  @AfterEach
  void nothingStays() throws Exception {
    reset(files);
    for (String name : List.of("hold", "fail", "started")) {
      Files.deleteIfExists(directory.resolve(name));
    }
    jdbc.update("DELETE FROM backups");
    jdbc.update("DELETE FROM payment_allocations");
    jdbc.update("DELETE FROM payments");
    jdbc.update("DELETE FROM invoice_items");
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
    jdbc.update("DELETE FROM spring_session");
    jdbc.update("DELETE FROM products WHERE id = ?", product);
    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", actor.id());
    jdbc.update("UPDATE settings SET backup_time = '23:00', backup_keep = 30");
    for (String name : images()) {
      Files.delete(directory.resolve("images").resolve(name));
    }
    if (Files.isDirectory(folder())) {
      for (String name : names()) {
        Files.delete(folder().resolve(name));
      }
    }
  }

  // ---- the file

  /** FR-13: a file that nobody can restore is worth nothing, so this restores it. */
  @Test
  void theFileRestoresTheSameBalancesLogAndPhotos() throws Exception {
    create();
    // Every table except the one of the backups, which gets its own row after the snapshot
    Map<String, String> before = tables(jdbc);
    Path file = onlyFile();

    try (Restored restored = restore(file)) {
      Map<String, String> after = tables(restored.jdbc);
      assertThat(after)
          .isEqualTo(before)
          .containsKeys("customers", "invoices", "invoice_drafts", "brand_names", "audit_logs");
      assertThat(debts(restored.jdbc)).isEqualTo(debts(jdbc)).containsExactly("190.000");
      Manifest manifest = BackupArchive.verify(file);
      assertThat(manifest.totalDebt()).isEqualTo("190.000");
      assertThat(manifest.schemaVersion()).isEqualTo("5");
      assertThat(manifest.missingImages()).isEmpty();
      for (Map.Entry<String, Long> table : manifest.rows().entrySet()) {
        assertThat(count(restored.jdbc, table.getKey()))
            .as(table.getKey())
            .isEqualTo(table.getValue());
      }
      assertThat(manifest.rows()).containsEntry("backups", 0L).containsKey("flyway_schema_history");
      // The next numbers go on, and the log is still append-only
      assertThat(sequences(restored.jdbc)).isEqualTo(sequences(jdbc));
      assertThatThrownBy(() -> restored.jdbc.update("DELETE FROM audit_logs"))
          .hasMessageContaining("append-only");
    }
    try (ZipFile zip = new ZipFile(file.toFile())) {
      for (String name : photosOf(product)) {
        assertThat(zip.getInputStream(zip.getEntry("images/" + name)).readAllBytes())
            .isEqualTo(Files.readAllBytes(directory.resolve("images").resolve(name)));
      }
    }
  }

  /**
   * While pg_dump waits, an invoice is saved, one photo is replaced and one is added. The file has
   * the moment before all of it, with the old photo that the database named then.
   */
  @Test
  void aSaleAndANewPhotoDuringTheBackupAreNotHalfInIt() throws Exception {
    List<String> old = photosOf(product);
    Files.createFile(directory.resolve("hold"));
    CompletableFuture<Integer> backup = inBackground();
    waitFor("started");

    sell("40.000", "10.000");
    photo(product);
    assertThat(images()).containsAll(old).containsAll(photosOf(product));
    Files.delete(directory.resolve("hold"));
    assertThat(backup.get(60, TimeUnit.SECONDS)).isEqualTo(201);

    Path file = onlyFile();
    assertThat(debts(jdbc)).containsExactly("220.000");
    try (Restored restored = restore(file)) {
      assertThat(debts(restored.jdbc)).containsExactly("190.000");
      assertThat(count(restored.jdbc, "invoices")).isEqualTo(1);
      assertThat(count(restored.jdbc, "payments")).isEqualTo(1);
    }
    Manifest manifest = BackupArchive.verify(file);
    assertThat(manifest.totalDebt()).isEqualTo("190.000");
    assertThat(manifest.files().stream().map(BackupArchive.Part::name).skip(1))
        .containsExactlyInAnyOrderElementsOf(old.stream().map("images/"::concat).toList());
    // It was only kept for the backup
    assertThat(images()).containsExactlyInAnyOrderElementsOf(photosOf(product));
  }

  @Test
  void aPhotoThatIsAlreadyLostIsNotedAndStopsNothing() throws Exception {
    List<String> photo = photosOf(product);
    Files.delete(directory.resolve("images").resolve(photo.getFirst()));
    create();
    Manifest manifest = BackupArchive.verify(onlyFile());
    assertThat(manifest.missingImages()).containsExactly(photo.getFirst());
    assertThat(manifest.files()).hasSize(2);
  }

  @Test
  void onlyTheApplicationReadsTheFileAndNoSessionIsInIt(CapturedOutput output) throws Exception {
    jdbc.update(
        """
        INSERT INTO spring_session (primary_id, session_id, creation_time, last_access_time,
          max_inactive_interval, expiry_time)
        VALUES (?, 'stolen-session', 0, 0, 1800, 0)
        """,
        UUID.randomUUID().toString());
    create();

    Path file = onlyFile();
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
        .isEqualTo("rw-------");
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(folder())))
        .isEqualTo("rwx------");
    try (Restored restored = restore(file)) {
      assertThat(count(restored.jdbc, "spring_session")).isZero();
    }
    // The password reaches the program, but not where another account or a log shows it
    String environment = Files.readString(directory.resolve("environment"));
    assertThat(environment)
        .contains("PGPASSWORD=" + postgres.getPassword())
        .doesNotContain("HOME=", "SPRING");
    assertThat(Files.readString(directory.resolve("arguments")))
        .contains("--no-password")
        .doesNotContain("PGPASSWORD", "jdbc:", postgres.getJdbcUrl());
    assertThat(output.getAll()).doesNotContain("PGPASSWORD", "سارة حداد", "secret-hash");
  }

  // ---- one at a time

  @Test
  void whileOneRunsNoOtherStarts() throws Exception {
    Files.createFile(directory.resolve("hold"));
    CompletableFuture<Integer> first = inBackground();
    waitFor("started");

    request()
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("BACKUP_RUNNING"));
    // The daily one is due, and waits for its next minute
    service.createIfDue();
    assertThat(rows()).containsExactly("MANUAL RUNNING null");
    assertThat(names()).hasSize(1).allMatch(name -> name.endsWith(".part"));

    Files.delete(directory.resolve("hold"));
    assertThat(first.get(60, TimeUnit.SECONDS)).isEqualTo(201);
    service.createIfDue();
    assertThat(rows()).containsExactly("AUTO DONE null", "MANUAL DONE null");
  }

  // ---- the daily time

  @Test
  void itRunsOnceAtItsTimeEveryDay() throws Exception {
    lookAt(NOW); // For yesterday at 23:00
    assertThat(rows()).hasSize(1);
    lookAt(TONIGHT.minusSeconds(1));
    assertThat(rows()).hasSize(1);
    lookAt(TONIGHT);
    lookAt(TONIGHT.plusSeconds(60));
    lookAt(TONIGHT.plus(Duration.ofHours(23)));
    assertThat(rows()).containsExactly("AUTO DONE null", "AUTO DONE null");
    lookAt(TONIGHT.plus(Duration.ofDays(1)));
    assertThat(rows()).hasSize(3);
  }

  /** Off for three nights: one copy at the start, not three. */
  @Test
  void aMissedTimeIsMadeUpAtTheNextStart() throws Exception {
    lookAt(TONIGHT);
    lookAt(TONIGHT.plus(Duration.ofHours(24 * 3 + 10)));
    lookAt(TONIGHT.plus(Duration.ofHours(24 * 3 + 11)));
    assertThat(rows()).hasSize(2);
    lookAt(TONIGHT.plus(Duration.ofDays(4)));
    assertThat(rows()).hasSize(3);
  }

  @Test
  void theTimeOfTheSettingsCountsAtOnceAndAManualCopyDoesNotReplaceTheDaily() throws Exception {
    lookAt(NOW);
    jdbc.update("UPDATE settings SET backup_time = '14:45'");
    lookAt(NOW.plus(Duration.ofMinutes(14)));
    create();
    assertThat(rows()).hasSize(2);
    lookAt(NOW.plus(Duration.ofMinutes(15)));
    assertThat(rows()).containsExactly("AUTO DONE null", "MANUAL DONE null", "AUTO DONE null");
  }

  /** The clock of the computer was a year ahead for a while. */
  @Test
  void aCopyFromTheFutureDoesNotStopTheNextOnes() throws Exception {
    insert("future.zip", "AUTO", "DONE", NOW.plus(Duration.ofDays(365)));
    lookAt(NOW);
    assertThat(names()).hasSize(1);
  }

  @Test
  void aFailedOneIsTriedAgainAfterAnHourAndADayHasOneFailedLine() throws Exception {
    Files.createFile(directory.resolve("fail"));
    lookAt(NOW);
    lookAt(NOW.plus(Duration.ofMinutes(59)));
    assertThat(rows()).containsExactly("AUTO FAILED تعذرت قراءة قاعدة البيانات");
    lookAt(NOW.plus(Duration.ofMinutes(60)));
    lookAt(NOW.plus(Duration.ofMinutes(120)));
    assertThat(rows()).containsExactly("AUTO FAILED تعذرت قراءة قاعدة البيانات");
    assertThat(names()).isEmpty();

    Files.delete(directory.resolve("fail"));
    lookAt(NOW.plus(Duration.ofMinutes(180)));
    assertThat(rows()).containsExactly("AUTO DONE null", "AUTO FAILED تعذرت قراءة قاعدة البيانات");
  }

  // ---- failures

  /** The good copy before it stays, and nothing of the failed one. */
  @Test
  void aFullDiskIsToldAndLeavesNothing() throws Exception {
    create();
    Path good = onlyFile();
    // As a write to a full disk really fails, after the first part of the file
    limitTheDisk(5000, true);

    request()
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("BACKUP_FAILED"))
        .andExpect(jsonPath("$.detail").value("فشلت النسخة الاحتياطية: القرص ممتلئ."));

    assertThat(names()).containsExactly(good.getFileName().toString());
    BackupArchive.verify(good);
    assertThat(rows()).containsExactly("MANUAL FAILED القرص ممتلئ", "MANUAL DONE null");
    problem(NOW, "LAST_FAILED", "القرص ممتلئ");
    reset(files);
    create();
    problem(NOW, null, null);
  }

  /** PostgreSQL is on the same disk, and stops without space. */
  @Test
  void theBackupStopsBeforeTheDiskIsFull() throws Exception {
    doReturn(BackupFiles.RESERVE - 1).when(files).freeSpace();
    request().andExpect(jsonPath("$.detail").value("فشلت النسخة الاحتياطية: القرص ممتلئ."));
    assertThat(names()).isEmpty();
  }

  @Test
  void aFolderThatCannotBeWrittenIsTold() throws Exception {
    // A test that runs as the owner may write everywhere, so a file stands in the way
    if (Files.exists(folder())) {
      Files.delete(folder());
    }
    Files.createFile(folder());
    try {
      request()
          .andExpect(
              jsonPath("$.detail").value("فشلت النسخة الاحتياطية: لا يمكن الكتابة في مجلد النسخ."));
    } finally {
      Files.delete(folder());
    }
    assertThat(rows()).containsExactly("MANUAL FAILED لا يمكن الكتابة في مجلد النسخ");
  }

  /** As in a container whose folder belongs to root. */
  @Test
  void aFolderOfAnotherAccountIsTold() throws Exception {
    doThrow(new FileSystemException(folder().toString(), null, "Operation not permitted"))
        .when(files)
        .write(any(), any());
    request().andExpect(status().isInternalServerError());
    assertThat(rows()).containsExactly("MANUAL FAILED لا يمكن الكتابة في مجلد النسخ");
  }

  @Test
  void aDumpThatStopsHalfwayIsNoBackupAndItsRowsAreNotLogged(CapturedOutput output)
      throws Exception {
    Files.createFile(directory.resolve("fail"));
    request().andExpect(status().isInternalServerError());
    assertThat(names()).isEmpty();
    assertThat(output.getAll())
        .contains("the server went away")
        .doesNotContain("سارة حداد", "PGPASSWORD");
  }

  /** What was written is not what is on the disk. */
  @Test
  void aFileThatIsNotWhatWasWrittenIsRefused() throws Exception {
    limitTheDisk(5000, false);
    request().andExpect(status().isInternalServerError());
    assertThat(names()).isEmpty();
    assertThat(rows()).containsExactly("MANUAL FAILED ملف النسخة ناقص أو تالف");
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @Test
  void withoutItsLogTheCopyDoesNotCount() throws Exception {
    jdbc.execute(
        """
        ALTER TABLE audit_logs
        ADD CONSTRAINT no_logs CHECK (entity_type <> 'BACKUP') NOT VALID
        """);
    try {
      request().andExpect(status().isInternalServerError());
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    assertThat(names()).isEmpty();
    assertThat(rows()).containsExactly("MANUAL FAILED خطأ غير متوقع");
  }

  /** The computer went off in the middle, or just after the file was complete. */
  @Test
  void anInterruptedCopyIsClosedAtTheNextStart() throws Exception {
    lookAt(NOW);
    String good = "debts-20261226-1420-00000001.zip";
    Files.copy(onlyFile(), folder().resolve(good));
    insert(good, "MANUAL", "RUNNING", NOW.minusSeconds(600));
    insert("debts-20261226-1425-00000002.zip", "MANUAL", "RUNNING", NOW.minusSeconds(300));
    Files.writeString(folder().resolve("debts-20261226-1425-00000002.zip.part"), "half");

    lookAt(NOW.plusSeconds(60));

    assertThat(rows())
        .containsExactly(
            "AUTO DONE null", "MANUAL FAILED توقف النظام قبل أن تكتمل النسخة", "MANUAL DONE null");
    assertThat(names()).hasSize(2).contains(good).noneMatch(name -> name.endsWith(".part"));
  }

  // ---- old copies

  @Test
  void onlyOldCopiesOfOursAreDeletedAndOnlyAfterANewGoodOne() throws Exception {
    jdbc.update("UPDATE settings SET backup_keep = 2");
    String month = copy("AUTO", "2026-11-30T20:00:00Z");
    String unneeded = copy("AUTO", "2026-12-20T20:00:00Z");
    String cut = copy("AUTO", "2026-12-21T20:00:00Z");
    Files.writeString(folder().resolve(cut), "cut");
    String manual = copy("MANUAL", "2026-12-22T10:00:00Z");
    String yesterday = copy("AUTO", "2026-12-25T10:00:00Z");
    // Like one of ours, but not in the table
    Files.writeString(folder().resolve("debts-20200101-2300-0000000f.zip"), "?");
    Files.writeString(folder().resolve("notes.txt"), "?");
    // Its file was deleted by hand, long ago and recently
    insert("debts-20260101-2300-0000000a.zip", "AUTO", "DONE", NOW.minus(Duration.ofDays(60)));
    insert("debts-20261220-2300-0000000b.zip", "AUTO", "DONE", NOW.minus(Duration.ofDays(6)));
    List<String> all = names();

    Files.createFile(directory.resolve("fail"));
    lookAt(NOW);
    assertThat(names()).isEqualTo(all);

    Files.delete(directory.resolve("fail"));
    lookAt(NOW.plus(BackupService.RETRY_AFTER));
    assertThat(names())
        .hasSize(all.size())
        .doesNotContain(unneeded)
        .contains(month, cut, manual, yesterday, "notes.txt", "debts-20200101-2300-0000000f.zip");
    assertThat(jdbc.queryForList("SELECT file_name FROM backups", String.class))
        .contains("debts-20261220-2300-0000000b.zip")
        .doesNotContain(unneeded, "debts-20260101-2300-0000000a.zip");
    assertThat(logs())
        .contains("null DELETE {\"kind\": \"AUTO\", \"fileName\": \"" + unneeded + "\"} null");
  }

  // ---- what the ADMIN sees

  @Test
  void theListShowsTheNewestFirst() throws Exception {
    insert("old-failure.zip", "AUTO", "FAILED", NOW.minus(Duration.ofDays(31)));
    insert("new-failure.zip", "AUTO", "FAILED", NOW.minus(Duration.ofDays(3)));
    CLOCK.now = NOW.minusSeconds(60);
    service.createIfDue();
    CLOCK.now = NOW;
    create()
        .andExpect(jsonPath("$.status.lastSuccessAt").value("2026-12-26T11:30:00Z"))
        .andExpect(jsonPath("$.status.problem").isEmpty())
        .andExpect(jsonPath("$.backups.length()").value(3))
        .andExpect(jsonPath("$.backups[0].kind").value("MANUAL"))
        .andExpect(jsonPath("$.backups[0].status").value("DONE"))
        .andExpect(jsonPath("$.backups[0].createdAt").value("2026-12-26T11:30:00Z"))
        .andExpect(jsonPath("$.backups[0].sizeBytes").isNumber())
        .andExpect(jsonPath("$.backups[0].fileName").doesNotExist())
        .andExpect(jsonPath("$.backups[1].kind").value("AUTO"))
        .andExpect(jsonPath("$.backups[2].status").value("FAILED"));
    assertThat(logs())
        .anyMatch(log -> log.startsWith("null CREATE null {\"kind\": \"AUTO\""))
        .anyMatch(log -> log.startsWith(actor.id() + " CREATE null {\"kind\": \"MANUAL\""));
  }

  @Test
  void twoDaysWithoutAGoodCopyIsAProblem() throws Exception {
    problem(null, "TOO_OLD", null);
    create();
    CLOCK.now = NOW.plus(Duration.ofDays(2)).minusSeconds(1);
    problem(NOW, null, null);
    CLOCK.now = NOW.plus(Duration.ofDays(2));
    problem(NOW, "TOO_OLD", null);
  }

  @Test
  void twoDaysWithoutACopyOutsideTheComputerIsAProblem() throws Exception {
    create();
    problem(NOW, null, null);

    Path mark = folder().resolve("last-copy");
    Files.createFile(mark);
    Files.setLastModifiedTime(mark, FileTime.from(NOW.minus(Duration.ofDays(2)).plusSeconds(1)));
    problem(NOW, null, null);
    CLOCK.now = NOW.plusSeconds(1);
    problem(NOW, "NOT_COPIED", null);

    // Without a good copy there is nothing to carry out, and that is the first thing to say
    CLOCK.now = NOW.plus(Duration.ofDays(2));
    problem(NOW, "TOO_OLD", null);
  }

  @Test
  void aCopyThatWasCutIsNeitherShownAsGoodNorSent() throws Exception {
    create();
    CLOCK.now = NOW.plusSeconds(3600);
    create();
    long id = jdbc.queryForObject("SELECT max(id) FROM backups", Long.class);
    Path file = folder().resolve(nameOf(id));
    try (var channel = Files.newByteChannel(file, StandardOpenOption.WRITE)) {
      channel.truncate(Files.size(file) - 1);
    }

    mvc.perform(get("/api/backups").with(authentication(token())))
        .andExpect(jsonPath("$.status.lastSuccessAt").value(NOW.toString()))
        .andExpect(jsonPath("$.status.problem").value("LAST_FAILED"))
        .andExpect(jsonPath("$.backups[0].status").value("DAMAGED"))
        .andExpect(jsonPath("$.backups[1].status").value("DONE"));
    download(id)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("BACKUP_DAMAGED"));
  }

  // ---- the download

  @Test
  void theFileIsSentAsItIs() throws Exception {
    create();
    long id = jdbc.queryForObject("SELECT id FROM backups", Long.class);
    byte[] content = Files.readAllBytes(onlyFile());
    byte[] sent =
        download(id)
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().longValue("Content-Length", content.length))
            .andExpect(
                header()
                    .string("Content-Disposition", "attachment; filename=\"" + nameOf(id) + "\""))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(sent).isEqualTo(content);
    // The page asks this way first, to show a refusal itself
    mvc.perform(head("/api/backups/{id}/file", id).with(authentication(token())))
        .andExpect(status().isOk());
  }

  /** The same size, so only the checksum tells. */
  @Test
  void aCopyWithAChangedByteIsNotSent() throws Exception {
    create();
    long id = jdbc.queryForObject("SELECT id FROM backups", Long.class);
    byte[] content = Files.readAllBytes(onlyFile());
    content[content.length / 2] ^= 1;
    Files.write(onlyFile(), content);
    download(id)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("BACKUP_DAMAGED"));
  }

  /** Only a changed database could hold these, such as a restored file of somebody else. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "../secret.zip",
        "/etc/passwd",
        "..",
        "a/../../secret.zip",
        "link.zip",
        "SECRET.zip"
      })
  void noNameLeadsOutOfTheFolder(String name) throws Exception {
    create();
    Path secret = Files.copy(onlyFile(), directory.resolve("secret.zip"));
    try {
      Files.createSymbolicLink(folder().resolve("link.zip"), secret);
      insert(name, "MANUAL", "DONE", NOW);
      jdbc.update(
          "UPDATE backups SET size_bytes = ? WHERE file_name = ?", Files.size(secret), name);
      long id = jdbc.queryForObject("SELECT id FROM backups WHERE file_name = ?", Long.class, name);
      download(id)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("BACKUP_DAMAGED"));
    } finally {
      Files.delete(secret);
    }
  }

  @Test
  void aFailedOrUnknownCopyHasNoFile() throws Exception {
    insert("failed.zip", "AUTO", "FAILED", NOW);
    long id = jdbc.queryForObject("SELECT id FROM backups", Long.class);
    download(id).andExpect(status().isNotFound());
    download(id + 1000)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("BACKUP_NOT_FOUND"));
    mvc.perform(get("/api/backups/{id}/file", "..").with(authentication(token())))
        .andExpect(status().is4xxClientError());
  }

  // ---- helpers

  private static Path folder() {
    return directory.resolve("backups");
  }

  private List<String> names() throws IOException {
    return list(folder());
  }

  private static List<String> images() throws IOException {
    return list(directory.resolve("images"));
  }

  private static List<String> list(Path folder) throws IOException {
    try (Stream<Path> found = Files.list(folder)) {
      return found.map(path -> path.getFileName().toString()).sorted().toList();
    }
  }

  private Path onlyFile() throws IOException {
    assertThat(names()).hasSize(1);
    return folder().resolve(names().getFirst());
  }

  private ResultActions request() throws Exception {
    return mvc.perform(post("/api/backups").with(authentication(token())).with(csrf()));
  }

  private ResultActions create() throws Exception {
    return request().andExpect(status().isCreated());
  }

  private ResultActions download(long id) throws Exception {
    return mvc.perform(get("/api/backups/{id}/file", id).with(authentication(token())));
  }

  private void problem(Instant lastSuccess, String problem, String reason) throws Exception {
    mvc.perform(get("/api/backups/status").with(authentication(token())))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.lastSuccessAt").value(lastSuccess == null ? null : lastSuccess.toString()))
        .andExpect(jsonPath("$.problem").value(problem))
        .andExpect(jsonPath("$.reason").value(reason));
  }

  private CompletableFuture<Integer> inBackground() {
    return CompletableFuture.supplyAsync(() -> {
      try {
        return request().andReturn().getResponse().getStatus();
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
    });
  }

  /** What the schedule does every minute. */
  private void lookAt(Instant time) throws Exception {
    CLOCK.now = time;
    service.createIfDue();
  }

  private static void waitFor(String file) throws InterruptedException {
    Instant limit = Instant.now().plusSeconds(20);
    while (!Files.exists(directory.resolve(file))) {
      assertThat(Instant.now()).as(file).isBefore(limit);
      Thread.sleep(20);
    }
  }

  private UsernamePasswordAuthenticationToken token() {
    return UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of());
  }

  private void insert(String name, String kind, String status, Instant time) {
    jdbc.update(
        """
        INSERT INTO backups (file_name, kind, status, size_bytes, error, created_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        name,
        kind,
        status,
        status.equals("DONE") ? 4L : null,
        status.equals("FAILED") ? "سبب" : null,
        Timestamp.from(time));
  }

  /** A row with its file, which is as long as the row says. */
  private String copy(String kind, String time) throws IOException {
    String name = "debts-" + UUID.randomUUID() + ".zip";
    insert(name, kind, "DONE", Instant.parse(time));
    Files.createDirectories(folder());
    Files.writeString(folder().resolve(name), "good");
    return name;
  }

  private String nameOf(long id) {
    return jdbc.queryForObject("SELECT file_name FROM backups WHERE id = ?", String.class, id);
  }

  /** The newest first. */
  private List<String> rows() {
    return jdbc.queryForList(
        """
        SELECT concat_ws(' ', kind, status, coalesce(error, 'null')) FROM backups
        ORDER BY created_at DESC, id DESC
        """,
        String.class);
  }

  /** The log cannot be emptied, so these are of all the tests. */
  private List<String> logs() {
    return jdbc.queryForList(
        """
        SELECT concat_ws(' ', coalesce(user_id::text, 'null'), action,
          coalesce(old_values::text, 'null'), coalesce(new_values::text, 'null'))
        FROM audit_logs WHERE entity_type = 'BACKUP'
        """,
        String.class);
  }

  private void sell(String total, String paid) throws Exception {
    mvc.perform(
            post("/api/invoices")
                .with(authentication(token()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"requestKey": "%s", "customerId": %d, "confirmed": ["PRICE_DIFFERS"],
                     "items": [{"productId": %d, "quantity": 1, "unitPrice": "%s",
                       "listPrice": "250.000"}],
                     "firstPayment": {"amount": "%s", "method": "CASH"}}
                    """
                        .formatted(UUID.randomUUID(), customer, product, total, paid)))
        .andExpect(status().isCreated());
  }

  private void photo(long id) throws Exception {
    ByteArrayOutputStream photo = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(500, 300, BufferedImage.TYPE_INT_RGB), "png", photo);
    mvc.perform(
            put("/api/products/{id}/image", id)
                .with(authentication(token()))
                .with(csrf())
                .content(photo.toByteArray()))
        .andExpect(status().isNoContent());
  }

  private List<String> photosOf(long id) {
    String name =
        jdbc.queryForObject("SELECT image_path FROM products WHERE id = ?", String.class, id);
    return List.of(name, name.replace(".jpg", "-thumb.jpg"));
  }

  private static List<String> debts(JdbcTemplate database) {
    return database.queryForList(
        "SELECT sum(remaining)::text FROM invoice_balances GROUP BY customer_id ORDER BY 1",
        String.class);
  }

  private static long count(JdbcTemplate database, String table) {
    return database.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  private static List<String> sequences(JdbcTemplate database) {
    return database.queryForList(
        """
        SELECT sequencename || ' ' || coalesce(last_value, 0) FROM pg_sequences
        WHERE sequencename NOT IN ('backups_id_seq', 'audit_logs_id_seq') ORDER BY 1
        """,
        String.class);
  }

  /**
   * Every row of every table as text. The backup writes its own row and its line in the log after
   * the snapshot, so these two are left out.
   */
  private static Map<String, String> tables(JdbcTemplate database) {
    Map<String, String> content = new TreeMap<>();
    for (String table :
        database.queryForList(
            "SELECT tablename FROM pg_tables WHERE schemaname = 'public'", String.class)) {
      if (!table.equals("backups")) {
        String where = table.equals("audit_logs") ? " WHERE entity_type <> 'BACKUP'" : "";
        content.put(
            table,
            database.queryForObject(
                "SELECT string_agg(t::text, E'\\n' ORDER BY t::text) FROM %s t%s"
                    .formatted(table, where),
                String.class));
      }
    }
    return content;
  }

  private record Restored(
      PostgreSQLContainer postgres, SingleConnectionDataSource source, JdbcTemplate jdbc)
      implements AutoCloseable {

    @Override
    public void close() throws Exception {
      source.destroy();
      run(postgres, "dropdb", "-U", postgres.getUsername(), "restored");
    }
  }

  /** The commands that S-38 needs, on an empty database that is thrown away. */
  private Restored restore(Path file) throws Exception {
    BackupArchive.verify(file);
    byte[] dump;
    try (ZipFile zip = new ZipFile(file.toFile())) {
      dump = zip.getInputStream(zip.getEntry("database.dump")).readAllBytes();
    }
    postgres.copyFileToContainer(Transferable.of(dump), "/tmp/database.dump");
    String user = postgres.getUsername();
    run(postgres, "createdb", "-U", user, "restored");
    run(
        postgres,
        "pg_restore",
        "-U",
        user,
        "-d",
        "restored",
        "--exit-on-error",
        "--no-owner",
        "/tmp/database.dump");
    Connection connection =
        DriverManager.getConnection(
            postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/restored"),
            user,
            postgres.getPassword());
    SingleConnectionDataSource source = new SingleConnectionDataSource(connection, true);
    return new Restored(postgres, source, new JdbcTemplate(source));
  }

  private static void run(PostgreSQLContainer postgres, String... command) throws Exception {
    ExecResult result = postgres.execInContainer(command);
    assertThat(result.getExitCode()).as(result.getStderr()).isZero();
  }

  /** A disk that loses what does not fit, or refuses it as Linux does. */
  private void limitTheDisk(int size, boolean refuses) throws IOException {
    doAnswer(
            call -> {
              Path part = call.getArgument(0);
              return new FilterOutputStream(Files.newOutputStream(part)) {
                private int left = size;

                @Override
                public void write(byte[] bytes, int from, int length) throws IOException {
                  out.write(bytes, from, Math.min(length, left));
                  if (length > left && refuses) {
                    throw new IOException("No space left on device");
                  }
                  left -= Math.min(length, left);
                }
              };
            })
        .when(files)
        .open(any());
  }
}
