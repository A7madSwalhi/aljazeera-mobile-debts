package com.aljazeera.debts.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.common.AbstractRepositoryIT;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.invoices.Invoice;
import com.aljazeera.debts.invoices.InvoiceBalance;
import com.aljazeera.debts.invoices.InvoiceBalanceRepository;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.users.User;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class PaymentRepositoryIT extends AbstractRepositoryIT {

  @Autowired private PaymentRepository payments;
  @Autowired private PaymentAllocationRepository allocations;
  @Autowired private InvoiceBalanceRepository balances;

  private User user;
  private Customer customer;

  @BeforeEach
  void savePeople() {
    user = savedUser();
    customer = savedCustomer();
  }

  @Test
  void aCorrectionIsFoundByItsRequestKeyWithAllItsFields() {
    Payment wrong = payments.save(payment(UUID.randomUUID(), customer, user, "50.000"));
    UUID key = UUID.randomUUID();
    payments.save(
        new Payment(
            key,
            customer,
            new BigDecimal("5.000"),
            PaymentMethod.CLIQ,
            TODAY,
            "تصحيح",
            user,
            NOW,
            wrong));
    flushAndClear();

    Payment payment = payments.findByRequestKey(key).orElseThrow();

    assertThat(payment.getId()).isNotNull();
    assertThat(wrong.getReceiptNo()).isGreaterThanOrEqualTo(1001);
    assertThat(payment.getReceiptNo()).isEqualTo(wrong.getReceiptNo() + 1);
    assertThat(payment.getRequestKey()).isEqualTo(key);
    assertThat(payment.getCustomer().getId()).isEqualTo(customer.getId());
    assertThat(payment.getAmount()).isEqualTo("5.000");
    assertThat(payment.getMethod()).isEqualTo(PaymentMethod.CLIQ);
    assertThat(payment.getPaidAt()).isEqualTo(TODAY);
    assertThat(payment.getNotes()).isEqualTo("تصحيح");
    assertThat(payment.getCreatedBy().getId()).isEqualTo(user.getId());
    assertThat(payment.getCreatedAt()).isEqualTo(NOW);
    assertThat(payment.getReplaces().getId()).isEqualTo(wrong.getId());
  }

  @Test
  void aRepeatedRequestKeyIsRejected() {
    UUID key = UUID.randomUUID();
    payments.save(payment(key, customer, user, "50.000"));

    assertThatThrownBy(() -> payments.save(payment(key, customer, user, "50.000")))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  /** BR-01: the balance follows the payments, and a voided payment no longer counts. */
  @Test
  void theBalanceIsComputedFromInvoicesAndPayments() {
    Invoice invoice = savedInvoice(customer, user, "260.000");
    savedInvoice(customer, user, "0.001");
    Payment payment = payments.save(payment(UUID.randomUUID(), customer, user, "60.000"));
    allocations.save(new PaymentAllocation(payment, invoice, new BigDecimal("60.000")));
    flushAndClear();

    InvoiceBalance balance = balances.findByInvoiceId(invoice.getId()).orElseThrow();
    assertThat(balance.getInvoiceId()).isEqualTo(invoice.getId());
    assertThat(balance.getCustomerId()).isEqualTo(customer.getId());
    assertThat(balance.getInvoiceNo()).isEqualTo(invoice.getInvoiceNo());
    assertThat(balance.getType()).isEqualTo(InvoiceType.SALE);
    assertThat(balance.getInvoiceDate()).isEqualTo(TODAY);
    assertThat(balance.getDueDate()).isNull();
    assertThat(balance.getTotalAmount()).isEqualTo("260.000");
    assertThat(balance.getPaid()).isEqualTo("60.000");
    assertThat(balance.getRemaining()).isEqualTo("200.000");
    assertThat(balances.customerBalance(customer.getId())).isEqualTo("200.001");

    payments.findById(payment.getId()).orElseThrow().markVoided(em.merge(user), NOW, "خطأ");
    flushAndClear();

    Payment voided = payments.findById(payment.getId()).orElseThrow();
    assertThat(voided.getAmount()).isEqualTo("60.000");
    assertThat(voided.getVoidedAt()).isEqualTo(NOW);
    assertThat(voided.getVoidedBy().getId()).isEqualTo(user.getId());
    assertThat(voided.getVoidReason()).isEqualTo("خطأ");
    assertThat(balances.customerBalance(customer.getId())).isEqualTo("260.001");
  }

  @Test
  void aVoidedInvoiceHasNoBalance() {
    Invoice invoice = savedInvoice(customer, user, "90.000");
    invoice.markVoided(user, NOW, "خطأ");
    flushAndClear();

    assertThat(balances.findByInvoiceId(invoice.getId())).isEmpty();
    assertThat(balances.customerBalance(customer.getId())).isZero();
  }

  @Test
  void allocationsAreReadPerPayment() {
    Invoice invoice = savedInvoice(customer, user, "90.000");
    Payment payment = payments.save(payment(UUID.randomUUID(), customer, user, "50.000"));
    allocations.save(new PaymentAllocation(payment, invoice, new BigDecimal("50.000")));
    flushAndClear();

    assertThat(allocations.findByPaymentIdOrderById(payment.getId()))
        .singleElement()
        .satisfies(a -> {
          assertThat(a.getId()).isNotNull();
          assertThat(a.getPayment().getId()).isEqualTo(payment.getId());
          assertThat(a.getInvoice().getId()).isEqualTo(invoice.getId());
          assertThat(a.getAmount()).isEqualTo("50.000");
        });
  }
}
