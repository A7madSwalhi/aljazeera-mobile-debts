package com.aljazeera.debts.payments;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.payments.PaymentService.Saved;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The payments of the customers (FR-06). A payment is voided, never edited or deleted (BR-05). */
@RestController
@RequestMapping("/api/payments")
class PaymentController {

  private final PaymentService payments;
  private final ReceiptPdfService pdfs;

  PaymentController(PaymentService payments, ReceiptPdfService pdfs) {
    this.payments = payments;
    this.pdfs = pdfs;
  }

  /** 201 for a new payment, and 200 when the same request had saved it before (NFR-08). */
  @PostMapping
  @Access(Permission.PAYMENTS_CREATE)
  ResponseEntity<PaymentReceipt> create(
      @RequestBody PaymentRequest request, @AuthenticationPrincipal CurrentUser actor) {
    Saved saved = payments.create(actor, request);
    return ResponseEntity.status(saved.isNew() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(saved.receipt());
  }

  /** What the same request would do now. It saves nothing. */
  @PostMapping("/preview")
  @Access(Permission.PAYMENTS_CREATE)
  PaymentPreview preview(
      @RequestBody PaymentRequest request, @AuthenticationPrincipal CurrentUser actor) {
    return payments.preview(actor, request);
  }

  @GetMapping("/{id}")
  @Access(Permission.PAYMENTS_VIEW)
  PaymentReceipt read(@PathVariable Long id, @AuthenticationPrincipal CurrentUser user) {
    return payments.read(user, id);
  }

  /** To print for the customer. A voided payment has none. */
  @GetMapping("/{id}/pdf")
  @Access(Permission.PAYMENTS_VIEW)
  ResponseEntity<byte[]> pdf(@PathVariable Long id, @AuthenticationPrincipal CurrentUser reader) {
    return pdfs.print(id, reader).toResponse();
  }
}
