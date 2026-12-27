package com.aljazeera.debts.backup;

import com.aljazeera.debts.common.ApiException;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** What the ADMIN sees of the backups. */
@Service
class BackupQueries {

  /** DAMAGED is a copy that was good, and whose file is now missing or cut short. */
  enum State {
    RUNNING,
    DONE,
    FAILED,
    DAMAGED
  }

  enum Problem {
    /** The last attempt failed, or its file is damaged. */
    LAST_FAILED,
    /** No good copy for two days, or none at all. */
    TOO_OLD,
    /** The copies are good, but for two days none reached the folder outside the computer. */
    NOT_COPIED,
    /** Google Drive takes no more copies until an ADMIN connects it again. */
    DRIVE_ENDED,
    DRIVE_FULL,
    /** Connected, and for two days nothing was uploaded. */
    DRIVE_LATE
  }

  /**
   * @param error the reason of a failure, null otherwise
   */
  record BackupView(
      Long id, Instant createdAt, BackupKind kind, State status, Long sizeBytes, String error) {}

  /**
   * @param lastSuccessAt null without any good copy
   * @param problem null when all is well
   * @param reason with LAST_FAILED
   */
  record StatusView(Instant lastSuccessAt, Problem problem, String reason) {}

  record ListView(StatusView status, List<BackupView> backups) {}

  private static final String DAMAGED = "ملف النسخة ناقص أو مفقود";
  private static final Logger LOG = LoggerFactory.getLogger(BackupQueries.class);

  private final BackupRepository backups;
  private final BackupFiles files;
  private final GoogleUploads drive;
  private final Clock clock;

  BackupQueries(BackupRepository backups, BackupFiles files, GoogleUploads drive, Clock clock) {
    this.drive = drive;
    this.backups = backups;
    this.files = files;
    this.clock = clock;
  }

  ListView list() {
    List<BackupView> views = views();
    return new ListView(status(views), views);
  }

  StatusView status() {
    return status(views());
  }

  private List<BackupView> views() {
    return backups.findAllForList(clock.instant().minus(BackupService.FAILURES_SHOWN)).stream()
        .map(this::view)
        .toList();
  }

  private BackupView view(Backup backup) {
    State state = State.valueOf(backup.getStatus().name());
    if (state == State.DONE && !files.isComplete(backup)) {
      state = State.DAMAGED;
    }
    return new BackupView(
        backup.getId(),
        backup.getCreatedAt(),
        backup.getKind(),
        state,
        backup.getSizeBytes(),
        state == State.DAMAGED ? DAMAGED : backup.getError());
  }

  private StatusView status(List<BackupView> views) {
    Instant now = clock.instant();
    Instant lastSuccess =
        views.stream()
            .filter(view -> view.status() == State.DONE && !view.createdAt().isAfter(now))
            .findFirst()
            .map(BackupView::createdAt)
            .orElse(null);
    Optional<BackupView> last =
        views.stream().filter(view -> view.status() != State.RUNNING).findFirst();
    if (last.isPresent() && last.get().status() != State.DONE) {
      return new StatusView(lastSuccess, Problem.LAST_FAILED, last.get().error());
    }
    boolean tooOld = lastSuccess == null || !lastSuccess.plus(BackupService.TOO_OLD).isAfter(now);
    if (tooOld) {
      return new StatusView(lastSuccess, Problem.TOO_OLD, null);
    }
    return new StatusView(lastSuccess, outside(now), null);
  }

  /**
   * Whether the good copies also leave the computer. One answer for both ways: while Google Drive
   * is connected it says how that goes, and a USB disk that stays behind is no danger then.
   */
  private Problem outside(Instant now) {
    if (drive.isUsed()) {
      return drive.problem(now);
    }
    Instant copied = files.lastCopiedOutside();
    return copied != null && !copied.plus(BackupService.TOO_OLD).isAfter(now)
        ? Problem.NOT_COPIED
        : null;
  }

  /** The file of a good copy, after reading it whole: what leaves the computer must be usable. */
  Resource file(Long id) {
    Backup backup =
        backups
            .findById(id)
            .filter(found -> found.getStatus() == BackupStatus.DONE)
            .orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "BACKUP_NOT_FOUND", "النسخة غير موجودة"));
    try {
      Path file = files.resolve(backup.getFileName());
      if (!files.isComplete(backup)) {
        throw new NoSuchFileException(backup.getFileName());
      }
      BackupArchive.verify(file);
      return new FileSystemResource(file);
    } catch (IOException e) {
      LOG.error("The backup {} is damaged", id, e);
      throw new ApiException(
          HttpStatus.CONFLICT, "BACKUP_DAMAGED", DAMAGED + ". نزّل نسخة أخرى من القائمة.");
    }
  }
}
