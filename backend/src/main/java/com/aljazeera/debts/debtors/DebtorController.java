package com.aljazeera.debts.debtors;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The home page. A reader who may not see payments gets it without their days and sums. */
@RestController
class DebtorController {

  private final DebtorSearch debtors;

  DebtorController(DebtorSearch debtors) {
    this.debtors = debtors;
  }

  @GetMapping("/api/debtors")
  @Access(Permission.CUSTOMERS_VIEW)
  DebtorsPage search(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "false") boolean late,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    return debtors.search(
        q, late, PageView.request(page, size), reader.can(Permission.PAYMENTS_VIEW));
  }
}
