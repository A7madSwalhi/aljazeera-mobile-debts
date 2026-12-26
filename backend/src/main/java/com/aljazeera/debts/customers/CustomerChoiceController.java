package com.aljazeera.debts.customers;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Finds the customer of a new invoice, for whoever may create one (UC-04). */
@RestController
class CustomerChoiceController {

  private final CustomerService customers;

  CustomerChoiceController(CustomerService customers) {
    this.customers = customers;
  }

  @GetMapping("/api/invoices/customers")
  @Access(Permission.INVOICES_CREATE)
  PageView<CustomerChoice> search(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return customers.searchChoices(q, page, size);
  }
}
