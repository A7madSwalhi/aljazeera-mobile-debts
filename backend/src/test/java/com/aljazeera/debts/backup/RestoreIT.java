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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.backup.BackupArchive.Contents;
import com.aljazeera.debts.backup.BackupArchive.Manifest;
import com.aljazeera.debts.backup.RestoreService.Restored;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.products.ImageStore;
import com.aljazeera.debts.users.Role;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * TC-12: restores into a running application, on a PostgreSQL of its own. Every refusal and every
 * failure must leave the data, the balances and the photos as they were.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, RestoreDatabases.class, RestoreService.class})
class RestoreIT {

  private static final Consumer<String> SILENT = _ -> {};

  @TempDir private static Path directory;

  @MockitoSpyBean private BackupFiles files;
  @MockitoSpyBean private ImageStore store;
  @MockitoSpyBean private RestoreDatabases databases;

  @Autowired private MockMvc mvc;
  @Autowired private BackupService backups;
  @Autowired private RestoreService restores;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private PostgreSQLContainer postgres;

  private CurrentUser actor;
  private long customer;
  private long product;

  @DynamicPropertySource
  static void folders(DynamicPropertyRegistry properties) {
    properties.add("app.images-dir", () -> images().toString());
    properties.add("app.backups-dir", () -> folder().toString());
    properties.add("app.pg-dump", () -> directory.resolve("pg_dump").toString());
    properties.add("app.pg-restore", () -> directory.resolve("pg_restore").toString());
  }

  @BeforeEach
  void aShopWithADebtAndAPhoto() throws Exception {
    program("pg_dump", "");
    // The files hold, fail and kill are for the tests
    program(
        "pg_restore",
        """
        touch started
        while [ -e hold ]; do sleep 0.05; done
        if [ -e fail ]; then head -c 100 > /dev/null; echo 'pg_restore: error: no' >&2; exit 1; fi
        if [ -e kill ]; then kill -9 $PPID; exit 1; fi
        """);
    long id =
        insert(
            "INSERT INTO users (username, password_hash, full_name, role)"
                + " VALUES ('restore-' || nextval('invoice_no_seq'), 'hash', 'سارة', 'VIEWER') RETURNING id");
    actor = new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
    customer =
        insert(
            "INSERT INTO customers (full_name, phone) VALUES ('سارة حداد',"
                + " '079' || lpad(nextval('invoice_no_seq')::text, 7, '0')) RETURNING id");
    product =
        insert(
            "INSERT INTO products (category_id, name, default_price)"
                + " SELECT min(id), 'سلعة ' || nextval('invoice_no_seq'), 250 FROM categories RETURNING id");
    sell("250.000", "60.000").andExpect(status().isCreated());
    photo();
  }

  @AfterEach
  void nothingStays() throws Exception {
    reset(files, store, databases);
    for (String name : List.of("hold", "fail", "kill", "started")) {
      Files.deleteIfExists(directory.resolve(name));
    }
    for (Path file : list(folder())) {
      Files.delete(file);
    }
  }

  // ---- a restore

  @Test
  void allTheDataComesBackAndTheWayBackWorksToo() throws Exception {
    String file = backup();
    State then = state();
    String photo = photoName();

    sell("99.000", "1.000").andExpect(status().isCreated());
    insert("INSERT INTO customers (full_name, phone) VALUES ('جديد', '0799999999') RETURNING id");
    jdbc.update("UPDATE users SET password_hash = 'changed' WHERE id = ?", actor.id());
    jdbc.update("UPDATE settings SET shop_name = 'اسم آخر', backup_keep = 1");
    // The old photo is deleted from the disk
    photo();
    assertThat(images().resolve(photo)).doesNotExist();
    insert(
        """
        INSERT INTO spring_session (primary_id, session_id, creation_time, last_access_time,
          max_inactive_interval, expiry_time)
        VALUES ('a', gen_random_uuid()::text, 0, 0, 1800, 0) RETURNING 1
        """);
    State later = state();
    assertThat(later).isNotEqualTo(then);

    List<String> progress = new ArrayList<>();
    Restored restored = restore(file, progress);

    assertThat(state()).isEqualTo(then);
    assertThat(restored.cleaned()).isTrue();
    assertThat(restored.manifest().totalDebt()).isEqualTo(totalDebt());
    assertThat(progress).anyMatch(line -> line.endsWith("\n" + restored.previous()));
    assertThat(count("spring_session")).isZero();
    assertThat(databaseNames()).containsExactly(postgres.getDatabaseName());
    // Written with the restored data, by nobody who is signed in
    assertThat(
            jdbc.queryForMap(
                """
                SELECT user_id, action, entity_type, new_values->>'fileName' AS file,
                  new_values->>'previousFileName' AS previous,
                  (SELECT file_name FROM backups b WHERE b.id = entity_id) AS entity
                FROM audit_logs ORDER BY id DESC LIMIT 1
                """))
        .containsEntry("user_id", null)
        .containsEntry("action", "RESTORE")
        .containsEntry("entity_type", "BACKUP")
        .containsEntry("file", file)
        .containsEntry("entity", file)
        .containsEntry("previous", restored.previous());
    // Both files are known, so they are shown and one day deleted
    mvc.perform(get("/api/backups").with(authentication(token())))
        .andExpect(jsonPath("$.status.problem").doesNotExist())
        .andExpect(jsonPath("$.backups[0].status").value("DONE"));
    // The shop goes on, with the next numbers
    sell("10.000", "5.000").andExpect(status().isCreated());

    restore(restored.previous(), new ArrayList<>());
    assertThat(state()).isEqualTo(later);
  }

  /** The backup before the restore must not make room by deleting the file that is needed. */
  @Test
  void theOldestDailyCopyCanBeRestored() throws Exception {
    String file = backup();
    jdbc.update(
        "UPDATE backups SET kind = 'AUTO', created_at = '2020-01-01' WHERE file_name = ?", file);
    jdbc.update("UPDATE settings SET backup_keep = 1");
    insert(
        "INSERT INTO backups (file_name, kind, status, size_bytes, created_at)"
            + " SELECT 'other.zip', 'AUTO', 'DONE', 1, now() RETURNING id");
    Files.write(folder().resolve("other.zip"), new byte[1]);
    restore(file, new ArrayList<>());
    assertThat(folder().resolve(file)).exists();
  }

  @Test
  void aPhotoThatWasDamagedOnTheDiskComesBackUnderANewName() throws Exception {
    String file = backup();
    State then = state();
    String photo = photoName();
    Files.writeString(images().resolve(photo), "damaged");

    restore(file, new ArrayList<>());

    assertThat(state()).isEqualTo(then);
    assertThat(photoName()).isNotEqualTo(photo);
    // The one that the old data named was not touched
    assertThat(images().resolve(photo)).hasContent("damaged");
  }

  @Test
  void anOlderBackupGetsTheTablesOfThisVersion() throws Exception {
    String old = "old_version";
    execute("CREATE DATABASE " + old + " TEMPLATE template0");
    PostgresServer server = new PostgresServer(details(old));
    Flyway.configure()
        .dataSource(server.url(old), postgres.getUsername(), postgres.getPassword())
        .target("2")
        .load()
        .migrate();
    try (Connection connection = server.connect(old);
        Statement statement = connection.createStatement()) {
      statement.execute("INSERT INTO customers (full_name, phone) VALUES ('قديم', '0790000001')");
    }
    String file = "debts-20260101-2300-00000001.zip";
    DatabaseDump dump = new DatabaseDump(directory.resolve("pg_dump").toString(), "", server);
    try (Connection connection = server.connect(old);
        Statement statement = connection.createStatement();
        var out = Files.newOutputStream(folder().resolve(file))) {
      connection.setAutoCommit(false);
      connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
      Contents contents = DatabaseSnapshot.contents(connection);
      assertThat(contents.schemaVersion()).isEqualTo("2");
      var snapshot = statement.executeQuery("SELECT pg_export_snapshot()");
      snapshot.next();
      String id = snapshot.getString(1);
      BackupArchive.write(
          out,
          Instant.now(),
          LocalDateTime.now(),
          contents,
          target -> dump.writeTo(id, target),
          List.of(),
          _ -> null);
    }
    execute("DROP DATABASE " + old);
    String current = backup();
    State before = state();
    long products = count("products");

    restore(file, new ArrayList<>());

    assertThat(jdbc.queryForList("SELECT full_name FROM customers", String.class))
        .containsExactly("قديم");
    assertThat(
            jdbc.queryForObject(
                "SELECT max(version::int) FROM flyway_schema_history", Integer.class))
        .isEqualTo(6);
    // The tables of a newer version come with their first rows
    assertThat(count("brand_names")).isEqualTo(11);
    assertThat(count("products")).isPositive().isLessThanOrEqualTo(products);

    restore(current, new ArrayList<>());
    assertThat(state()).isEqualTo(before);
  }

  // ---- refused before anything is touched

  @Test
  void aFileThatIsNotGoodIsRefused() throws Exception {
    String good = backup();
    byte[] bytes = Files.readAllBytes(folder().resolve(good));
    byte[] changed = bytes.clone();
    changed[bytes.length / 2]++;
    Files.write(folder().resolve("changed.zip"), changed);
    Files.write(folder().resolve("cut.zip"), Arrays.copyOf(bytes, bytes.length - 500));
    Files.write(folder().resolve("half.zip"), Arrays.copyOf(bytes, bytes.length / 2));
    Files.write(folder().resolve("empty.zip"), new byte[0]);
    Files.writeString(folder().resolve("text.zip"), "not a zip");
    try (var out = new ZipOutputStream(Files.newOutputStream(folder().resolve("foreign.zip")))) {
      out.putNextEntry(new ZipEntry("holiday.jpg"));
    }
    Files.createSymbolicLink(folder().resolve("link.zip"), folder().resolve(good));
    rewrite(good, "format.zip", text -> text.replace("\"format\" : 1", "\"format\" : 2"));
    rewrite(good, "schema.zip", text -> text.replace("\"6\"", "\"5.1\""));
    rewrite(good, "words.zip", text -> text.replace("\"6\"", "\"x\""));
    rewrite(good, "nothing.zip", _ -> "null");

    Map<String, String> reasons = new TreeMap<>();
    State before = state();
    for (Path file : list(folder())) {
      String name = file.getFileName().toString();
      if (!name.equals(good)) {
        reasons.put(name, refusal(name));
      }
    }
    String damaged = "ملف النسخة ناقص أو تالف";
    String newer = "الملف من إصدار أحدث من هذا النظام. حدّث النظام أولًا";
    assertThat(reasons)
        .containsAllEntriesOf(
            Map.of(
                "changed.zip", damaged,
                "cut.zip", damaged,
                "half.zip", damaged,
                "empty.zip", damaged,
                "text.zip", damaged,
                "foreign.zip", damaged,
                "nothing.zip", damaged,
                "format.zip", newer,
                "schema.zip", newer))
        .containsEntry("link.zip", "لا يوجد في مجلد النسخ ملف بهذا الاسم")
        .containsEntry("words.zip", "تعذرت قراءة إصدار قاعدة البيانات");
    assertThat(refusal("missing.zip")).isEqualTo("لا يوجد في مجلد النسخ ملف بهذا الاسم");
    for (String path : List.of("../images/x.zip", "/etc/passwd", "..", "", "a b.zip")) {
      assertThat(refusal(path)).startsWith("اكتب اسم الملف وحده");
    }
    untouched(before, 1);
  }

  @Test
  void aFullDiskIsNoticedBefore() throws Exception {
    String file = backup();
    State before = state();
    doReturn(BackupFiles.RESERVE).when(files).freeSpace();
    assertThat(refusal(file)).startsWith("المساحة الفارغة على القرص لا تكفي");
    reset(files);
    doReturn(BackupFiles.RESERVE).when(store).freeSpace();
    assertThat(refusal(file)).startsWith("المساحة الفارغة على القرص لا تكفي");
    untouched(before, 1);
  }

  @Test
  void nothingHappensWithoutTheConfirmation() throws Exception {
    String file = backup();
    State before = state();
    assertThat(restores.restore(file, _ -> false, SILENT)).isNull();
    untouched(before, 1);
  }

  // ---- failures on the way

  @Test
  void withoutABackupOfTheCurrentDataItStops() throws Exception {
    String file = backup();
    State before = state();
    doThrow(new IOException("No space left on device")).when(files).open(any());
    assertThat(failure(file)).isEqualTo("فشلت نسخة البيانات الحالية: القرص ممتلئ");
    untouched(before, 1);
  }

  /** The description is signed by nobody, so it is compared with what was really restored. */
  @Test
  void aDumpThatDoesNotFitItsDescriptionIsNotUsed() throws Exception {
    String good = backup();
    State before = state();
    String debt = BackupArchive.verify(folder().resolve(good)).totalDebt();
    rewrite(good, "debt.zip", text -> text.replace(debt, "1.000"));
    rewrite(good, "rows.zip", text -> text.replace("\"payments\" : ", "\"payments\" : 1"));
    String different = "محتوى قاعدة البيانات التي في الملف لا يطابق وصفه";
    assertThat(failure("debt.zip")).isEqualTo(different);
    assertThat(failure("rows.zip")).isEqualTo(different);
    untouched(before, 3);
  }

  @Test
  void aFailureAtAnyStepLeavesTheOldData() throws Exception {
    String file = backup();
    String photo = photoName();
    photo();
    State before = state();

    Files.createFile(directory.resolve("fail"));
    assertThat(failure(file)).isEqualTo("تعذرت قراءة قاعدة البيانات التي في الملف");
    Files.delete(directory.resolve("fail"));
    untouched(before, 2);

    doThrow(new UncheckedIOException(new IOException("No space left on device")))
        .when(store)
        .add(any(), any());
    assertThatThrownBy(() -> restores.restore(file, _ -> true, SILENT))
        .isInstanceOf(UncheckedIOException.class);
    reset(store);
    assertThat(images().resolve(photo)).doesNotExist();
    untouched(before, 3);

    doThrow(new SQLException("no")).when(databases).makeLive(any(), any());
    assertThatThrownBy(() -> restores.restore(file, _ -> true, SILENT))
        .isInstanceOf(SQLException.class);
    reset(databases);
    untouched(before, 4);

    // The guard was lost, so something could have been saved after the backup
    doAnswer(
            call -> {
              call.getArgument(1, Connection.class).close();
              return call.callRealMethod();
            })
        .when(databases)
        .makeLive(any(), any());
    assertThatThrownBy(() -> restores.restore(file, _ -> true, SILENT))
        .isInstanceOf(SQLException.class);
    reset(databases);
    untouched(before, 5);
  }

  @Test
  void aLostAnswerToTheSwitchIsLookedUp() throws Exception {
    String file = backup();
    State then = state();
    sell("20.000", "1.000").andExpect(status().isCreated());
    doAnswer(
            call -> {
              call.callRealMethod();
              throw new SQLException("An I/O error occurred", "08006");
            })
        .when(databases)
        .makeLive(any(), any());
    restore(file, new ArrayList<>());
    assertThat(state()).isEqualTo(then);
  }

  // ---- meanwhile

  /** Whoever saves meanwhile gets an answer that it was not saved, never a success that is lost. */
  @Test
  void nothingIsSavedMeanwhileAndNothingElseRuns() throws Exception {
    String file = backup();
    State then = state();
    Files.createFile(directory.resolve("hold"));
    CompletableFuture<Restored> restore =
        CompletableFuture.supplyAsync(() -> {
          try {
            return restores.restore(file, _ -> true, SILENT);
          } catch (IOException | SQLException e) {
            throw new IllegalStateException(e);
          }
        });
    await("started");

    sell("30.000", "1.000")
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("RESTORING"));
    mvc.perform(get("/api/customers").with(authentication(token()))).andExpect(status().isOk());
    assertThat(refusal(file)).startsWith("تعمل الآن استعادة أخرى");
    // The daily one, and one whose request came just before
    assertThat(backups.create(BackupKind.MANUAL, null)).isEmpty();
    // A sale that was past the check already waits, and fails with the switch
    CompletableFuture<Integer> late =
        CompletableFuture.supplyAsync(
            () -> jdbc.update("UPDATE customers SET full_name = 'ضاع' WHERE id = ?", customer));
    TimeUnit.MILLISECONDS.sleep(500);
    assertThat(late).isNotDone();

    Files.delete(directory.resolve("hold"));
    restore.get(60, TimeUnit.SECONDS);
    assertThat(late).failsWithin(10, TimeUnit.SECONDS);
    settle();
    assertThat(state()).isEqualTo(then);
    sell("30.000", "1.000").andExpect(status().isCreated());
  }

  // ---- the command

  @Test
  void theCommandAsksForTheDayOfTheFile() throws Exception {
    String file = backup();
    State then = state();
    String day =
        LocalDate.now(ClockConfiguration.ZONE).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    sell("40.000", "1.000").andExpect(status().isCreated());
    State before = state();

    for (String answer : List.of("", "\n", "نعم\n", "01/01/2020\n")) {
      Outcome no = command(answer, file);
      assertThat(no.code).isEqualTo(1);
      assertThat(no.output).contains("تاريخ النسخة: " + day, "ستحل هذه النسخة محل كل البيانات");
      assertThat(no.error).contains("أُلغيت الاستعادة", "لم تُستبدل بياناتك الحالية");
    }
    Outcome damaged = command("", "missing.zip", "--yes");
    assertThat(damaged.code).isEqualTo(1);
    assertThat(damaged.error).contains("لا يوجد في مجلد النسخ", "لم تُستبدل");
    assertThat(command("", file, "--force").code).isEqualTo(1);
    assertThat(command("").output).contains(file);
    untouched(before, 1);

    Outcome yes = command(day + "\n", file);
    settle();
    assertThat(yes.error).isEmpty();
    assertThat(yes.code).isZero();
    assertThat(yes.output)
        .contains("تمت الاستعادة", "docker compose exec app restore debts-")
        .doesNotContain(postgres.getPassword() + "\n", "jdbc:");
    assertThat(state()).isEqualTo(then);
  }

  @Test
  void aKilledCommandLeavesTheOldDataAndTheNextOneWorks() throws Exception {
    String file = backup();
    State then = state();
    sell("50.000", "1.000").andExpect(status().isCreated());
    State before = state();

    Files.createFile(directory.resolve("kill"));
    assertThat(command("", file, "--yes").code).isEqualTo(137);
    Files.delete(directory.resolve("kill"));
    assertThat(state()).isEqualTo(before);
    sell("50.000", "1.000").andExpect(status().isCreated());

    Outcome again = command("", file, "--yes");
    settle();
    assertThat(again.code).as(again.error).isZero();
    assertThat(state()).isEqualTo(then);
    assertThat(databaseNames()).containsExactly(postgres.getDatabaseName());
  }

  // ---- helpers

  /**
   * Everything that counts: the rows of each table, what each customer owes, and the content of the
   * photo of each product. The log and the list of the backups change with every backup.
   */
  private record State(
      Map<String, String> tables, List<String> debts, Map<String, String> photos) {}

  private State state() throws IOException {
    Map<String, String> tables = new TreeMap<>();
    for (String table :
        jdbc.queryForList(
            """
            SELECT tablename FROM pg_tables WHERE schemaname = 'public'
            AND tablename NOT LIKE 'spring%' AND tablename NOT IN ('audit_logs', 'backups')
            """,
            String.class)) {
      // The name of a photo may change, its content is compared below
      tables.put(
          table,
          jdbc.queryForObject(
              "SELECT count(*) || md5(string_agg((to_jsonb(t) - 'image_path')::text, '|'"
                  + " ORDER BY to_jsonb(t)::text)) FROM "
                  + table
                  + " t",
              String.class));
    }
    Map<String, String> photos = new HashMap<>();
    for (Map<String, Object> row :
        jdbc.queryForList("SELECT id, image_path FROM products WHERE image_path IS NOT NULL")) {
      for (String name : ImageStore.filesOf((String) row.get("image_path"))) {
        photos.put(
            row.get("id") + (name.contains("-thumb") ? " small" : " full"),
            BackupArchive.sha256(Files.newInputStream(images().resolve(name))));
      }
    }
    return new State(
        tables,
        jdbc.queryForList(
            "SELECT customer_id || ' ' || sum(remaining) FROM invoice_balances GROUP BY customer_id"
                + " ORDER BY customer_id",
            String.class),
        photos);
  }

  /** And the shop can save again. */
  private void untouched(State before, int files) throws Exception {
    assertThat(state()).isEqualTo(before);
    assertThat(databaseNames()).containsExactly(postgres.getDatabaseName());
    assertThat(
            list(folder()).stream()
                .filter(file -> file.getFileName().toString().startsWith("debts-")))
        .hasSize(files)
        .noneMatch(file -> file.toString().endsWith(".part"));
    assertThat(jdbc.update("UPDATE customers SET address = address")).isPositive();
  }

  private Restored restore(String file, List<String> progress) throws Exception {
    Restored restored = restores.restore(file, _ -> true, progress::add);
    settle();
    return restored;
  }

  /** The pool notices after half a second without use that its connections ended. */
  private static void settle() throws InterruptedException {
    TimeUnit.MILLISECONDS.sleep(700);
  }

  /** Refused before the question. */
  private String refusal(String file) {
    return messageOf(
        file,
        _ -> {
          throw new AssertionError("It asked for " + file);
        });
  }

  private String failure(String file) {
    return messageOf(file, _ -> true);
  }

  private String messageOf(String file, Predicate<Manifest> confirm) {
    try {
      restores.restore(file, confirm, SILENT);
    } catch (BackupException e) {
      return e.getMessage();
    } catch (IOException | SQLException e) {
      throw new IllegalStateException(e);
    }
    throw new AssertionError("Restored: " + file);
  }

  private String backup() throws SQLException {
    Backup backup = backups.create(BackupKind.MANUAL, null).orElseThrow();
    assertThat(backup.getStatus()).isEqualTo(BackupStatus.DONE);
    return backup.getFileName();
  }

  /** The same file with another description, whose own checksum is right. */
  private static void rewrite(String from, String to, UnaryOperator<String> change)
      throws IOException {
    try (ZipFile zip = new ZipFile(folder().resolve(from).toFile());
        ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(folder().resolve(to)))) {
      for (ZipEntry entry : zip.stream().toList()) {
        out.putNextEntry(new ZipEntry(entry.getName()));
        byte[] content = zip.getInputStream(entry).readAllBytes();
        if (entry.getName().equals(BackupArchive.MANIFEST)) {
          String text = new String(content, StandardCharsets.UTF_8);
          assertThat(change.apply(text)).isNotEqualTo(text);
          content = change.apply(text).getBytes(StandardCharsets.UTF_8);
        }
        out.write(content);
      }
    }
  }

  private ResultActions sell(String total, String paid) throws Exception {
    return mvc.perform(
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
                    .formatted(UUID.randomUUID(), customer, product, total, paid)));
  }

  private void photo() throws Exception {
    BufferedImage image = new BufferedImage(500, 300, BufferedImage.TYPE_INT_RGB);
    image.setRGB(100, 100, 200, 100, new Random().ints(20_000).toArray(), 0, 200);
    ByteArrayOutputStream content = new ByteArrayOutputStream();
    ImageIO.write(image, "png", content);
    mvc.perform(
            put("/api/products/{id}/image", product)
                .with(authentication(token()))
                .with(csrf())
                .content(content.toByteArray()))
        .andExpect(status().isNoContent());
  }

  private String photoName() {
    return jdbc.queryForObject(
        "SELECT image_path FROM products WHERE id = ?", String.class, product);
  }

  private String totalDebt() {
    return jdbc.queryForObject("SELECT sum(remaining)::text FROM invoice_balances", String.class);
  }

  private long insert(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  private List<String> databaseNames() {
    return jdbc.queryForList(
        "SELECT datname FROM pg_database WHERE datname <> 'postgres' AND NOT datistemplate",
        String.class);
  }

  private void execute(String sql) throws SQLException {
    try (Connection connection =
            DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  private JdbcConnectionDetails details(String database) {
    return new JdbcConnectionDetails() {
      @Override
      public String getUsername() {
        return postgres.getUsername();
      }

      @Override
      public String getPassword() {
        return postgres.getPassword();
      }

      @Override
      public String getJdbcUrl() {
        return "jdbc:postgresql://%s:%d/%s"
            .formatted(postgres.getHost(), postgres.getMappedPort(5432), database);
      }
    };
  }

  private UsernamePasswordAuthenticationToken token() {
    return UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of());
  }

  private static void await(String file) throws InterruptedException {
    for (int i = 0; i < 600 && !Files.exists(directory.resolve(file)); i++) {
      TimeUnit.MILLISECONDS.sleep(50);
    }
    assertThat(directory.resolve(file)).exists();
  }

  private record Outcome(int code, String output, String error) {}

  /** In a process of its own, as in the container. */
  private Outcome command(String input, String... arguments) throws Exception {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
        .filter(argument -> argument.startsWith("-javaagent:") && argument.contains("jacoco"))
        .forEach(command::add);
    command.addAll(
        List.of(
            "-Dstdout.encoding=UTF-8",
            "-Dstderr.encoding=UTF-8",
            "-cp",
            System.getProperty("java.class.path"),
            RestoreCommand.class.getName()));
    command.addAll(List.of(arguments));
    Path in = Files.writeString(directory.resolve("in"), input);
    ProcessBuilder builder =
        new ProcessBuilder(command)
            .redirectInput(in.toFile())
            .redirectOutput(directory.resolve("out").toFile())
            .redirectError(directory.resolve("err").toFile());
    builder
        .environment()
        .putAll(
            Map.of(
                "SPRING_DATASOURCE_URL", postgres.getJdbcUrl(),
                "SPRING_DATASOURCE_USERNAME", postgres.getUsername(),
                "SPRING_DATASOURCE_PASSWORD", postgres.getPassword(),
                "APP_IMAGES_DIR", images().toString(),
                "APP_BACKUPS_DIR", folder().toString(),
                "APP_PG_DUMP", directory.resolve("pg_dump").toString(),
                "APP_PG_RESTORE", directory.resolve("pg_restore").toString()));
    Process process = builder.start();
    try {
      assertThat(process.waitFor(120, TimeUnit.SECONDS)).isTrue();
    } finally {
      process.destroyForcibly();
    }
    return new Outcome(
        process.exitValue(),
        Files.readString(directory.resolve("out"), StandardCharsets.UTF_8),
        Files.readString(directory.resolve("err"), StandardCharsets.UTF_8));
  }

  /** The real one, inside the container of the database: a developer may not have it. */
  private void program(String name, String before) throws IOException {
    Path script = directory.resolve(name);
    Files.writeString(
        script,
        """
        #!/bin/sh
        cd '%s'
        %s
        exec docker exec -i -e PGUSER -e PGDATABASE -e PGPASSWORD %s %s "$@"
        """
            .formatted(directory, before, postgres.getContainerId(), name));
    Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
  }

  private static Path images() {
    return directory.resolve("images");
  }

  private static Path folder() {
    return directory.resolve("backups");
  }

  private static List<Path> list(Path folder) throws IOException {
    if (!Files.isDirectory(folder)) {
      return List.of();
    }
    try (Stream<Path> found = Files.list(folder)) {
      return found.toList();
    }
  }
}
