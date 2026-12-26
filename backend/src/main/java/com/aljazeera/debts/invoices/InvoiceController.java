package com.aljazeera.debts.invoices;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.invoices.InvoiceService.Saved;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The sales on credit (FR-04). An invoice is voided, never edited or deleted (BR-05). */
@RestController
@RequestMapping("/api/invoices")
class InvoiceController {

  private final InvoiceService invoices;
  private final InvoiceDetailsService details;

  InvoiceController(InvoiceService invoices, InvoiceDetailsService details) {
    this.invoices = invoices;
    this.details = details;
  }

  /** Without what the user may not see: the payments, and the categories of the products. */
  @GetMapping("/{id}")
  @Access(Permission.INVOICES_VIEW)
  InvoiceDetails read(@PathVariable Long id, @AuthenticationPrincipal CurrentUser user) {
    return details.read(id, user);
  }

  /** 201 for a new invoice, and 200 when the same request had saved it before (NFR-08). */
  @PostMapping
  @Access(Permission.INVOICES_CREATE)
  ResponseEntity<InvoiceSummary> create(
      @RequestBody InvoiceRequest request, @AuthenticationPrincipal CurrentUser actor) {
    if (request.firstPayment() != null) {
      actor.require(Permission.PAYMENTS_CREATE);
    }
    Saved saved = invoices.create(actor.id(), request);
    return ResponseEntity.status(saved.isNew() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(InvoiceSummary.of(saved.invoice(), saved.firstPayment()));
  }
}
