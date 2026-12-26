package com.aljazeera.debts.backup;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.common.ClockConfiguration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class BackupRetentionTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);

  @Test
  void thirtyDaysAndTheLastOfTwelveMonthsStay() {
    List<Backup> daily = new ArrayList<>();
    for (int i = 0; i < 500; i++) {
      daily.add(automatic(TODAY.minusDays(i).atTime(23, 0)));
    }

    List<LocalDate> kept = kept(daily, 30);

    // 26/12 back to 27/11, then the last day of each complete month: 11/2026 is among the days
    assertThat(kept).hasSize(30 + 11);
    assertThat(kept.subList(0, 30))
        .containsExactlyElementsOf(
            TODAY
                .minusDays(29)
                .datesUntil(TODAY.plusDays(1))
                .sorted(Comparator.reverseOrder())
                .toList());
    assertThat(kept.subList(30, 41))
        .startsWith(LocalDate.of(2026, 10, 31), LocalDate.of(2026, 9, 30))
        .contains(LocalDate.of(2026, 2, 28))
        .endsWith(LocalDate.of(2025, 12, 31));
  }

  /** What happens every night for years: deleting day by day ends with the same copies. */
  @Test
  void deletingEveryNightKeepsTheMonths() {
    List<Backup> copies = new ArrayList<>();
    for (LocalDate day = TODAY.minusYears(3); !day.isAfter(TODAY); day = day.plusDays(1)) {
      copies.addFirst(automatic(day.atTime(23, 0)));
      copies.removeAll(BackupRetention.unneeded(copies, 30));
    }
    assertThat(copies).hasSize(41);
    assertThat(day(copies.getLast())).isEqualTo(LocalDate.of(2025, 12, 31));
  }

  @Test
  void daysAndMonthsWithoutACopyAreNotCounted() {
    List<Backup> copies =
        List.of(
            automatic(LocalDateTime.of(2026, 12, 26, 9, 0)),
            automatic(LocalDateTime.of(2026, 6, 3, 23, 0)),
            automatic(LocalDateTime.of(2026, 6, 2, 23, 0)),
            automatic(LocalDateTime.of(2020, 1, 1, 23, 0)));
    assertThat(BackupRetention.unneeded(copies, 3)).isEmpty();
    // 2 June is neither one of the two days nor the last of its month
    assertThat(BackupRetention.unneeded(copies, 2)).containsExactly(copies.get(2));
  }

  /** One made in the morning for the evening before, and the one of the evening. */
  @Test
  void twoOfOneDayAreOneDay() {
    List<Backup> copies =
        List.of(
            automatic(TODAY.atTime(23, 0)),
            automatic(TODAY.atTime(8, 0)),
            automatic(TODAY.minusDays(1).atTime(23, 0)));
    assertThat(BackupRetention.unneeded(copies, 2)).isEmpty();
    assertThat(BackupRetention.unneeded(copies, 1)).containsExactly(copies.get(2));
  }

  /** The day changes at midnight in the shop, which is 21:00 UTC. */
  @Test
  void theDayIsTheOneOfTheShop() {
    Backup after = automatic(Instant.parse("2026-12-25T21:00:00Z"));
    Backup before = automatic(Instant.parse("2026-12-25T20:59:59Z"));
    assertThat(BackupRetention.unneeded(List.of(after, before), 1)).containsExactly(before);
  }

  @Test
  void aManualOneStaysAndTakesNoPlace() {
    List<Backup> copies =
        List.of(
            manual(TODAY.atTime(12, 0)),
            automatic(TODAY.minusDays(1).atTime(23, 0)),
            automatic(TODAY.minusDays(2).atTime(23, 0)),
            manual(TODAY.minusYears(5).atTime(12, 0)));
    assertThat(BackupRetention.unneeded(copies, 1)).containsExactly(copies.get(2));
  }

  private static List<LocalDate> kept(List<Backup> copies, int days) {
    List<Backup> unneeded = BackupRetention.unneeded(copies, days);
    return copies.stream()
        .filter(Predicate.not(unneeded::contains))
        .map(BackupRetentionTest::day)
        .toList();
  }

  private static LocalDate day(Backup copy) {
    return LocalDate.ofInstant(copy.getCreatedAt(), ClockConfiguration.ZONE);
  }

  private static Backup automatic(LocalDateTime time) {
    return automatic(time.atZone(ClockConfiguration.ZONE).toInstant());
  }

  private static Backup automatic(Instant time) {
    return new Backup("a.zip", BackupKind.AUTO, BackupStatus.DONE, 1L, null, null, time);
  }

  private static Backup manual(LocalDateTime time) {
    Instant at = time.atZone(ClockConfiguration.ZONE).toInstant();
    return new Backup("m.zip", BackupKind.MANUAL, BackupStatus.DONE, 1L, null, null, at);
  }
}
