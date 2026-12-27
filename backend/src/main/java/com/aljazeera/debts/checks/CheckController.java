package com.aljazeera.debts.checks;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.checks.BookCheckService.Result;
import com.aljazeera.debts.checks.ClockCheckService.ClockView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** For the warning on every page of an ADMIN: the daily check of the amounts, and the clock. */
@RestController
@RequestMapping("/api/checks")
class CheckController {

  private final BookCheckService books;
  private final ClockCheckService clock;

  CheckController(BookCheckService books, ClockCheckService clock) {
    this.books = books;
    this.clock = clock;
  }

  @GetMapping
  @Access(Permission.ADMIN)
  ChecksView read() {
    Result result = books.current();
    // Last, because the page compares its time with the moment of the answer
    return new ChecksView(result, clock.current());
  }

  record ChecksView(Result books, ClockView clock) {}
}
