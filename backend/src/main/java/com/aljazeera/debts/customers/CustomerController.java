package com.aljazeera.debts.customers;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.customers.CustomerAccountService.Pages;
import com.aljazeera.debts.customers.CustomerService.Saved;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The customers of the shop (FR-02). A customer is deactivated, never deleted. */
@RestController
@RequestMapping("/api/customers")
class CustomerController {

  private final CustomerService customers;
  private final CustomerAccountService accounts;

  CustomerController(CustomerService customers, CustomerAccountService accounts) {
    this.customers = customers;
    this.accounts = accounts;
  }

  @GetMapping
  @Access(Permission.CUSTOMERS_VIEW)
  PageView<CustomerView> search(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(required = false) Boolean active,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return customers.search(q, active, page, size);
  }

  /**
   * The account and its statement in one answer, so that they always agree. Without what the user
   * may not see: the invoices, the payments, and the statement unless both are open.
   *
   * @param statementPage the last page if it is missing
   */
  @GetMapping("/{id}")
  @Access(Permission.CUSTOMERS_VIEW)
  CustomerAccount read(
      @PathVariable Long id,
      @RequestParam(defaultValue = "0") int invoicesPage,
      @RequestParam(defaultValue = "0") int paymentsPage,
      @RequestParam(required = false) Integer statementPage,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser user) {
    return accounts.read(id, user, new Pages(invoicesPage, paymentsPage, statementPage, size));
  }

  /**
   * The answer has the number, to choose the new customer in the invoice that added it. An old debt
   * is only for an ADMIN (BR-17). It brings a request key, and the same request again answers 200.
   */
  @PostMapping
  @Access(Permission.CUSTOMERS_CREATE)
  ResponseEntity<Created> create(
      @RequestBody CustomerRequest request, @AuthenticationPrincipal CurrentUser actor) {
    if (request.openingBalance() != null) {
      actor.require(Permission.ADMIN);
    }
    Saved saved = customers.create(actor.id(), request);
    return ResponseEntity.status(saved.isNew() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(new Created(saved.id()));
  }

  @PutMapping("/{id}")
  @Access(Permission.CUSTOMERS_EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void update(
      @PathVariable Long id,
      @RequestBody CustomerRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    customers.update(actor.id(), id, request);
  }

  @PostMapping("/{id}/status")
  @Access(Permission.CUSTOMERS_EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeStatus(
      @PathVariable Long id,
      @RequestBody StatusRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    customers.changeStatus(actor.id(), id, request.active());
  }

  record Created(Long id) {}

  record StatusRequest(boolean active) {}
}
