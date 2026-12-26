package com.aljazeera.debts.invoices;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.invoices.InvoiceVoidService.Balance;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What editing means for an invoice (BR-14). */
@RestController
@RequestMapping("/api/invoices/{id}")
class InvoiceVoidController {

  /**
   * @param reason required
   */
  record VoidRequest(String reason) {}

  private final InvoiceVoidService voids;

  InvoiceVoidController(InvoiceVoidService voids) {
    this.voids = voids;
  }

  @PostMapping("/void")
  @Access(Permission.INVOICES_EDIT)
  Balance voidInvoice(
      @PathVariable Long id,
      @RequestBody VoidRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    return voids.voidInvoice(actor, id, request.reason());
  }
}
