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
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.common.Warning;
import java.time.Clock;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finding, adding and editing customers (UC-02). A change locks the row of its customer and then
 * the table, always in this order, so that two changes never wait for each other.
 */
@Service
class CustomerService {

  /** No row has it: the numbers start from 1. */
  private static final long NOT_SAVED_YET = 0;

  private final CustomerRepository customers;
  private final AuditService auditService;
  private final Clock clock;

  CustomerService(CustomerRepository customers, AuditService auditService, Clock clock) {
    this.customers = customers;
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

  @Transactional
  void create(Long actorId, CustomerRequest request) {
    CustomerRequest checked = check(request);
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
  }

  @Transactional
  void update(Long actorId, Long id, CustomerRequest request) {
    CustomerRequest checked = check(request);
    Customer customer =
        customers
            .findByIdForUpdate(id)
            .orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "CUSTOMER_NOT_FOUND", "الزبون غير موجود"));
    customers.lockTable();
    warnOfDuplicatePhone(checked, id);
    AuditValues before = describe(customer);
    customer.edit(checked.fullName(), checked.phone(), checked.address());
    record(actorId, AuditAction.UPDATE, customer, before, describe(customer));
  }

  /** The same request with clean values. An empty address becomes null. */
  private static CustomerRequest check(CustomerRequest request) {
    String fullName = TypedText.clean(request.fullName());
    String phone = TypedText.toNumberText(request.phone());
    String address = TypedText.clean(request.address());
    new FieldErrors()
        .add("fullName", CustomerRules.checkFullName(fullName))
        .add("phone", CustomerRules.checkPhone(phone))
        .add("address", CustomerRules.checkAddress(address))
        .throwIfAny();
    return new CustomerRequest(
        fullName, phone, address.isEmpty() ? null : address, request.confirmed());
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
