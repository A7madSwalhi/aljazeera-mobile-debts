package com.aljazeera.debts.backup;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.backup.BackupArchive.Contents;
import com.aljazeera.debts.backup.BackupArchive.Manifest;
import com.aljazeera.debts.backup.BackupArchive.Part;
import com.aljazeera.debts.products.ImageStore;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import tools.jackson.databind.json.JsonMapper;

/**
 * Replaces all the data with a backup (S-38). Everything is prepared beside the live data, which
 * changes in one step at the end. docs/03-system-design/backup.md says what a failure leaves.
 *
 * <p>Only in the command, and not a bean of the web application.
 */
class RestoreService {

  private static final String DIFFERENT = "محتوى قاعدة البيانات التي في الملف لا يطابق وصفه";

  /** How much bigger than its compressed dump a database can be, with its indexes and its log. */
  private static final int GROWTH = 25;

  private static final long EMPTY_DATABASE = 50L * 1024 * 1024;

  private final BackupService backups;
  private final BackupFiles files;
  private final DatabaseDump dump;
  private final RestoreDatabases databases;
  private final PostgresServer server;
  private final ImageStore images;
  private final Clock clock;

  RestoreService(
      BackupService backups,
      BackupFiles files,
      DatabaseDump dump,
      RestoreDatabases databases,
      PostgresServer server,
      ImageStore images,
      Clock clock) {
    this.backups = backups;
    this.files = files;
    this.dump = dump;
    this.databases = databases;
    this.server = server;
    this.images = images;
    this.clock = clock;
  }

  /**
   * @param previous the file with the data that was replaced
   * @param cleaned false if the old database is still on the disk. The next restore deletes it
   */
  record Restored(Manifest manifest, String previous, boolean cleaned) {}

  /**
   * Makes the backup file from an encrypted one of Google Drive, whose copy in the folder then
   * goes. A wrong password or a changed file leaves everything as it was.
   *
   * @param password asked when the file is there
   * @return the name to restore
   */
  String open(String encrypted, Supplier<String> password, Consumer<String> progress)
      throws IOException {
    Path source = files.resolveEncrypted(encrypted);
    refuseUnreadable(source);
    if (files.freeSpace() < Files.size(source) + BackupFiles.RESERVE) {
      throw new BackupException("القرص ممتلئ");
    }
    String typed = password.get();
    progress.accept("يجري فتح الملف المشفر…");
    Path plain = files.scratch("restore-open");
    try {
      try (InputStream in = new BufferedInputStream(Files.newInputStream(source));
          OutputStream out = files.openScratch(plain)) {
        EncryptedBackup.decrypt(in, out, typed);
      }
      BackupArchive.verify(plain);
      String name = files.plainName(encrypted);
      files.adopt(plain, name);
      Files.delete(source);
      return name;
    } finally {
      Files.deleteIfExists(plain);
    }
  }

  /**
   * @param confirm asked when the file is good, and before anything changes
   * @param progress gets a line for the user at each step
   * @return null if it was not confirmed
   * @throws BackupException when it was refused or failed. The live data is as it was
   */
  Restored restore(String name, Predicate<Manifest> confirm, Consumer<String> progress)
      throws IOException, SQLException {
    progress.accept("يجري فحص الملف…");
    try (ZipFile zip = BackupArchive.open(find(name))) {
      Manifest manifest = BackupArchive.verify(zip);
      refuseNewer(manifest);
      try (Connection maintenance =
          databases
              .begin()
              .orElseThrow(() -> new BackupException("تعمل الآن استعادة أخرى. انتظر حتى تنتهي"))) {
        databases.dropLeftovers(maintenance);
        refuseWithoutSpace(maintenance, manifest);
        if (!confirm.test(manifest)) {
          return null;
        }
        return replace(name, zip, manifest, maintenance, progress);
      }
    }
  }

  private Restored replace(
      String name,
      ZipFile zip,
      Manifest manifest,
      Connection maintenance,
      Consumer<String> progress)
      throws IOException, SQLException {
    String previous;
    progress.accept("توقف الحفظ في النظام. تؤخذ الآن نسخة من البيانات الحالية…");
    try (Connection guard = databases.stopSaving()) {
      previous = keepCurrent();
      progress.accept("اكتملت نسخة البيانات الحالية:\n" + previous);
      databases.closeAll(guard);

      progress.accept("تُجهز البيانات المستعادة بجانب الحالية…");
      databases.createPrepared(maintenance);
      Map<String, Part> parts =
          manifest.files().stream().collect(Collectors.toMap(Part::name, Function.identity()));
      dump.restore(
          out -> BackupArchive.copy(zip, parts.get(BackupArchive.DATABASE), out),
          databases.prepared());
      try (Connection prepared = server.connect(databases.prepared())) {
        compare(DatabaseSnapshot.contents(prepared), manifest);
        addPhotos(prepared, zip, manifest, parts);
      }
      migrate();
      try (Connection prepared = server.connect(databases.prepared())) {
        prepared.setAutoCommit(false);
        keepRowsOfBackups(prepared);
        writeLog(prepared, name, manifest, previous);
        prepared.commit();
      }

      progress.accept("كل شيء مطابق. تُستبدل البيانات الآن…");
      makeLive(maintenance, guard);
    } catch (IOException | SQLException | RuntimeException e) {
      if (!(e instanceof UnknownOutcomeException)) {
        clean(maintenance);
      }
      throw e;
    }
    return new Restored(manifest, previous, clean(maintenance));
  }

  // ---- before anything changes

  private Path find(String name) throws IOException {
    Path file = files.resolve(name);
    refuseUnreadable(file);
    return file;
  }

  private static void refuseUnreadable(Path file) throws BackupException {
    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
      throw new BackupException("لا يوجد في مجلد النسخ ملف بهذا الاسم");
    }
    if (!Files.isReadable(file)) {
      throw new BackupException(
          "لا يستطيع النظام قراءة الملف. نفّذ هذا الأمر ثم أعد المحاولة:\n"
              + "docker compose exec -u root app chown app /data/backups/"
              + file.getFileName());
    }
  }

  private void refuseNewer(Manifest manifest) throws BackupException {
    try {
      MigrationVersion newest =
          Arrays.stream(flyway(server.database()).info().all())
              .filter(migration -> migration.getState().isResolved())
              .map(MigrationInfo::getVersion)
              .filter(Objects::nonNull)
              .max(MigrationVersion::compareTo)
              .orElseThrow();
      if (MigrationVersion.fromVersion(manifest.schemaVersion()).compareTo(newest) > 0) {
        throw new BackupException(BackupArchive.NEWER);
      }
    } catch (FlywayException e) {
      throw new BackupException("تعذرت قراءة إصدار قاعدة البيانات", e);
    }
  }

  /**
   * For the backup of the current data, the second database and the photos. The three folders are
   * usually on one disk, so each must have room for all.
   */
  private void refuseWithoutSpace(Connection maintenance, Manifest manifest)
      throws IOException, SQLException {
    long needed = BackupFiles.RESERVE + EMPTY_DATABASE + databases.size(maintenance);
    needed += images.size();
    for (Part part : manifest.files()) {
      needed += part.name().equals(BackupArchive.DATABASE) ? part.size() * GROWTH : part.size();
    }
    if (Math.min(files.freeSpace(), images.freeSpace()) < needed) {
      throw new BackupException(
          "المساحة الفارغة على القرص لا تكفي. تحتاج الاستعادة نحو %d ميجابايت"
              .formatted(needed / (1024 * 1024) + 1));
    }
  }

  // ---- beside the live data

  private String keepCurrent() throws SQLException, BackupException {
    Backup current =
        backups
            .createBeforeRestore()
            .orElseThrow(
                () -> new BackupException("تعمل الآن نسخة احتياطية. انتظر حتى تنتهي ثم أعد الأمر"));
    if (current.getStatus() != BackupStatus.DONE) {
      throw new BackupException("فشلت نسخة البيانات الحالية: " + current.getError());
    }
    return current.getFileName();
  }

  private static void compare(Contents restored, Manifest manifest) throws BackupException {
    if (!restored.equals(
        new Contents(manifest.schemaVersion(), manifest.rows(), manifest.totalDebt()))) {
      throw new BackupException(DIFFERENT);
    }
  }

  /**
   * The live data does not name the new files, so they change nothing yet. The content of a name
   * never changes: if a file is there with another content, one of the two was damaged, and the
   * restored product gets the one of the backup under a new name.
   */
  private void addPhotos(
      Connection prepared, ZipFile zip, Manifest manifest, Map<String, Part> parts)
      throws IOException, SQLException {
    for (String photo : DatabaseSnapshot.images(prepared)) {
      boolean different = false;
      for (String file : ImageStore.filesOf(photo)) {
        Part part = parts.get(BackupArchive.IMAGES + file);
        if (part == null && !manifest.missingImages().contains(file)) {
          throw new BackupException(DIFFERENT);
        }
        different |=
            part != null
                && images.exists(file)
                && !BackupArchive.sha256(images.open(file)).equals(part.sha256());
      }
      String name = different ? ImageStore.newName() : photo;
      for (int i = 0; i < ImageStore.filesOf(photo).size(); i++) {
        Part part = parts.get(BackupArchive.IMAGES + ImageStore.filesOf(photo).get(i));
        String file = ImageStore.filesOf(name).get(i);
        if (part != null && !images.exists(file)) {
          ByteArrayOutputStream content = new ByteArrayOutputStream();
          BackupArchive.copy(zip, part, content);
          images.add(file, content.toByteArray());
        }
      }
      if (different) {
        update(prepared, "UPDATE products SET image_path = ? WHERE image_path = ?", name, photo);
      }
    }
    images.force();
  }

  /** An older backup gets the tables of this version, before anybody uses it. */
  private void migrate() throws BackupException {
    try {
      flyway(databases.prepared()).migrate();
    } catch (FlywayException e) {
      throw new BackupException("تعذر تحديث البيانات المستعادة إلى إصدار النظام", e);
    }
  }

  private Flyway flyway(String database) {
    return Flyway.configure()
        .dataSource(server.url(database), server.user(), server.password())
        .load();
  }

  /**
   * The files that are here now stay known after the switch, so that they are shown and deleted in
   * their time. Among them is the way back.
   */
  private void keepRowsOfBackups(Connection prepared) throws SQLException {
    try (PreparedStatement insert =
        prepared.prepareStatement(
            """
            INSERT INTO backups (file_name, kind, status, size_bytes, created_at)
            SELECT ?, ?, 'DONE', ?, ?
            WHERE NOT EXISTS (SELECT FROM backups WHERE file_name = ?)
            """)) {
      for (Backup backup : backups.complete()) {
        insert.setString(1, backup.getFileName());
        insert.setString(2, backup.getKind().name());
        insert.setLong(3, backup.getSizeBytes());
        insert.setTimestamp(4, Timestamp.from(backup.getCreatedAt()));
        insert.setString(5, backup.getFileName());
        insert.executeUpdate();
      }
    }
  }

  /**
   * In the restored database before the switch, so the line is there exactly when the restore is.
   * AuditService writes to the live database only.
   */
  private void writeLog(Connection prepared, String name, Manifest manifest, String previous)
      throws SQLException {
    Map<String, String> values = new LinkedHashMap<>();
    values.put("fileName", name);
    values.put("backupCreatedAt", manifest.createdAt());
    values.put("previousFileName", previous);
    try (PreparedStatement insert =
        prepared.prepareStatement(
            """
            INSERT INTO audit_logs (action, entity_type, entity_id, new_values, created_at)
            VALUES (?, ?, (SELECT max(id) FROM backups WHERE file_name = ?), ?::jsonb, ?)
            """)) {
      insert.setString(1, AuditAction.RESTORE.name());
      insert.setString(2, AuditEntityType.BACKUP.name());
      insert.setString(3, name);
      insert.setString(4, new JsonMapper().writeValueAsString(values));
      insert.setTimestamp(5, Timestamp.from(clock.instant()));
      insert.executeUpdate();
    }
  }

  // ---- the switch

  private void makeLive(Connection maintenance, Connection guard) throws SQLException, IOException {
    try {
      databases.makeLive(maintenance, guard);
    } catch (SQLException e) {
      // The connection may break after the change and before its answer
      if (!isSwitched(e)) {
        throw e;
      }
    }
  }

  private boolean isSwitched(SQLException error) throws UnknownOutcomeException {
    try {
      return databases.isSwitched();
    } catch (SQLException e) {
      error.addSuppressed(e);
      throw new UnknownOutcomeException(error);
    }
  }

  /** The database went away during the switch. It holds the old data or the new, and not both. */
  static final class UnknownOutcomeException extends BackupException {

    UnknownOutcomeException(Throwable cause) {
      super("انقطع الاتصال بقاعدة البيانات أثناء الاستبدال", cause);
    }
  }

  /** The old data is in its backup. The restore is complete, whatever happens here. */
  private boolean clean(Connection maintenance) {
    try {
      databases.dropLeftovers(maintenance);
      return true;
    } catch (SQLException e) {
      return false;
    }
  }

  private static void update(Connection connection, String sql, String... values)
      throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int i = 0; i < values.length; i++) {
        statement.setString(i + 1, values[i]);
      }
      statement.executeUpdate();
    }
  }
}
