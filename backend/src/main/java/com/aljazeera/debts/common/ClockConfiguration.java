package com.aljazeera.debts.common;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The only source of time. Inject the {@link Clock}: {@code LocalDate.now(clock)} is today in Amman
 * whatever the zone of the server, and a test can replace the bean with a fixed clock.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfiguration {

  public static final ZoneId ZONE = ZoneId.of("Asia/Amman");

  @Bean
  Clock clock() {
    return exactAsTheDatabase(Clock.system(ZONE));
  }

  /**
   * PostgreSQL keeps microseconds. With more than that, the answer to a save would have another
   * moment than the same thing read again.
   */
  public static Clock exactAsTheDatabase(Clock clock) {
    return Clock.tick(clock, Duration.of(1, ChronoUnit.MICROS));
  }
}
