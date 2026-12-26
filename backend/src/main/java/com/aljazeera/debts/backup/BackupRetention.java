package com.aljazeera.debts.backup;

import com.aljazeera.debts.common.ClockConfiguration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which copies are no longer needed. Kept are the automatic copies of the last days that have one,
 * and the last automatic copy of each of the last months. Days and months without a copy are not
 * counted, so a computer that was off for weeks loses nothing. A manual copy is never deleted.
 */
final class BackupRetention {

  /** Complete months. The current one is among the days. */
  static final int MONTHS = 12;

  private BackupRetention() {}

  /**
   * @param copies whose files are there and complete, the newest first
   * @param days from the settings
   */
  static List<Backup> unneeded(List<Backup> copies, int days) {
    Set<LocalDate> seenDays = new HashSet<>();
    Set<YearMonth> seenMonths = new HashSet<>();
    return copies.stream()
        .filter(copy -> copy.getKind() == BackupKind.AUTO)
        .filter(copy -> {
          LocalDate day = LocalDate.ofInstant(copy.getCreatedAt(), ClockConfiguration.ZONE);
          seenDays.add(day);
          boolean lastOfMonth = seenMonths.add(YearMonth.from(day));
          boolean daily = seenDays.size() <= days;
          boolean monthly = lastOfMonth && seenMonths.size() <= MONTHS + 1;
          return !daily && !monthly;
        })
        .toList();
  }
}
