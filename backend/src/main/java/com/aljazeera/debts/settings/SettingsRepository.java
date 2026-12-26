package com.aljazeera.debts.settings;

import com.aljazeera.debts.common.BaseRepository;
import org.springframework.data.jpa.repository.Query;

public interface SettingsRepository extends BaseRepository<Settings, Short> {

  /** The settings as they are now. The table always has its one row. */
  @Query("SELECT s FROM Settings s")
  Settings current();

  /** The same, and nobody else changes them until the transaction ends. */
  @Query(value = "SELECT * FROM settings FOR UPDATE", nativeQuery = true)
  Settings currentForUpdate();
}
