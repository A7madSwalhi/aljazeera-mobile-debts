package com.aljazeera.debts.backup;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.backup.BackupArchive.Contents;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.products.ImageStore;
import com.aljazeera.debts.settings.Settings;
import com.aljazeera.debts.settings.SettingsRepository;
import com.aljazeera.debts.users.UserRepository;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NotDirectoryException;
import java.nio.file.ReadOnlyFileSystemException;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Period;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Makes the backups, and deletes the old ones that are no longer needed (FR-13). */
@Service
class BackupService {

  /** After a failed automatic backup. A full disk or a restarting database needs time. */
  static final Duration RETRY_AFTER = Duration.ofHours(1);

  /** A failure has no file. The ADMIN sees the recent ones only. */
  static final Period FAILURES_SHOWN = Period.ofDays(30);

  static final Duration TOO_OLD = Duration.ofDays(2);

  private static final Logger LOG = LoggerFactory.getLogger(BackupService.class);
  private static final DateTimeFormatter NAME_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");

  private final BackupRepository backups;
  private final BackupFiles files;
  private final DatabaseDump dump;
  private final DataSource dataSource;
  private final ImageStore images;
  private final SettingsRepository settings;
  private final UserRepository users;
  private final AuditService auditService;
  private final TransactionTemplate transaction;
  private final Clock clock;

  BackupService(
      BackupRepository backups,
      BackupFiles files,
      DatabaseDump dump,
      DataSource dataSource,
      ImageStore images,
      SettingsRepository settings,
      UserRepository users,
      AuditService auditService,
      TransactionTemplate transaction,
      Clock clock) {
    this.backups = backups;
    this.files = files;
    this.dump = dump;
    this.dataSource = dataSource;
    this.images = images;
    this.settings = settings;
    this.users = users;
    this.auditService = auditService;
    this.transaction = transaction;
    this.clock = clock;
  }

  // ---- making one

  /**
   * Returns the backup as it ended, done or failed. Empty while another one is running.
   *
   * @param actorId null for the automatic one
   */
  Optional<Backup> create(BackupKind kind, Long actorId) throws SQLException {
    return create(kind, actorId, true);
  }

  /** Deletes no old one: the next to go could be the one that is about to be restored. */
  Optional<Backup> createBeforeRestore() throws SQLException {
    return create(BackupKind.MANUAL, null, false);
  }

  /** Those whose file is there. */
  List<Backup> complete() {
    return backups.findAllByStatusOrderByCreatedAtDescIdDesc(BackupStatus.DONE).stream()
        .filter(files::isComplete)
        .toList();
  }

  private Optional<Backup> create(BackupKind kind, Long actorId, boolean deleteOld)
      throws SQLException {
    // The photos first: one that is replaced after the snapshot must still be there to copy
    try (ImageStore.Hold _ = images.holdFiles();
        DatabaseSnapshot snapshot = DatabaseSnapshot.open(dataSource).orElse(null)) {
      if (snapshot == null) {
        return Optional.empty();
      }
      closeInterruptedOnes();
      Backup backup = start(kind, actorId);
      try {
        finish(backup, files.write(backup.getFileName(), out -> write(snapshot, out)));
      } catch (IOException | RuntimeException e) {
        LOG.error("The backup {} failed", backup.getFileName(), e);
        return Optional.of(fail(backup, reason(e)));
      }
      LOG.info("The backup {} is complete", backup.getFileName());
      if (deleteOld) {
        deleteUnneeded();
      }
      return Optional.of(backup);
    }
  }

  private void write(DatabaseSnapshot snapshot, OutputStream out) throws IOException {
    Contents contents;
    List<String> photos;
    try {
      contents = snapshot.contents();
      photos =
          snapshot.images().stream().flatMap(name -> ImageStore.filesOf(name).stream()).toList();
    } catch (SQLException e) {
      throw new BackupException("تعذرت قراءة قاعدة البيانات", e);
    }
    BackupArchive.write(
        out,
        clock.instant(),
        LocalDateTime.now(clock),
        contents,
        target -> dump.writeTo(snapshot.id(), target),
        photos,
        images::open);
  }

  private Backup start(BackupKind kind, Long actorId) {
    // The time is for people. The rest keeps two names apart
    String name =
        "debts-%s-%s.zip"
            .formatted(
                NAME_TIME.format(LocalDateTime.now(clock)),
                UUID.randomUUID().toString().substring(0, 8));
    return backups.save(
        new Backup(
            name,
            kind,
            BackupStatus.RUNNING,
            null,
            null,
            actorId == null ? null : users.findById(actorId).orElseThrow(),
            clock.instant().truncatedTo(ChronoUnit.MICROS)));
  }

  /** The row and its line in the audit log together. Without them the file does not stay. */
  private void finish(Backup backup, long size) throws IOException {
    try {
      transaction.executeWithoutResult(_ -> {
        backup.succeed(size);
        backups.save(backup);
        auditService.record(
            backup.getCreatedBy() == null
                ? AuditActor.none()
                : AuditActor.user(backup.getCreatedBy().getId()),
            AuditAction.CREATE,
            AuditEntityType.BACKUP,
            backup.getId(),
            AuditValues.none(),
            describe(backup));
      });
    } catch (RuntimeException e) {
      files.delete(backup.getFileName());
      throw e;
    }
  }

  /**
   * A day has one failed line at most: the next attempt for the same time that fails too takes its
   * place.
   */
  private Backup fail(Backup backup, String reason) {
    backup.fail(reason);
    return transaction.execute(_ -> {
      if (backup.getKind() == BackupKind.AUTO) {
        backups.findAutomatic(lastTime(), backup.getCreatedAt()).stream()
            .filter(earlier -> earlier.getStatus() == BackupStatus.FAILED)
            .filter(earlier -> !earlier.getId().equals(backup.getId()))
            .forEach(backups::delete);
      }
      return backups.save(backup);
    });
  }

  /**
   * The lock is ours, so whatever still says that it is running belongs to a process that died. If
   * it died after the file was complete, the file counts.
   */
  private void closeInterruptedOnes() {
    for (Backup backup : backups.findAllByStatusOrderByCreatedAtDescIdDesc(BackupStatus.RUNNING)) {
      try {
        files.deleteUnfinished(backup.getFileName());
        if (files.exists(backup.getFileName())) {
          BackupArchive.verify(files.resolve(backup.getFileName()));
          finish(backup, Files.size(files.resolve(backup.getFileName())));
          continue;
        }
      } catch (IOException | RuntimeException e) {
        LOG.warn("The interrupted backup {} is not usable", backup.getFileName(), e);
      }
      fail(backup, "توقف النظام قبل أن تكتمل النسخة");
    }
  }

  /** The text is ours: the message of an exception may say too much. */
  private static String reason(Exception error) {
    if (error instanceof BackupException) {
      return error.getMessage();
    }
    if (String.valueOf(error.getMessage()).contains("No space left on device")
        || String.valueOf(error.getMessage()).contains("Disk quota exceeded")) {
      return "القرص ممتلئ";
    }
    if (error instanceof AccessDeniedException
        || error instanceof NotDirectoryException
        || error instanceof FileAlreadyExistsException
        || error instanceof ReadOnlyFileSystemException
        || String.valueOf(error.getMessage()).contains("Read-only file system")
        // The folder of another account, whose permissions we may not change
        || String.valueOf(error.getMessage()).contains("Operation not permitted")) {
      return "لا يمكن الكتابة في مجلد النسخ";
    }
    return "خطأ غير متوقع";
  }

  // ---- the automatic one

  /** Called every minute. */
  void createIfDue() throws SQLException {
    if (isDue()) {
      create(BackupKind.AUTO, null);
    } else if (backups.existsByStatus(BackupStatus.RUNNING)) {
      closeInterrupted();
    }
  }

  private void closeInterrupted() throws SQLException {
    try (DatabaseSnapshot lock = DatabaseSnapshot.open(dataSource).orElse(null)) {
      if (lock != null) {
        closeInterruptedOnes();
      }
    }
  }

  /**
   * Whether the last time for a backup has passed without one. So it does not matter if the
   * computer was off or asleep then. A copy dated in the future, from a clock that was wrong, does
   * not count.
   */
  private boolean isDue() {
    Instant now = clock.instant();
    List<Backup> sinceThen = backups.findAutomatic(lastTime(), now);
    return sinceThen.stream().noneMatch(backup -> backup.getStatus() == BackupStatus.DONE)
        && sinceThen.stream()
            .filter(backup -> backup.getStatus() == BackupStatus.FAILED)
            .noneMatch(backup -> backup.getCreatedAt().plus(RETRY_AFTER).isAfter(now));
  }

  /** The last time that the daily backup had to run, today or yesterday. */
  private Instant lastTime() {
    ZonedDateTime now = ZonedDateTime.now(clock);
    LocalTime daily = settings.current().getBackupTime();
    LocalDate day =
        daily.isAfter(now.toLocalTime()) ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    return day.atTime(daily).atZone(ClockConfiguration.ZONE).toInstant();
  }

  // ---- old ones

  /**
   * Only after a new one succeeded, and only files of our own rows. A copy whose file is damaged is
   * not counted and not deleted: it takes no place from a good one. The row of a file that is gone
   * goes after a month.
   */
  private void deleteUnneeded() {
    try {
      List<Backup> done = backups.findAllByStatusOrderByCreatedAtDescIdDesc(BackupStatus.DONE);
      Settings current = settings.current();
      List<Backup> complete = done.stream().filter(files::isComplete).toList();
      for (Backup backup : BackupRetention.unneeded(complete, current.getBackupKeep())) {
        delete(backup);
      }
      Instant monthAgo = clock.instant().minus(FAILURES_SHOWN);
      for (Backup backup : done) {
        if (backup.getCreatedAt().isBefore(monthAgo) && !files.exists(backup.getFileName())) {
          delete(backup);
        }
      }
    } catch (IOException | RuntimeException e) {
      // The new copy is good. The next one tries again
      LOG.warn("The old backups were not deleted", e);
    }
  }

  /** The file first: a row without its file is found again, and a file without its row is not. */
  private void delete(Backup backup) throws IOException {
    files.delete(backup.getFileName());
    transaction.executeWithoutResult(_ -> {
      backups.delete(backup);
      auditService.record(
          AuditActor.none(),
          AuditAction.DELETE,
          AuditEntityType.BACKUP,
          backup.getId(),
          describe(backup),
          AuditValues.none());
    });
  }

  private static AuditValues describe(Backup backup) {
    return AuditValues.of("fileName", backup.getFileName()).with("kind", backup.getKind());
  }
}
