package com.aljazeera.debts.backup;

import java.sql.SQLException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Looks every minute whether the daily backup is due, instead of waiting for its time: that also
 * works after the computer was off or asleep, and when the time in the settings changes.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty("app.backup-schedule")
class BackupSchedule {

  private static final Logger LOG = LoggerFactory.getLogger(BackupSchedule.class);

  private final BackupService backups;
  private final GoogleUploads uploads;

  BackupSchedule(BackupService backups, GoogleUploads uploads) {
    this.backups = backups;
    this.uploads = uploads;
  }

  /** Not in the first seconds, when the computer is still starting everything else. */
  @Scheduled(initialDelay = 30, fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
  void look() {
    try {
      backups.createIfDue();
    } catch (SQLException | RuntimeException e) {
      LOG.error("The daily backup could not start. The next attempt is in a minute", e);
    }
  }

  /** Only starts it. The upload has a thread of its own, so the next backup never waits for it. */
  @Scheduled(initialDelay = 45, fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
  void lookForUpload() {
    try {
      uploads.startIfDue();
    } catch (RuntimeException e) {
      LOG.error("The upload to Google Drive could not start. The next attempt is in a minute", e);
    }
  }
}
