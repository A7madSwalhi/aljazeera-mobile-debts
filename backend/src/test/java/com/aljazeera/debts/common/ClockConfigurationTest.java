package com.aljazeera.debts.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class ClockConfigurationTest {

  @Test
  void theClockRunsInAmman() {
    Clock clock = new ClockConfiguration().clock();

    assertThat(clock.getZone()).isEqualTo(ZoneId.of("Asia/Amman"));
  }

  /** Many times, because one moment may have no nanoseconds by chance. */
  @Test
  void theClockIsNotMoreExactThanTheDatabase() {
    Clock clock = new ClockConfiguration().clock();

    for (int i = 0; i < 1000; i++) {
      assertThat(clock.instant().getNano() % 1000).isZero();
    }
  }

  @Test
  void nanosecondsAreLeftOut() {
    Instant moment = Instant.parse("2026-12-26T15:30:59.617447895Z");
    Clock clock =
        ClockConfiguration.exactAsTheDatabase(Clock.fixed(moment, ClockConfiguration.ZONE));

    assertThat(clock.instant()).isEqualTo("2026-12-26T15:30:59.617447Z");
    assertThat(clock.getZone()).isEqualTo(ClockConfiguration.ZONE);
  }

  @Test
  void todayStartsAtMidnightInAmman() {
    assertThat(todayAt("2026-12-24T20:59:59Z")).isEqualTo("2026-12-24");
    assertThat(todayAt("2026-12-24T21:00:00Z")).isEqualTo("2026-12-25");
  }

  private static LocalDate todayAt(String instant) {
    return LocalDate.now(Clock.fixed(Instant.parse(instant), ClockConfiguration.ZONE));
  }
}
