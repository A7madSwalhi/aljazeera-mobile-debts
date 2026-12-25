package com.aljazeera.debts.backup;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.common.AbstractRepositoryIT;
import com.aljazeera.debts.users.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class BackupRepositoryIT extends AbstractRepositoryIT {

  @Autowired private BackupRepository backups;

  @Test
  void aSavedBackupIsReadBack() {
    User user = savedUser();
    Long id =
        backups
            .save(
                new Backup(
                    "debts.dump",
                    BackupKind.MANUAL,
                    BackupStatus.FAILED,
                    5_000_000_000L,
                    "القرص ممتلئ",
                    user,
                    NOW))
            .getId();
    flushAndClear();

    Backup backup = backups.findById(id).orElseThrow();

    assertThat(backup.getId()).isEqualTo(id);
    assertThat(backup.getFileName()).isEqualTo("debts.dump");
    assertThat(backup.getKind()).isEqualTo(BackupKind.MANUAL);
    assertThat(backup.getStatus()).isEqualTo(BackupStatus.FAILED);
    assertThat(backup.getSizeBytes()).isEqualTo(5_000_000_000L);
    assertThat(backup.getError()).isEqualTo("القرص ممتلئ");
    assertThat(backup.getCreatedBy().getId()).isEqualTo(user.getId());
    assertThat(backup.getCreatedAt()).isEqualTo(NOW);
  }
}
