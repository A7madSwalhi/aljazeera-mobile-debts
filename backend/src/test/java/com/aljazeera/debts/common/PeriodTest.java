package com.aljazeera.debts.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.aljazeera.debts.common.Period.Days;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PeriodTest {

  @ParameterizedTest
  @CsvSource({
    "TODAY, 2026-12-25, 2026-12-25",
    "MONTH, 2026-12-25, 2026-12-01",
    "MONTH, 2026-12-01, 2026-12-01",
    "YEAR, 2026-12-25, 2026-01-01",
    "YEAR, 2027-01-01, 2027-01-01"
  })
  void endsToday(Period period, LocalDate today, LocalDate first) {
    // The days asked for belong to BETWEEN
    assertThat(period.days(LocalDate.MIN, LocalDate.MAX, today, new FieldErrors()))
        .contains(new Days(first, today));
  }

  @Test
  void allHasNoDays() {
    FieldErrors errors = new FieldErrors();
    assertThat(Period.ALL.days(null, null, LocalDate.EPOCH, errors)).isEmpty();
    assertThatCode(errors::throwIfAny).doesNotThrowAnyException();
  }
}
