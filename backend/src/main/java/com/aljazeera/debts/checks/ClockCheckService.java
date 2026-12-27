package com.aljazeera.debts.checks;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Whether the clock of the shop computer may be wrong (#147), without the internet. The page also
 * compares it with the clock of its own device.
 */
@Service
class ClockCheckService {

  /** A computer that corrects its clock by itself may go back a little. */
  static final Duration TOLERANCE = Duration.ofMinutes(5);

  /**
   * @param now for the page, to compare
   * @param lastOperationAt null before the first one
   * @param behind now is clearly earlier than the last operation: the clock is late now, or it was
   *     early then
   */
  record ClockView(Instant now, Instant lastOperationAt, boolean behind) {}

  private final JdbcClient jdbc;
  private final Clock clock;

  ClockCheckService(JdbcClient jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  /**
   * Every operation writes its log in its own transaction (BR-12), with the time of the entry. The
   * date of an invoice or a payment may be in the past (BR-15), so it says nothing about the clock.
   */
  ClockView current() {
    Instant last =
        jdbc.sql("SELECT max(created_at) AS last FROM audit_logs")
            .query((row, _) -> {
              OffsetDateTime at = row.getObject("last", OffsetDateTime.class);
              return Optional.ofNullable(at).map(OffsetDateTime::toInstant);
            })
            .single()
            .orElse(null);
    Instant now = clock.instant();
    return new ClockView(now, last, last != null && now.plus(TOLERANCE).isBefore(last));
  }
}
