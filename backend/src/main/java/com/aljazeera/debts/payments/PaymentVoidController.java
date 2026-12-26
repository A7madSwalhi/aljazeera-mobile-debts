package com.aljazeera.debts.payments;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.payments.PaymentService.Saved;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What editing means for a payment (BR-14). */
@RestController
@RequestMapping("/api/payments/{id}")
class PaymentVoidController {

  /**
   * @param reason required
   */
  record VoidRequest(String reason) {}

  private final PaymentVoidService voids;

  PaymentVoidController(PaymentVoidService voids) {
    this.voids = voids;
  }

  /** The voided payment, with what the customer owes after it. */
  @PostMapping("/void")
  @Access(Permission.PAYMENTS_EDIT)
  PaymentReceipt voidPayment(
      @PathVariable Long id,
      @RequestBody VoidRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    return voids.voidPayment(actor, id, request.reason());
  }

  /** 201 for a new replacement, and 200 when the same request had saved it before (NFR-08). */
  @PostMapping("/correct")
  @Access(Permission.PAYMENTS_EDIT)
  ResponseEntity<PaymentReceipt> correct(
      @PathVariable Long id,
      @RequestBody PaymentCorrectionRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    Saved saved = voids.correct(actor, id, request);
    return ResponseEntity.status(saved.isNew() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(saved.receipt());
  }

  /** What the same request would do now. It saves nothing. */
  @PostMapping("/correct/preview")
  @Access(Permission.PAYMENTS_EDIT)
  PaymentPreview preview(
      @PathVariable Long id,
      @RequestBody PaymentCorrectionRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    return voids.preview(actor, id, request);
  }
}
