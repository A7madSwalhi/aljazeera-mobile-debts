package com.aljazeera.debts.invoices;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.invoices.InvoiceService.Saved;
import com.aljazeera.debts.invoices.InvoiceVoidService.Balance;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

  /**
   * @param replacement the right invoice, as in POST /api/invoices
   */
  record CorrectionRequest(String reason, InvoiceRequest replacement) {

    /** Only a broken client sends none, so the answer is MALFORMED_REQUEST. */
    CorrectionRequest {
      Objects.requireNonNull(replacement, "replacement");
    }
  }

  @PostMapping("/void")
  @Access(Permission.INVOICES_EDIT)
  Balance voidInvoice(
      @PathVariable Long id,
      @RequestBody VoidRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    return voids.voidInvoice(actor, id, request.reason());
  }

  /** 201 for a new replacement, and 200 when the same request had saved it before (NFR-08). */
  @PostMapping("/correct")
  @Access(Permission.INVOICES_EDIT)
  ResponseEntity<InvoiceSummary> correct(
      @PathVariable Long id,
      @RequestBody CorrectionRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    Saved saved = voids.correct(actor, id, request.reason(), request.replacement());
    return ResponseEntity.status(saved.isNew() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(InvoiceSummary.of(saved.invoice(), saved.firstPayment()));
  }
}
