package com.aljazeera.debts.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.common.AbstractRepositoryIT;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.invoices.Invoice;
import com.aljazeera.debts.invoices.InvoiceBalanceRepository;
import com.aljazeera.debts.payments.PaymentRecorder.Share;
import com.aljazeera.debts.users.User;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** FirstPaymentIT covers one invoice, its log and the rollback. */
@Import({PaymentRecorder.class, AuditService.class, ClockConfiguration.class})
class PaymentRecorderIT extends AbstractRepositoryIT {

  @Autowired private PaymentRecorder recorder;
  @Autowired private PaymentRepository payments;
  @Autowired private InvoiceBalanceRepository balances;

  private User user;
  private Customer customer;

  /** BR-03, TC-07 */
  @Test
  void aPaymentMayGoToManyInvoices() {
    savePeople();
    Invoice first = savedInvoice(customer, user, "40.000");
    Invoice second = savedInvoice(customer, user, "100.000");
    recorder.record(
        payment(UUID.randomUUID(), customer, user, "70.000"),
        List.of(share(first, "40.000"), share(second, "30.000")));
    flushAndClear();

    assertThat(balances.findByInvoiceId(first.getId()).orElseThrow().getRemaining()).isZero();
    assertThat(balances.findByInvoiceId(second.getId()).orElseThrow().getRemaining())
        .isEqualTo("70.000");
  }

  /** BR-03 */
  @Test
  void sharesThatAreNotTheAmountAreRefused() {
    savePeople();
    Invoice invoice = savedInvoice(customer, user, "100.000");
    Payment payment = payment(UUID.randomUUID(), customer, user, "50.000");
    for (List<Share> wrong :
        List.of(
            List.<Share>of(),
            List.of(share(invoice, "49.999")),
            List.of(share(invoice, "50.000"), share(invoice, "0.001")))) {
      assertThatThrownBy(() -> recorder.record(payment, wrong))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThat(payments.findAll()).isEmpty();
  }

  @Test
  void anInvoiceOfAnotherCustomerIsRefused() {
    savePeople();
    Invoice other = savedInvoice(savedCustomer(), user, "100.000");
    Payment payment = payment(UUID.randomUUID(), customer, user, "50.000");
    assertThatThrownBy(() -> recorder.record(payment, List.of(share(other, "50.000"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(payments.findAll()).isEmpty();
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void aPaymentNeedsTheTransactionOfItsCaller() {
    Payment payment = payment(UUID.randomUUID(), customer, user, "50.000");
    assertThatThrownBy(() -> recorder.record(payment, List.of()))
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  /** Not before each test, because one of them has no transaction. */
  private void savePeople() {
    user = savedUser();
    customer = savedCustomer();
  }

  private static Share share(Invoice invoice, String amount) {
    return new Share(invoice, new BigDecimal(amount));
  }
}
