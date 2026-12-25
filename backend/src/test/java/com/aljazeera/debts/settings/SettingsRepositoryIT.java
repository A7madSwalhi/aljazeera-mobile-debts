package com.aljazeera.debts.settings;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.common.AbstractRepositoryIT;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class SettingsRepositoryIT extends AbstractRepositoryIT {

  @Autowired private SettingsRepository settings;

  @Test
  void theMigrationInsertsTheDefaults() {
    assertThat(settings.findAll()).hasSize(1);

    Settings defaults = settings.findById((short) 1).orElseThrow();

    assertThat(defaults.getShopName()).isEqualTo("الجزيرة موبيل");
    assertThat(defaults.getShopPhone()).isNull();
    assertThat(defaults.getShopAddress()).isNull();
    assertThat(defaults.getLateDays()).isEqualTo(30);
    assertThat(defaults.getBackupTime()).isEqualTo(LocalTime.of(23, 0));
    assertThat(defaults.getBackupKeep()).isEqualTo(30);
    assertThat(defaults.getUpdatedAt()).isNotNull();
  }
}
