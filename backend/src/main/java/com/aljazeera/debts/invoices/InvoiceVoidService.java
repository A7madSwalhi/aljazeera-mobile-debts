package com.aljazeera.debts.invoices;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.common.VoidReason;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.invoices.InvoiceService.Correction;
import com.aljazeera.debts.invoices.InvoiceService.Saved;
import com.aljazeera.debts.users.User;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Voiding and correcting an invoice (UC-09). The row stays, and only its void columns are written
 * (BR-05). The lock of the customer comes first, as in every sale and payment, so what is checked
 * after it is still true at the end.
 */
@Service
class InvoiceVoidService {

  /**
   * @param customerBalance what the customer owes now. Null if the user may not see customers
   */
  record Balance(BigDecimal customerBalance) {}

  private final InvoiceRepository invoices;
  private final InvoiceItemRepository items;
  private final InvoiceBalanceRepository balances;
  private final InvoiceDetailsService details;
  private final InvoiceService sales;
  private final CustomerRepository customers;
  private final AuditService auditService;
  private final EntityManager entityManager;
  private final Clock clock;

  InvoiceVoidService(
      InvoiceRepository invoices,
      InvoiceItemRepository items,
      InvoiceBalanceRepository balances,
      InvoiceDetailsService details,
      InvoiceService sales,
      CustomerRepository customers,
      AuditService auditService,
      EntityManager entityManager,
      Clock clock) {
    this.invoices = invoices;
    this.items = items;
    this.balances = balances;
    this.details = details;
    this.sales = sales;
    this.customers = customers;
    this.auditService = auditService;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  @Transactional
  Balance voidInvoice(CurrentUser actor, Long id, String typedReason) {
    String reason = TypedText.clean(typedReason);
    new FieldErrors().add("reason", VoidReason.check(reason)).throwIfAny();
    Long customerId = findCustomerIdOf(id);
    customers.findByIdForUpdate(customerId).orElseThrow();
    Invoice invoice = findVoidable(actor, id, "إلغاء");
    if (invoice.getType() == InvoiceType.OPENING_BALANCE) {
      actor.require(Permission.ADMIN);
    }
    markVoided(actor, invoice, clock.instant(), reason);
    auditService.record(
        AuditActor.user(actor.id()),
        AuditAction.VOID,
        AuditEntityType.INVOICE,
        id,
        // Without a payment all of it remains
        AuditValues.of("status", InvoiceStatus.UNPAID).with("remaining", invoice.getTotalAmount()),
        AuditValues.of("status", InvoiceStatus.VOIDED)
            .with("remaining", null)
            .with("reason", reason));
    // The balance is a view, and Hibernate does not know that it reads this row
    entityManager.flush();
    return new Balance(
        actor.can(Permission.CUSTOMERS_VIEW) ? balances.customerBalance(customerId) : null);
  }

  /**
   * Voids the wrong invoice and saves the right one in its place, or changes nothing (BR-10).
   *
   * @param replacement for the same customer
   */
  @Transactional
  Saved correct(CurrentUser actor, Long id, String typedReason, InvoiceRequest replacement) {
    String reason = TypedText.clean(typedReason);
    Long customerId = findCustomerIdOf(id);
    new FieldErrors()
        .add("reason", VoidReason.check(reason))
        .add("customerId", checkSameCustomer(replacement, customerId))
        .add("firstPayment.amount", checkNoPayment(replacement))
        .throwIfAny();
    Saved saved =
        sales.replace(
            actor.id(),
            replacement,
            new Correction(id, reason, now -> voidWrong(actor, id, reason, now)));
    if (saved.isNew()) {
      recordCorrection(actor, saved.invoice(), reason);
    }
    return saved;
  }

  /** It also keeps the lock of a second customer out of the transaction. */
  private static Optional<String> checkSameCustomer(InvoiceRequest replacement, Long customerId) {
    // Without any customer the sale itself refuses it
    return replacement.customerId() == null || replacement.customerId().equals(customerId)
        ? Optional.empty()
        : Optional.of("لا يتغير الزبون في التصحيح. ألغِ الفاتورة وسجّل فاتورة جديدة للزبون الصحيح");
  }

  /**
   * The payments of the wrong invoice were voided first, and are recorded again after it (BR-07).
   */
  private static Optional<String> checkNoPayment(InvoiceRequest replacement) {
    return replacement.firstPayment() == null
        ? Optional.empty()
        : Optional.of("لا تُسجل دفعة مع التصحيح. سجّلها بعده");
  }

  private Invoice voidWrong(CurrentUser actor, Long id, String reason, Instant now) {
    Invoice wrong = findVoidable(actor, id, "تصحيح");
    if (wrong.getType() == InvoiceType.OPENING_BALANCE) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "OPENING_BALANCE_NOT_CORRECTABLE",
          "الدين القديم لا يُصحح. ألغِه ثم أضفه من جديد.");
    }
    // The replacement keeps the day of the sale, and a past day is for an ADMIN only (BR-17)
    if (wrong.getInvoiceDate().isBefore(LocalDate.ofInstant(now, clock.getZone()))
        && !actor.can(Permission.ADMIN)) {
      throw new ApiException(
          HttpStatus.FORBIDDEN,
          "ACCESS_DENIED",
          "تصحيح فاتورة بتاريخ سابق لمن لديه صلاحية كاملة فقط.");
    }
    markVoided(actor, wrong, now, reason);
    return wrong;
  }

  /** On the wrong invoice. The replacement has its own log, as every new invoice. */
  private void recordCorrection(CurrentUser actor, Invoice right, String reason) {
    Invoice wrong = right.getReplaces();
    auditService.record(
        AuditActor.user(actor.id()),
        AuditAction.CORRECT,
        AuditEntityType.INVOICE,
        wrong.getId(),
        describe(wrong),
        describe(right)
            .with("replacementId", right.getId())
            .with("replacementNo", right.getInvoiceNo())
            .with("reason", reason));
  }

  private AuditValues describe(Invoice invoice) {
    return InvoiceService.describe(invoice, items.findByInvoiceIdOrderById(invoice.getId()));
  }

  private void markVoided(CurrentUser actor, Invoice invoice, Instant now, String reason) {
    invoice.markVoided(entityManager.getReference(User.class, actor.id()), now, reason);
  }

  /** Only the number, so that the invoice itself is read after the lock. */
  private Long findCustomerIdOf(Long id) {
    return invoices.findCustomerIdById(id).orElseThrow(InvoiceDetailsService::notFound);
  }

  /**
   * The invoice, if nothing stops the voiding. Only after the lock of its customer.
   *
   * @param operation its name in the message
   */
  private Invoice findVoidable(CurrentUser actor, Long id, String operation) {
    Invoice invoice = invoices.findById(id).orElseThrow();
    if (invoice.getVoidedAt() != null) {
      throw new ApiException(
          HttpStatus.CONFLICT, "INVOICE_ALREADY_VOIDED", "هذه الفاتورة ملغاة سابقًا.");
    }
    List<InvoiceDetails.Receipt> payments = details.receipts(invoice);
    if (!payments.isEmpty()) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "INVOICE_HAS_PAYMENTS",
          "لا يمكن %s الفاتورة لأن عليها دفعات. ألغِ دفعاتها أولًا من حساب الزبون."
              .formatted(operation),
          Map.of(),
          actor.can(Permission.PAYMENTS_VIEW) ? Map.of("payments", payments) : Map.of());
    }
    return invoice;
  }
}
