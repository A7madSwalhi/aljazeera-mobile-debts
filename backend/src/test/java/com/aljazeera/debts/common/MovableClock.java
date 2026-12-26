package com.aljazeera.debts.common;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** Stands still until a test moves it. */
public final class MovableClock extends Clock {

  public volatile Instant now;

  public MovableClock(Instant now) {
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
