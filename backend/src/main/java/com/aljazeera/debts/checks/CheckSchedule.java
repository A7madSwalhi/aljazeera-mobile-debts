package com.aljazeera.debts.checks;

import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Looks every minute whether the daily check is due, like the daily backup. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty("app.check-schedule")
class CheckSchedule {

  private final BookCheckService books;

  CheckSchedule(BookCheckService books) {
    this.books = books;
  }

  /** A failure is kept in the result, where the ADMIN sees it. */
  @Scheduled(initialDelay = 40, fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
  void look() {
    books.current();
  }
}
