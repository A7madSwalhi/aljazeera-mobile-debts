package com.aljazeera.debts.common;

import java.time.LocalDate;
import java.util.Optional;

/** Which days a list is about. The server decides what today is, so a saved link moves with it. */
public enum Period {
  ALL,
  TODAY,
  MONTH,
  YEAR,
  /** From one day to another. */
  BETWEEN;

  /** Both ends are in the period. */
  public record Days(LocalDate from, LocalDate to) {}

  /**
   * @param from as asked, for {@link #BETWEEN} only, and so is {@code to}
   * @param errors where a missing or wrong day is told
   * @return empty for all the days, and when there is an error
   */
  public Optional<Days> days(LocalDate from, LocalDate to, LocalDate today, FieldErrors errors) {
    return switch (this) {
      case ALL -> Optional.empty();
      case TODAY -> Optional.of(new Days(today, today));
      case MONTH -> Optional.of(new Days(today.withDayOfMonth(1), today));
      case YEAR -> Optional.of(new Days(today.withDayOfYear(1), today));
      case BETWEEN -> between(from, to, errors);
    };
  }

  private static Optional<Days> between(LocalDate from, LocalDate to, FieldErrors errors) {
    if (!isDay(from)) {
      errors.add("from", Optional.of("اختر تاريخ البداية"));
    }
    if (!isDay(to)) {
      errors.add("to", Optional.of("اختر تاريخ النهاية"));
    }
    if (from == null || to == null) {
      return Optional.empty();
    }
    if (from.isAfter(to)) {
      errors.add("from", Optional.of("اختر تاريخ بداية قبل تاريخ النهاية"));
      return Optional.empty();
    }
    return isDay(from) && isDay(to) ? Optional.of(new Days(from, to)) : Optional.empty();
  }

  /** ISO also has years such as +999999999, which PostgreSQL does not. */
  private static boolean isDay(LocalDate day) {
    return day != null && day.getYear() >= 1 && day.getYear() <= 9999;
  }
}
