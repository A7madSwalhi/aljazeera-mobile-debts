package com.aljazeera.debts.invoices;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.payments.Payment;
import com.aljazeera.debts.payments.PaymentRepository;
import com.aljazeera.debts.users.User;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Old debts from the paper notebook (UC-05). Each one is an invoice without items, so it counts in
 * the balance and is paid like the others, but not in the number of invoices (BR-25). The locks are
 * those of {@link InvoiceService}, in the same order: the customer, then the request key.
 */
@Service
public class OpeningBalanceService {

  /**
   * @param isNew false when an earlier request with the same key saved it
   */
  record Saved(Invoice debt, boolean isNew) {}

  private final InvoiceRepository invoices;
  private final CustomerRepository customers;
  private final PaymentRepository payments;
  private final AuditService auditService;
  private final EntityManager entityManager;
  private final Clock clock;

  OpeningBalanceService(
      InvoiceRepository invoices,
      CustomerRepository customers,
      PaymentRepository payments,
      AuditService auditService,
      EntityManager entityManager,
      Clock clock) {
    this.invoices = invoices;
    this.customers = customers;
    this.payments = payments;
    this.auditService = auditService;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  /** For a customer who is saved already. */
  @Transactional
  Saved add(Long actorId, Long customerId, OpeningBalanceRequest request) {
    FieldErrors errors = new FieldErrors();
    check(request, "", errors);
    errors.throwIfAny();
    Customer customer =
        customers
            .findByIdForUpdate(customerId)
            .orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "CUSTOMER_NOT_FOUND", "الزبون غير موجود"));
    // Before the check below: the customer may have been stopped since the first request
    Optional<Invoice> earlier = findEarlier(actorId, request);
    if (earlier.isPresent()) {
      if (!earlier.get().getCustomer().getId().equals(customerId)) {
        throw usedKey(earlier.get());
      }
      return new Saved(earlier.get(), false);
    }
    // Only after the lock: the customer may be stopped, or the day may end, while this waits
    if (!customer.isActive()) {
      new FieldErrors()
          .add(
              "date", OpeningBalanceRules.checkDateOfInactive(request.date(), LocalDate.now(clock)))
          .throwIfAny();
    }
    return new Saved(save(actorId, customer, request), true);
  }

  /**
   * Adds the error of every wrong field.
   *
   * @param prefix comes before the names of the fields, for a debt inside another request
   */
  public void check(OpeningBalanceRequest request, String prefix, FieldErrors errors) {
    errors
        .add(prefix + "amount", OpeningBalanceRules.checkAmount(request.amount()))
        .add(prefix + "date", OpeningBalanceRules.checkDate(request.date(), LocalDate.now(clock)))
        .add(prefix + "notes", OpeningBalanceRules.checkNotes(TypedText.clean(request.notes())));
  }

  /**
   * What an earlier request with this key saved. Refused if it was another debt or a payment. A
   * second request with the key waits here until the first one ends. The caller compares the
   * customer.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<Invoice> findEarlier(Long actorId, OpeningBalanceRequest request) {
    invoices.lockRequestKey(request.requestKey().toString());
    Optional<Invoice> earlier = invoices.findByRequestKey(request.requestKey());
    if (earlier.isEmpty()) {
      payments
          .findByRequestKey(request.requestKey())
          .ifPresent(OpeningBalanceService::refuseKeyOfPayment);
    }
    earlier
        .filter(invoice -> !isSavedAs(invoice, actorId, request))
        .ifPresent(invoice -> {
          throw usedKey(invoice);
        });
    return earlier;
  }

  /** Saves a checked debt whose key is new. Nobody else may be changing the customer. */
  @Transactional(propagation = Propagation.MANDATORY)
  public Invoice save(Long actorId, Customer customer, OpeningBalanceRequest request) {
    Invoice debt =
        invoices.save(
            new Invoice(
                request.requestKey(),
                customer,
                InvoiceType.OPENING_BALANCE,
                request.date(),
                null,
                amount(request),
                notes(request),
                entityManager.getReference(User.class, actorId),
                clock.instant(),
                null));
    auditService.record(
        AuditActor.user(actorId),
        AuditAction.CREATE,
        AuditEntityType.INVOICE,
        debt.getId(),
        AuditValues.none(),
        describe(debt));
    return debt;
  }

  /** Or that payment would look like the first payment of this debt. */
  private static void refuseKeyOfPayment(Payment payment) {
    throw new ApiException(
        HttpStatus.CONFLICT,
        "REQUEST_KEY_USED",
        "حُفظت بهذا الطلب دفعة سابقًا بالإيصال R-%d، ولم يُحفظ الدين القديم."
            .formatted(payment.getReceiptNo()));
  }

  /** The answer to a key that saved something else before: this request was never saved. */
  public static ApiException usedKey(Invoice earlier) {
    return new ApiException(
        HttpStatus.CONFLICT,
        "REQUEST_KEY_USED",
        "حُفظت هذه العملية سابقًا للزبون %s بقيمة %s د.أ وبمحتوى مختلف، ولم يُحفظ التعديل."
            .formatted(
                earlier.getCustomer().getFullName(),
                earlier.getTotalAmount().setScale(3, RoundingMode.UNNECESSARY).toPlainString()));
  }

  private static boolean isSavedAs(Invoice saved, Long actorId, OpeningBalanceRequest request) {
    return saved.getType() == InvoiceType.OPENING_BALANCE
        && saved.getCreatedBy().getId().equals(actorId)
        && saved.getInvoiceDate().equals(request.date())
        && saved.getTotalAmount().compareTo(amount(request)) == 0
        && Objects.equals(saved.getNotes(), notes(request));
  }

  private static BigDecimal amount(OpeningBalanceRequest request) {
    return TypedAmount.parsePositive(request.amount()).orElseThrow();
  }

  /** Null if empty. */
  private static String notes(OpeningBalanceRequest request) {
    String clean = TypedText.clean(request.notes());
    return clean.isEmpty() ? null : clean;
  }

  private static AuditValues describe(Invoice debt) {
    return AuditValues.of("invoiceNo", debt.getInvoiceNo())
        .with("type", debt.getType())
        .with("customerId", debt.getCustomer().getId())
        .with("customerName", debt.getCustomer().getFullName())
        .with("invoiceDate", debt.getInvoiceDate())
        .with("totalAmount", debt.getTotalAmount())
        .with("notes", debt.getNotes());
  }
}
