package com.aljazeera.debts.customers;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import org.springframework.http.HttpStatus;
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

  CustomerController(CustomerService customers) {
    this.customers = customers;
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

  /** The answer has the number, to choose the new customer in the invoice that added it. */
  @PostMapping
  @Access(Permission.CUSTOMERS_CREATE)
  @ResponseStatus(HttpStatus.CREATED)
  Created create(@RequestBody CustomerRequest request, @AuthenticationPrincipal CurrentUser actor) {
    return new Created(customers.create(actor.id(), request));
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
