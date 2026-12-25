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

  @Test
  void todayStartsAtMidnightInAmman() {
    assertThat(todayAt("2026-12-24T20:59:59Z")).isEqualTo("2026-12-24");
    assertThat(todayAt("2026-12-24T21:00:00Z")).isEqualTo("2026-12-25");
  }

  private static LocalDate todayAt(String instant) {
    return LocalDate.now(Clock.fixed(Instant.parse(instant), ClockConfiguration.ZONE));
  }
}
