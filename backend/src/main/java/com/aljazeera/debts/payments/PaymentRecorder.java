package com.aljazeera.debts.payments;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.invoices.Invoice;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only way to save a payment, whether it came with an invoice or later. The caller has locked
 * the customer and the request key, and has checked the amounts against what remains (BR-04).
 */
@Service
public class PaymentRecorder {

  /** What goes to one invoice from the payment. */
  public record Share(Invoice invoice, BigDecimal amount) {}

  private final PaymentRepository payments;
  private final PaymentAllocationRepository allocations;
  private final AuditService auditService;

  PaymentRecorder(
      PaymentRepository payments,
      PaymentAllocationRepository allocations,
      AuditService auditService) {
    this.payments = payments;
    this.allocations = allocations;
    this.auditService = auditService;
  }

  /** For a payment whose invoices nobody chose. */
  @Transactional(propagation = Propagation.MANDATORY)
  public Payment record(Payment payment, List<Share> shares) {
    return record(payment, shares, List.of());
  }

  /**
   * Saves the payment, its shares and its log in the transaction of the caller, so that a failure
   * here undoes the work of the caller too.
   *
   * @param chosen the invoices that the user chose (BR-19), or empty. Kept in the log, because the
   *     shares do not show a chosen invoice that the amount did not reach
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public Payment record(Payment payment, List<Share> shares, List<Invoice> chosen) {
    checkShares(payment, shares);
    Payment saved = payments.save(payment);
    shares.forEach(
        share -> allocations.save(new PaymentAllocation(saved, share.invoice(), share.amount())));
    auditService.record(
        AuditActor.user(saved.getCreatedBy().getId()),
        AuditAction.CREATE,
        AuditEntityType.PAYMENT,
        saved.getId(),
        AuditValues.none(),
        describe(saved, shares, chosen));
    return saved;
  }

  /** BR-03. The columns cannot check it, and a mistake here would lose money silently. */
  private static void checkShares(Payment payment, List<Share> shares) {
    BigDecimal sum = shares.stream().map(Share::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    if (sum.compareTo(payment.getAmount()) != 0) {
      throw new IllegalArgumentException("The shares are not the amount of the payment");
    }
    Long customerId = payment.getCustomer().getId();
    if (shares.stream()
        .anyMatch(share -> !share.invoice().getCustomer().getId().equals(customerId))) {
      throw new IllegalArgumentException("An invoice of another customer");
    }
  }

  private static AuditValues describe(Payment payment, List<Share> shares, List<Invoice> chosen) {
    AuditValues values = describe(payment, shares).with("receiptNo", payment.getReceiptNo());
    Payment wrong = payment.getReplaces();
    if (wrong != null) {
      values = values.with("replacesId", wrong.getId()).with("replacesNo", wrong.getReceiptNo());
    }
    return chosen.isEmpty()
        ? values
        : values.with("chosenInvoices", chosen.stream().map(PaymentRecorder::describe).toList());
  }

  /** Both sides of a correction, for the log. */
  static AuditValues describe(Payment payment, List<Share> shares) {
    return AuditValues.of("customerId", payment.getCustomer().getId())
        .with("customerName", payment.getCustomer().getFullName())
        .with("amount", payment.getAmount())
        .with("method", payment.getMethod())
        .with("paidAt", payment.getPaidAt())
        .with("allocations", shares.stream().map(PaymentRecorder::describe).toList());
  }

  private static AuditValues describe(Share share) {
    return describe(share.invoice()).with("amount", share.amount());
  }

  private static AuditValues describe(Invoice invoice) {
    return AuditValues.of("invoiceId", invoice.getId()).with("invoiceNo", invoice.getInvoiceNo());
  }
}
