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
import com.aljazeera.debts.users.User;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Voiding an invoice (UC-09). The row stays, and only its void columns are written (BR-05). The
 * lock of the customer comes first, as in every sale and payment, so what is checked after it is
 * still true at the end.
 */
@Service
class InvoiceVoidService {

  /**
   * @param customerBalance what the customer owes now. Null if the user may not see customers
   */
  record Balance(BigDecimal customerBalance) {}

  private final InvoiceRepository invoices;
  private final InvoiceBalanceRepository balances;
  private final InvoiceDetailsService details;
  private final CustomerRepository customers;
  private final AuditService auditService;
  private final EntityManager entityManager;
  private final Clock clock;

  InvoiceVoidService(
      InvoiceRepository invoices,
      InvoiceBalanceRepository balances,
      InvoiceDetailsService details,
      CustomerRepository customers,
      AuditService auditService,
      EntityManager entityManager,
      Clock clock) {
    this.invoices = invoices;
    this.balances = balances;
    this.details = details;
    this.customers = customers;
    this.auditService = auditService;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  @Transactional
  Balance voidInvoice(CurrentUser actor, Long id, String typedReason) {
    String reason = TypedText.clean(typedReason);
    new FieldErrors().add("reason", VoidReason.check(reason)).throwIfAny();
    Long customerId = lockCustomerOf(id);
    Invoice invoice = findVoidable(actor, id);
    invoice.markVoided(entityManager.getReference(User.class, actor.id()), clock.instant(), reason);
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

  /** Reads only the number of the customer, so the invoice itself is read after the lock. */
  private Long lockCustomerOf(Long id) {
    Long customerId = invoices.findCustomerIdById(id).orElseThrow(InvoiceDetailsService::notFound);
    customers.findByIdForUpdate(customerId).orElseThrow();
    return customerId;
  }

  /** The invoice, if it may be voided. Only after the lock of its customer. */
  private Invoice findVoidable(CurrentUser actor, Long id) {
    Invoice invoice = invoices.findById(id).orElseThrow();
    if (invoice.getType() == InvoiceType.OPENING_BALANCE) {
      actor.require(Permission.ADMIN);
    }
    if (invoice.getVoidedAt() != null) {
      throw new ApiException(
          HttpStatus.CONFLICT, "INVOICE_ALREADY_VOIDED", "هذه الفاتورة ملغاة سابقًا.");
    }
    List<InvoiceDetails.Receipt> payments = details.receipts(invoice);
    if (!payments.isEmpty()) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "INVOICE_HAS_PAYMENTS",
          "لا يمكن إلغاء الفاتورة لأن عليها دفعات. ألغِ دفعاتها أولًا من حساب الزبون.",
          Map.of(),
          actor.can(Permission.PAYMENTS_VIEW) ? Map.of("payments", payments) : Map.of());
    }
    return invoice;
  }
}
