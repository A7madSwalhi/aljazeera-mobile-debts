package com.aljazeera.debts.auth;

import com.aljazeera.debts.common.ClockConfiguration;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** Stands still until a test moves it. */
final class MovableClock extends Clock {

  volatile Instant now;

  MovableClock(Instant now) {
    this.now = now;
  }

  @Override
  public ZoneId getZone() {
    return ClockConfiguration.ZONE;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return Clock.fixed(now, zone);
  }

  @Override
  public Instant instant() {
    return now;
  }
}
