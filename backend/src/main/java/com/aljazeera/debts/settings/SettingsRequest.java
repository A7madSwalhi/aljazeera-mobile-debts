package com.aljazeera.debts.settings;

import java.time.Instant;
import java.util.Objects;

/**
 * The shop settings as typed.
 *
 * @param shopPhone optional
 * @param shopAddress optional
 * @param lateDays as text, so that 1.5 is refused and not cut to 1
 * @param backupTime such as 23:00
 * @param backupKeep as text, like lateDays
 * @param updatedAt from the settings that the user saw, to notice a change made since
 */
record SettingsRequest(
    String shopName,
    String shopPhone,
    String shopAddress,
    String lateDays,
    String backupTime,
    String backupKeep,
    Instant updatedAt) {

  /** Only a broken client sends none, so the answer is MALFORMED_REQUEST and not a field. */
  SettingsRequest {
    Objects.requireNonNull(updatedAt, "updatedAt");
  }
}
