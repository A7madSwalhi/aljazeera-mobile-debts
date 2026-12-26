package com.aljazeera.debts.payments;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.common.VoidReason;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.invoices.InvoiceBalanceRepository;
import com.aljazeera.debts.invoices.InvoiceRepository;
import com.aljazeera.debts.payments.PaymentDistribution.Open;
import com.aljazeera.debts.payments.PaymentDistribution.Part;
import com.aljazeera.debts.payments.PaymentRecorder.Share;
import com.aljazeera.debts.payments.PaymentService.Plan;
import com.aljazeera.debts.payments.PaymentService.Saved;
import com.aljazeera.debts.users.User;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Voiding and correcting a payment (UC-08). The row and its shares stay, and only its void columns
 * are written (BR-05). What was paid is computed without it from then on. The lock of the customer
 * comes first, then the request key, as in every sale and payment.
 */
@Service
class PaymentVoidService {

  private final PaymentRepository payments;
  private final PaymentAllocationRepository allocations;
  private final PaymentService service;
  private final CustomerRepository customers;
  private final InvoiceRepository invoices;
  private final InvoiceBalanceRepository balances;
  private final AuditService auditService;
  private final EntityManager entityManager;
  private final Clock clock;

  PaymentVoidService(
      PaymentRepository payments,
      PaymentAllocationRepository allocations,
      PaymentService service,
      CustomerRepository customers,
      InvoiceRepository invoices,
      InvoiceBalanceRepository balances,
      AuditService auditService,
      EntityManager entityManager,
      Clock clock) {
    this.payments = payments;
    this.allocations = allocations;
    this.service = service;
    this.customers = customers;
    this.invoices = invoices;
    this.balances = balances;
    this.auditService = auditService;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  /** Without a request key: the same request again finds a voided payment. */
  @Transactional
  PaymentReceipt voidPayment(CurrentUser actor, Long id, String typedReason) {
    String reason = TypedText.clean(typedReason);
    new FieldErrors().add("reason", VoidReason.check(reason)).throwIfAny();
    customers.findByIdForUpdate(findCustomerIdOf(id)).orElseThrow();
    Payment payment = findActive(id);
    markVoided(actor, payment, clock.instant(), reason);
    auditService.record(
        AuditActor.user(actor.id()),
        AuditAction.VOID,
        AuditEntityType.PAYMENT,
        id,
        AuditValues.of("status", "ACTIVE").with("amount", payment.getAmount()),
        AuditValues.of("status", "VOIDED").with("amount", null).with("reason", reason));
    return service.describe(payment, actor);
  }

  /** Voids the wrong payment and saves the right one in its place, or changes nothing (BR-10). */
  @Transactional
  Saved correct(CurrentUser actor, Long id, PaymentCorrectionRequest request) {
    String reason = TypedText.clean(request.reason());
    BigDecimal amount = checkTyped(request, reason);
    customers.findByIdForUpdate(findCustomerIdOf(id)).orElseThrow();
    invoices.lockRequestKey(request.requestKey().toString());
    Optional<Payment> earlier = service.findEarlier(request.requestKey());
    // Before the checks below: this correction itself has voided the wrong payment
    if (earlier.isPresent()) {
      return new Saved(sameOrRefuse(earlier.get(), actor, id, reason, amount), false);
    }
    Plan plan = plan(actor, findActive(id), amount);
    PaymentService.askAgainIfNeeded(request.acceptance(), service.describe(plan, actor));
    Payment wrong = plan.wrong();
    markVoided(actor, wrong, plan.now(), reason);
    Payment right = service.save(actor, request.requestKey(), wrong.getMethod(), plan);
    recordCorrection(actor, right, reason);
    return new Saved(service.describe(right, actor), true);
  }

  /** What {@link #correct} would do now, for the review. Without locks, and it saves nothing. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  PaymentPreview preview(CurrentUser actor, Long id, PaymentCorrectionRequest request) {
    String reason = TypedText.clean(request.reason());
    BigDecimal amount = checkTyped(request, reason);
    findCustomerIdOf(id);
    // Its answer was lost
    service
        .findEarlier(request.requestKey())
        .map(earlier -> sameOrRefuse(earlier, actor, id, reason, amount))
        .ifPresent(receipt -> {
          throw PaymentService.usedKey(
              "حُفظ هذا التصحيح سابقًا بالإيصال R-%d، ولن يتكرر.".formatted(receipt.receiptNo()));
        });
    return service.describe(plan(actor, findActive(id), amount), actor);
  }

  // ---- checks

  private static BigDecimal checkTyped(PaymentCorrectionRequest request, String reason) {
    new FieldErrors()
        .add("amount", PaymentRules.checkAmount(request.amount()))
        .add("reason", VoidReason.check(reason))
        .throwIfAny();
    return TypedAmount.parsePositive(request.amount()).orElseThrow();
  }

  /** The key alone is not enough: other content was never saved, and must not look saved. */
  private PaymentReceipt sameOrRefuse(
      Payment earlier, CurrentUser actor, Long wrongId, String reason, BigDecimal amount) {
    Payment wrong = earlier.getReplaces();
    if (wrong != null
        && wrong.getId().equals(wrongId)
        && reason.equals(wrong.getVoidReason())
        && earlier.getCreatedBy().getId().equals(actor.id())
        && earlier.getAmount().compareTo(amount) == 0) {
      return service.describe(earlier, actor);
    }
    throw PaymentService.usedKey(
        "حُفظت بهذا الطلب دفعة سابقًا بالإيصال R-%d وبمحتوى مختلف، ولم يُحفظ التصحيح."
            .formatted(earlier.getReceiptNo()));
  }

  /** Only the number, so that the payment itself is read after the lock. */
  private Long findCustomerIdOf(Long id) {
    return payments.findCustomerIdById(id).orElseThrow(PaymentService::notFound);
  }

  private Payment findActive(Long id) {
    Payment payment = payments.findById(id).orElseThrow();
    if (payment.getVoidedAt() != null) {
      throw new ApiException(
          HttpStatus.CONFLICT, "PAYMENT_ALREADY_VOIDED", "هذه الدفعة ملغاة سابقًا.");
    }
    return payment;
  }

  /**
   * The one calculation of the preview and the save, as if the wrong payment were voided already.
   * The right one keeps its day, and a day before today is for an ADMIN only (BR-17).
   */
  private Plan plan(CurrentUser actor, Payment wrong, BigDecimal amount) {
    Instant now = clock.instant();
    LocalDate paidAt = wrong.getPaidAt();
    if (paidAt.isBefore(LocalDate.ofInstant(now, clock.getZone()))
        && !actor.can(Permission.ADMIN)) {
      throw new ApiException(
          HttpStatus.FORBIDDEN,
          "ACCESS_DENIED",
          "تصحيح دفعة بتاريخ سابق لمن لديه صلاحية كاملة فقط.");
    }
    Set<Long> chosenIds = chosenFor(wrong);
    boolean isChosen = !chosenIds.isEmpty();
    List<Open> payable =
        openWithout(wrong).stream()
            .filter(invoice -> !isChosen || chosenIds.contains(invoice.id()))
            .toList();
    PaymentRules.checkRemainingAfterVoid(amount, PaymentDistribution.total(payable), isChosen)
        .ifPresent(PaymentService::refuseAmount);
    List<Part> parts = PaymentDistribution.oldestFirst(amount, payable);
    new FieldErrors()
        .add("amount", PaymentRules.checkReach(paidAt, parts.getLast().invoice()))
        .throwIfAny();
    return new Plan(wrong.getCustomer(), amount, now, paidAt, payable, parts, isChosen, wrong);
  }

  /**
   * The only invoices that the wrong payment was for: those that the user chose (BR-19), or the
   * invoice that it was the first payment of. Empty if it was for the oldest ones.
   */
  private Set<Long> chosenFor(Payment wrong) {
    return invoices
        .findByRequestKey(wrong.getRequestKey())
        .map(invoice -> Set.of(invoice.getId()))
        .orElseGet(() -> Set.copyOf(payments.findChosenInvoiceIds(wrong.getId())));
  }

  /** What the customer would owe on each invoice without the wrong payment. */
  private List<Open> openWithout(Payment wrong) {
    Map<Long, BigDecimal> shares =
        allocations.findByPaymentIdOrderById(wrong.getId()).stream()
            .collect(
                Collectors.toMap(
                    share -> share.getInvoice().getId(), PaymentAllocation::getAmount));
    return balances.findByCustomerId(wrong.getCustomer().getId()).stream()
        .map(Open::of)
        .map(invoice -> invoice.plus(shares.getOrDefault(invoice.id(), BigDecimal.ZERO)))
        .filter(invoice -> invoice.remaining().signum() > 0)
        .toList();
  }

  // ---- saving

  private void markVoided(CurrentUser actor, Payment payment, Instant now, String reason) {
    payment.markVoided(entityManager.getReference(User.class, actor.id()), now, reason);
    // The balance is a view, and Hibernate does not know that it reads this row
    entityManager.flush();
  }

  /** On the wrong payment. The replacement has its own log, as every new payment. */
  private void recordCorrection(CurrentUser actor, Payment right, String reason) {
    Payment wrong = right.getReplaces();
    auditService.record(
        AuditActor.user(actor.id()),
        AuditAction.CORRECT,
        AuditEntityType.PAYMENT,
        wrong.getId(),
        describe(wrong),
        describe(right)
            .with("replacementId", right.getId())
            .with("replacementNo", right.getReceiptNo())
            .with("reason", reason));
  }

  private AuditValues describe(Payment payment) {
    return PaymentRecorder.describe(
        payment,
        allocations.findByPaymentIdOrderById(payment.getId()).stream()
            .map(share -> new Share(share.getInvoice(), share.getAmount()))
            .toList());
  }
}
