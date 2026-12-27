package com.aljazeera.debts.customers;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.ConfirmationRequiredException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.common.SeenValues;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.common.Warning;
import com.aljazeera.debts.customers.PayingCustomer.OpenInvoice;
import com.aljazeera.debts.invoices.Invoice;
import com.aljazeera.debts.invoices.InvoiceBalanceRepository;
import com.aljazeera.debts.invoices.OpeningBalanceRequest;
import com.aljazeera.debts.invoices.OpeningBalanceService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finding, adding, editing and deactivating customers (UC-02). A change locks the row of its
 * customer first. One that depends on the other customers then locks the table, always in this
 * order, so that two changes never wait for each other. A new customer has no row to lock, and with
 * an old debt the request key comes before the table.
 */
@Service
class CustomerService {

  /** No row has it: the numbers start from 1. */
  private static final long NOT_SAVED_YET = 0;

  /**
   * @param isNew false when an earlier request with the same key saved it
   */
  record Saved(Long id, boolean isNew) {}

  /** Of an edit that was refused, with the moment that lets the next one through. */
  private record Current(String fullName, String phone, String address, Instant updatedAt) {}

  private final CustomerRepository customers;
  private final InvoiceBalanceRepository balances;
  private final OpeningBalanceService openingBalances;
  private final AuditService auditService;
  private final Clock clock;

  CustomerService(
      CustomerRepository customers,
      InvoiceBalanceRepository balances,
      OpeningBalanceService openingBalances,
      AuditService auditService,
      Clock clock) {
    this.customers = customers;
    this.balances = balances;
    this.openingBalances = openingBalances;
    this.auditService = auditService;
    this.clock = clock;
  }

  /**
   * @param q part of a name or a phone. Empty means all the customers
   * @param active null for both
   */
  @Transactional(readOnly = true)
  PageView<CustomerView> search(String q, Boolean active, int page, int size) {
    return PageView.of(
        customers.search(
            TypedText.toSearchText(q),
            TypedText.toNumberText(q),
            active,
            PageView.request(page, size)));
  }

  /** The active customers for a new invoice, found by the same rules. */
  @Transactional(readOnly = true)
  PageView<CustomerChoice> searchChoices(String q, int page, int size) {
    return PageView.of(
        customers.searchChoices(
            TypedText.toSearchText(q),
            TypedText.toNumberText(q),
            true,
            PageView.request(page, size)));
  }

  /** Those who owe, active or stopped, for a payment. */
  @Transactional(readOnly = true)
  PageView<CustomerChoice> searchOwing(String q, int page, int size) {
    return PageView.of(
        customers.searchOwing(
            TypedText.toSearchText(q),
            TypedText.toNumberText(q),
            null,
            PageView.request(page, size)));
  }

  /** What remains is added up from the same invoices, so that the two always agree. */
  @Transactional(readOnly = true)
  PayingCustomer findPaying(Long id, boolean withInvoices) {
    Customer customer = customers.findById(id).orElseThrow(CustomerService::notFound);
    List<OpenInvoice> open =
        balances.findOpenByCustomerId(id).stream().map(OpenInvoice::of).toList();
    return new PayingCustomer(
        id,
        customer.getFullName(),
        open.stream().map(OpenInvoice::remaining).reduce(BigDecimal.ZERO, BigDecimal::add),
        withInvoices ? open : null);
  }

  /** Both the customer and the old debt are saved, or neither is. */
  @Transactional
  Saved create(Long actorId, CustomerRequest request) {
    CustomerRequest checked = check(request, request.openingBalance());
    OpeningBalanceRequest oldDebt = checked.openingBalance();
    if (oldDebt != null) {
      Optional<Invoice> earlier = openingBalances.findEarlier(actorId, oldDebt);
      // Before the phone: the earlier request saved the same one
      if (earlier.isPresent()) {
        return new Saved(sameOrRefuse(earlier.get(), checked), false);
      }
    }
    customers.lockTable();
    warnOfDuplicatePhone(checked, NOT_SAVED_YET);
    Customer customer =
        customers.save(
            new Customer(
                checked.fullName(), checked.phone(), checked.address(), null, clock.instant()));
    record(
        actorId,
        AuditAction.CREATE,
        customer,
        AuditValues.none(),
        describe(customer).with("active", customer.isActive()));
    if (oldDebt != null) {
      openingBalances.save(actorId, customer, oldDebt);
    }
    return new Saved(customer.getId(), true);
  }

  /** The debt is the same already. A customer who was edited since then counts as another one. */
  private static Long sameOrRefuse(Invoice earlier, CustomerRequest request) {
    Customer saved = earlier.getCustomer();
    if (isSaved(request, saved)) {
      return saved.getId();
    }
    throw OpeningBalanceService.usedKey(earlier);
  }

  private static boolean isSaved(CustomerRequest request, Customer customer) {
    return customer.getFullName().equals(request.fullName())
        && customer.getPhone().equals(request.phone())
        && Objects.equals(customer.getAddress(), request.address());
  }

  @Transactional
  void update(Long actorId, Long id, CustomerRequest request) {
    SeenValues.require(request.updatedAt());
    CustomerRequest checked = check(request, null);
    Customer customer = lock(id);
    // First, so that a retry after a lost answer succeeds
    if (isSaved(checked, customer)) {
      return;
    }
    SeenValues.refuseIfChanged(
        request.updatedAt(),
        customer.getUpdatedAt(),
        "CUSTOMER_CHANGED",
        "عدّل مستخدم آخر بيانات هذا الزبون بعد أن فتحتها، ولم يُحفظ تعديلك.",
        new Current(
            customer.getFullName(),
            customer.getPhone(),
            customer.getAddress(),
            customer.getUpdatedAt()));
    customers.lockTable();
    warnOfDuplicatePhone(checked, id);
    AuditValues before = describe(customer);
    customer.edit(checked.fullName(), checked.phone(), checked.address(), clock.instant());
    record(actorId, AuditAction.UPDATE, customer, before, describe(customer));
  }

  /** Asking for the status that the customer already has changes nothing. */
  @Transactional
  void changeStatus(Long actorId, Long id, boolean active) {
    Customer customer = lock(id);
    if (customer.isActive() == active) {
      return;
    }
    if (!active) {
      refuseIfOwing(customer);
    }
    customer.setActive(active);
    record(
        actorId,
        active ? AuditAction.ACTIVATE : AuditAction.DEACTIVATE,
        customer,
        AuditValues.of("active", !active),
        AuditValues.of("active", active));
  }

  private Customer lock(Long id) {
    return customers.findByIdForUpdate(id).orElseThrow(CustomerService::notFound);
  }

  static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, "CUSTOMER_NOT_FOUND", "الزبون غير موجود");
  }

  /** BR-09. Read after the lock, so an invoice that was being saved is already counted. */
  private void refuseIfOwing(Customer customer) {
    BigDecimal balance = balances.customerBalance(customer.getId());
    if (balance.signum() > 0) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "CUSTOMER_HAS_BALANCE",
          "لا يمكن إيقاف %s لأن عليه %s د.أ"
              .formatted(
                  customer.getFullName(),
                  balance.setScale(3, RoundingMode.UNNECESSARY).toPlainString()));
    }
  }

  /**
   * The same request with clean values. An empty address becomes null.
   *
   * @param oldDebt null for none
   */
  private CustomerRequest check(CustomerRequest request, OpeningBalanceRequest oldDebt) {
    String fullName = TypedText.clean(request.fullName());
    String phone = TypedText.toNumberText(request.phone());
    String address = TypedText.clean(request.address());
    FieldErrors errors =
        new FieldErrors()
            .add("fullName", CustomerRules.checkFullName(fullName))
            .add("phone", CustomerRules.checkPhone(phone))
            .add("address", CustomerRules.checkAddress(address));
    if (oldDebt != null) {
      openingBalances.check(oldDebt, "openingBalance.", errors);
    }
    errors.throwIfAny();
    return new CustomerRequest(
        fullName,
        phone,
        address.isEmpty() ? null : address,
        request.confirmed(),
        oldDebt,
        request.updatedAt());
  }

  /** A family may share a phone, so this is a question and not a refusal. */
  private void warnOfDuplicatePhone(CustomerRequest request, long id) {
    if (request.confirms(Warning.DUPLICATE_PHONE)) {
      return;
    }
    customers
        .findFirstByPhoneAndIdNotOrderById(request.phone(), id)
        .ifPresent(other -> {
          throw new ConfirmationRequiredException(
              Warning.DUPLICATE_PHONE,
              "هذا الرقم مسجل باسم %s. إذا كان الرقم مشتركًا، احفظ للمتابعة."
                  .formatted(other.getFullName()));
        });
  }

  private static AuditValues describe(Customer customer) {
    return AuditValues.of("fullName", customer.getFullName())
        .with("phone", customer.getPhone())
        .with("address", customer.getAddress());
  }

  private void record(
      Long actorId, AuditAction action, Customer customer, AuditValues before, AuditValues after) {
    auditService.record(
        AuditActor.user(actorId),
        action,
        AuditEntityType.CUSTOMER,
        customer.getId(),
        before,
        after);
  }
}
