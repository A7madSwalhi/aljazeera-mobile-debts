package com.aljazeera.debts.payments;

import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.ConfirmationRequiredException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.Warning;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.invoices.Invoice;
import com.aljazeera.debts.invoices.InvoiceBalanceRepository;
import com.aljazeera.debts.invoices.InvoiceRepository;
import com.aljazeera.debts.payments.PaymentDistribution.Open;
import com.aljazeera.debts.payments.PaymentDistribution.Part;
import com.aljazeera.debts.payments.PaymentReceipt.Reference;
import com.aljazeera.debts.payments.PaymentRecorder.Share;
import com.aljazeera.debts.users.User;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Receiving money from a customer (UC-06). It locks the customer, then the request key, in the
 * order of a sale. Whatever changes a balance locks the customer first, so what remains cannot
 * change between the check and the save. The customer may be a stopped one with an old debt.
 */
@Service
class PaymentService {

  /**
   * @param isNew false when an earlier request with the same key saved it
   */
  record Saved(PaymentReceipt receipt, boolean isNew) {}

  /**
   * What a request comes to at one moment.
   *
   * @param payable what the amount may go to
   * @param parts what it goes to
   * @param isChosen when it may not go to the other invoices of the customer
   * @param wrong the payment that it corrects, still active, or null
   */
  record Plan(
      Customer customer,
      BigDecimal amount,
      Instant now,
      LocalDate paidAt,
      List<Open> payable,
      List<Part> parts,
      boolean isChosen,
      Payment wrong) {}

  private final PaymentRepository payments;
  private final PaymentAllocationRepository allocations;
  private final PaymentRecorder recorder;
  private final CustomerRepository customers;
  private final InvoiceRepository invoices;
  private final InvoiceBalanceRepository balances;
  private final EntityManager entityManager;
  private final Clock clock;

  PaymentService(
      PaymentRepository payments,
      PaymentAllocationRepository allocations,
      PaymentRecorder recorder,
      CustomerRepository customers,
      InvoiceRepository invoices,
      InvoiceBalanceRepository balances,
      EntityManager entityManager,
      Clock clock) {
    this.payments = payments;
    this.allocations = allocations;
    this.recorder = recorder;
    this.customers = customers;
    this.invoices = invoices;
    this.balances = balances;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  @Transactional
  Saved create(CurrentUser actor, PaymentRequest request) {
    BigDecimal amount = checkTyped(actor, request);
    Optional<Customer> customer = customers.findByIdForUpdate(request.customerId());
    // A second request with this key waits here until the first one ends, and then finds it
    invoices.lockRequestKey(request.requestKey().toString());
    Optional<Payment> earlier = findEarlier(request.requestKey());
    // Before the checks below: this payment itself has changed what remains
    if (earlier.isPresent()) {
      return new Saved(sameOrRefuse(earlier.get(), actor, request, amount), false);
    }
    Plan plan = plan(actor, request, amount, customer);
    askAgainIfNeeded(request.acceptance(), describe(plan, actor));
    Payment payment = save(actor, request.requestKey(), request.method(), plan);
    return new Saved(describe(payment, actor), true);
  }

  /**
   * What {@link #create} would do now, for the review. Without locks, so it may be outdated by the
   * time of the save, which compares it again.
   */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  PaymentPreview preview(CurrentUser actor, PaymentRequest request) {
    BigDecimal amount = checkTyped(actor, request);
    // Its answer was lost. A review of it would count the payment twice
    findEarlier(request.requestKey())
        .map(earlier -> sameOrRefuse(earlier, actor, request, amount))
        .ifPresent(receipt -> {
          throw usedKey(
              "حُفظت هذه الدفعة سابقًا بالإيصال R-%d، ولن تتكرر.".formatted(receipt.receiptNo()));
        });
    return describe(plan(actor, request, amount, customers.findById(request.customerId())), actor);
  }

  /** All from one moment, or a payment saved meanwhile would change only the balance. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  PaymentReceipt read(CurrentUser user, Long id) {
    return payments
        .findById(id)
        .map(payment -> describe(payment, user))
        .orElseThrow(PaymentService::notFound);
  }

  static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "الدفعة غير موجودة.");
  }

  // ---- the same request again

  /**
   * An invoice and its first payment have one key, so the key of an invoice, with a payment or
   * without, is never the key of a payment from here.
   */
  Optional<Payment> findEarlier(UUID requestKey) {
    invoices
        .findByRequestKey(requestKey)
        .ifPresent(invoice -> {
          throw usedKey(
              "حُفظ بهذا الطلب %s %d سابقًا، ولم تُحفظ الدفعة."
                  .formatted(PaymentRules.nameOf(invoice.getType()), invoice.getInvoiceNo()));
        });
    return payments.findByRequestKey(requestKey);
  }

  /** The key alone is not enough: other content was never saved, and must not look saved. */
  private PaymentReceipt sameOrRefuse(
      Payment earlier, CurrentUser actor, PaymentRequest request, BigDecimal amount) {
    // Without a date it was the day of the first request, which may be over by now
    LocalDate paidAt =
        request.paidAt() == null
            ? LocalDate.ofInstant(earlier.getCreatedAt(), clock.getZone())
            : request.paidAt();
    if (earlier.getCreatedBy().getId().equals(actor.id())
        && earlier.getCustomer().getId().equals(request.customerId())
        && earlier.getAmount().compareTo(amount) == 0
        && earlier.getMethod() == request.method()
        && earlier.getPaidAt().equals(paidAt)
        // The replacement of a wrong payment was another request
        && earlier.getReplaces() == null
        && isChosenAs(earlier, request.invoiceIds())) {
      return describe(earlier, actor);
    }
    throw usedKey(
        "حُفظت هذه الدفعة سابقًا بالإيصال R-%d وبمحتوى مختلف، ولم يُحفظ التعديل."
            .formatted(earlier.getReceiptNo()));
  }

  private boolean isChosenAs(Payment earlier, List<Long> invoiceIds) {
    Set<Long> chosen = invoiceIds == null ? Set.of() : Set.copyOf(invoiceIds);
    return chosen.equals(Set.copyOf(payments.findChosenInvoiceIds(earlier.getId())));
  }

  static ApiException usedKey(String detail) {
    return new ApiException(HttpStatus.CONFLICT, "REQUEST_KEY_USED", detail);
  }

  // ---- checks

  /** What needs no database. */
  private static BigDecimal checkTyped(CurrentUser actor, PaymentRequest request) {
    // The refusals of a choice tell about the invoices, so they are only for whoever may see them
    if (request.invoiceIds() != null) {
      actor.require(Permission.INVOICES_VIEW);
    }
    new FieldErrors()
        .add(
            "customerId",
            request.customerId() == null ? Optional.of("اختر الزبون") : Optional.empty())
        .add("amount", PaymentRules.checkAmount(request.amount()))
        .add(
            "invoiceIds",
            Optional.ofNullable(request.invoiceIds()).flatMap(PaymentRules::checkChoice))
        .throwIfAny();
    return TypedAmount.parsePositive(request.amount()).orElseThrow();
  }

  /** The one calculation of the preview and the save, with every check that needs the database. */
  private Plan plan(
      CurrentUser actor, PaymentRequest request, BigDecimal amount, Optional<Customer> customer) {
    // One moment for both, or they could fall on two days around midnight
    Instant now = clock.instant();
    LocalDate today = LocalDate.ofInstant(now, clock.getZone());
    LocalDate paidAt = request.paidAt() == null ? today : request.paidAt();
    // BR-17
    if (paidAt.isBefore(today)) {
      actor.require(Permission.ADMIN);
    }
    new FieldErrors()
        .add(
            "customerId",
            customer.isEmpty()
                ? Optional.of("الزبون غير موجود. اختر زبونًا آخر")
                : Optional.empty())
        .add("paidAt", PaymentRules.checkDate(paidAt, today))
        .throwIfAny();
    List<Open> payable = findPayable(request);
    List<Part> parts = distribute(amount, paidAt, payable, request.invoiceIds() != null);
    return new Plan(
        customer.orElseThrow(),
        amount,
        now,
        paidAt,
        payable,
        parts,
        request.invoiceIds() != null,
        null);
  }

  /**
   * After the lock of the customer, so that what is saved is what the user accepted. The numbers
   * come first: the new ones show the similar payment too, and one more click confirms both.
   */
  static void askAgainIfNeeded(PaymentAcceptance accepted, PaymentPreview current) {
    if (!accepted.isReviewOf(current)) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "REVIEW_OUTDATED",
          "لم تُحفظ الدفعة، لأن الأرقام تغيّرت بعد المراجعة. راجع الأرقام الجديدة ثم احفظ.",
          Map.of(),
          Map.of("preview", current));
    }
    if (current.similarPayment() != null && !accepted.confirms(current.similarPayment())) {
      throw new ConfirmationRequiredException(
          Warning.SIMILAR_PAYMENT,
          "لم تُحفظ الدفعة، لأن دفعة بالمبلغ نفسه سُجلت لهذا الزبون قبل قليل. راجعها ثم أكّد.",
          Map.of("preview", current));
    }
  }

  /**
   * What the amount may go to: the chosen invoices, or all that the customer owes. For a save, only
   * after the lock of the customer. The view leaves out the voided invoices.
   */
  private List<Open> findPayable(PaymentRequest request) {
    List<Open> open =
        balances.findOpenByCustomerId(request.customerId()).stream().map(Open::of).toList();
    if (request.invoiceIds() == null) {
      return open;
    }
    Set<Long> openIds = open.stream().map(Open::id).collect(Collectors.toSet());
    new FieldErrors()
        .add(
            "invoiceIds",
            request.invoiceIds().stream()
                .filter(id -> !openIds.contains(id))
                .findFirst()
                .map(id -> whyNotOpen(id, request.customerId())))
        .throwIfAny();
    Set<Long> chosenIds = Set.copyOf(request.invoiceIds());
    return open.stream().filter(invoice -> chosenIds.contains(invoice.id())).toList();
  }

  /** Nothing is told about the invoice of another customer, not even that it exists. */
  private String whyNotOpen(Long invoiceId, Long customerId) {
    return invoices
        .findById(invoiceId)
        .filter(invoice -> Objects.equals(invoice.getCustomer().getId(), customerId))
        .map(PaymentRules::notOpen)
        .orElse("إحدى الفواتير المختارة ليست لهذا الزبون. راجع اختيارك");
  }

  /**
   * A day before one of the paid invoices is refused (BR-16), as in the design. To skip the invoice
   * instead would put the money where the user does not expect it.
   */
  private static List<Part> distribute(
      BigDecimal amount, LocalDate paidAt, List<Open> payable, boolean isChosen) {
    PaymentRules.checkRemaining(amount, PaymentDistribution.total(payable), isChosen)
        .ifPresent(PaymentService::refuseAmount);
    List<Part> parts = PaymentDistribution.oldestFirst(amount, payable);
    // The newest one, whose date is right for the others too
    new FieldErrors()
        .add("paidAt", PaymentRules.checkInvoiceDate(paidAt, parts.getLast().invoice()))
        .throwIfAny();
    return parts;
  }

  static void refuseAmount(String message) {
    throw new ApiException(
        HttpStatus.UNPROCESSABLE_CONTENT,
        "AMOUNT_EXCEEDS_BALANCE",
        message,
        Map.of("amount", message));
  }

  // ---- saving and reading

  /** Only after the lock of the customer, and once the user has accepted the plan. */
  Payment save(CurrentUser actor, UUID requestKey, PaymentMethod method, Plan plan) {
    return recorder.record(
        new Payment(
            requestKey,
            plan.customer(),
            plan.amount(),
            method,
            plan.paidAt(),
            null,
            entityManager.getReference(User.class, actor.id()),
            plan.now(),
            plan.wrong()),
        plan.parts().stream().map(this::toShare).toList(),
        plan.isChosen() ? plan.payable().stream().map(this::toInvoice).toList() : List.of());
  }

  private Share toShare(Part part) {
    return new Share(toInvoice(part.invoice()), part.amount());
  }

  private Invoice toInvoice(Open open) {
    return invoices.findById(open.id()).orElseThrow();
  }

  PaymentPreview describe(Plan plan, CurrentUser user) {
    Long customerId = plan.customer().getId();
    BigDecimal balance = balances.customerBalance(customerId);
    Payment wrong = plan.wrong();
    BigDecimal takenBack = wrong == null ? BigDecimal.ZERO : wrong.getAmount();
    return new PaymentPreview(
        plan.customer().getFullName(),
        plan.amount(),
        plan.paidAt(),
        balance,
        balance.add(takenBack).subtract(plan.amount()),
        user.can(Permission.INVOICES_VIEW)
            ? plan.parts().stream().map(PaymentService::describe).toList()
            : null,
        payments
            .findSimilar(
                customerId,
                plan.amount(),
                plan.now().minus(PaymentRules.SIMILAR_WITHIN),
                wrong == null ? null : wrong.getId())
            .map(similar -> describe(similar, plan.now()))
            .orElse(null));
  }

  private static PaymentPreview.Similar describe(Payment similar, Instant now) {
    long minutes = Duration.between(similar.getCreatedAt(), now).toMinutes();
    // The clock of the computer may have been set back
    return new PaymentPreview.Similar(similar.getReceiptNo(), Math.max(0, minutes));
  }

  private static PaymentReceipt.Allocation describe(Part part) {
    Open invoice = part.invoice();
    return new PaymentReceipt.Allocation(
        invoice.id(), invoice.invoiceNo(), invoice.type(), part.amount());
  }

  PaymentReceipt describe(Payment payment, CurrentUser user) {
    Long customerId = payment.getCustomer().getId();
    // Whoever takes or corrects a payment sees what remains, and so does whoever sees the customer
    boolean seesBalance =
        user.can(Permission.PAYMENTS_CREATE)
            || user.can(Permission.PAYMENTS_EDIT)
            || user.can(Permission.CUSTOMERS_VIEW);
    return new PaymentReceipt(
        payment.getId(),
        payment.getReceiptNo(),
        customerId,
        payment.getCustomer().getFullName(),
        payment.getAmount(),
        payment.getMethod(),
        payment.getPaidAt(),
        payment.getCreatedAt(),
        payment.getCreatedBy().getFullName(),
        seesBalance ? balances.customerBalance(customerId) : null,
        allocations.findByPaymentIdOrderById(payment.getId()).stream()
            .map(PaymentService::describe)
            .toList(),
        payment.getVoidedAt() == null
            ? null
            : new PaymentReceipt.Voided(
                payment.getVoidedAt(),
                payment.getVoidedBy().getFullName(),
                payment.getVoidReason(),
                payments.findByReplacesId(payment.getId()).map(Reference::to).orElse(null)),
        Optional.ofNullable(payment.getReplaces()).map(Reference::to).orElse(null));
  }

  private static PaymentReceipt.Allocation describe(PaymentAllocation allocation) {
    Invoice invoice = allocation.getInvoice();
    return new PaymentReceipt.Allocation(
        invoice.getId(), invoice.getInvoiceNo(), invoice.getType(), allocation.getAmount());
  }
}
