package com.aljazeera.debts.customers;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Finds the customer of a new payment, for whoever may take one (UC-06). What remains is only in
 * the answer about one customer, because the payment itself cannot be typed without it.
 */
@RestController
class PayingCustomerController {

  private final CustomerService customers;

  PayingCustomerController(CustomerService customers) {
    this.customers = customers;
  }

  @GetMapping("/api/payments/customers")
  @Access(Permission.PAYMENTS_CREATE)
  PageView<CustomerChoice> search(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return customers.searchOwing(q, page, size);
  }

  @GetMapping("/api/payments/customers/{id}")
  @Access(Permission.PAYMENTS_CREATE)
  PayingCustomer read(@PathVariable Long id, @AuthenticationPrincipal CurrentUser user) {
    return customers.findPaying(id, user.can(Permission.INVOICES_VIEW));
  }
}
