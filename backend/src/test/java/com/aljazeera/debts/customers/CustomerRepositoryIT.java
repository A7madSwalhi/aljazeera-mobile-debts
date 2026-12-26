package com.aljazeera.debts.customers;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.common.AbstractRepositoryIT;
import com.aljazeera.debts.invoices.Invoice;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.Payment;
import com.aljazeera.debts.payments.PaymentAllocation;
import com.aljazeera.debts.users.User;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

class CustomerRepositoryIT extends AbstractRepositoryIT {

  @Autowired private CustomerRepository customers;

  @Test
  void aSavedCustomerIsReadBack() {
    Long id =
        customers.save(new Customer("محمد العلي", "0790000101", "إربد", "جار المحل", NOW)).getId();
    flushAndClear();

    Customer customer = customers.findById(id).orElseThrow();

    assertThat(customer.getId()).isEqualTo(id);
    assertThat(customer.getFullName()).isEqualTo("محمد العلي");
    assertThat(customer.getPhone()).isEqualTo("0790000101");
    assertThat(customer.getAddress()).isEqualTo("إربد");
    assertThat(customer.getNotes()).isEqualTo("جار المحل");
    assertThat(customer.isActive()).isTrue();
    assertThat(customer.getCreatedAt()).isEqualTo(NOW);
  }

  /** A family can share one number. */
  @Test
  void twoCustomersCanShareAPhone() {
    customers.save(new Customer("محمد العلي", "0790000101", null, null, NOW));
    customers.save(new Customer("أحمد العلي", "0790000101", null, null, NOW));
    flushAndClear();

    assertThat(customers.findAll())
        .extracting(Customer::getPhone)
        .containsExactly("0790000101", "0790000101");
  }

  // ---- the list

  /** BR-01 and BR-25 */
  @Test
  void theListCountsInvoicesAndComputesWhatIsOwed() {
    User user = savedUser();
    Customer buyer = savedCustomer();
    // Two invoices, one paid in part by two payments of which one was voided
    Invoice first = savedInvoice(buyer, user, "100.000");
    savedInvoice(buyer, user, "50.250");
    allocate(savedPayment(buyer, user, "30.000"), first);
    Payment voidedPayment = savedPayment(buyer, user, "20.000");
    allocate(voidedPayment, first);
    voidedPayment.markVoided(user, NOW, "خطأ");
    savedInvoice(buyer, user, "999.000").markVoided(user, NOW, "خطأ");
    // An old debt counts in the amount only
    em.persist(
        new Invoice(
            UUID.randomUUID(),
            buyer,
            InvoiceType.OPENING_BALANCE,
            TODAY,
            null,
            new BigDecimal("40.000"),
            null,
            user,
            NOW,
            null));
    customers.save(new Customer("هبة ناصر", "0780000106", null, null, NOW));
    flushAndClear();

    assertThat(search("").getContent())
        .extracting(CustomerView::fullName, CustomerView::invoiceCount, CustomerView::remaining)
        .hasToString("[(\"محمد العلي\", 2L, 160.250), (\"هبة ناصر\", 0L, 0)]");
  }

  @Test
  void theLargestDebtIsFirstAndEveryPageGoesOn() {
    User user = savedUser();
    for (int i = 0; i < 5; i++) {
      Customer customer =
          customers.save(new Customer("زبون " + (9 - i), "079000010" + i, null, null, NOW));
      if (i == 2 || i == 4) {
        savedInvoice(customer, user, i + "0.000");
      }
    }
    flushAndClear();

    assertThat(customers.search("", "", null, PageRequest.of(0, 2)))
        .extracting(CustomerView::fullName)
        .containsExactly("زبون 5", "زبون 7");
    assertThat(customers.search("", "", null, PageRequest.of(1, 2)))
        .extracting(CustomerView::fullName)
        .containsExactly("زبون 6", "زبون 8");
    Page<CustomerView> last = customers.search("", "", null, PageRequest.of(2, 2));
    assertThat(last).extracting(CustomerView::fullName).containsExactly("زبون 9");
    assertThat(last.getTotalElements()).isEqualTo(5);
  }

  /** One query for the page and one for the total, whatever the number of rows. */
  @Test
  void theListTakesTwoQueries(@Autowired EntityManagerFactory factory) {
    User user = savedUser();
    for (int i = 0; i < 10; i++) {
      savedInvoice(savedCustomer(), user, "10.000");
    }
    flushAndClear();
    Statistics statistics = factory.unwrap(SessionFactory.class).getStatistics();
    statistics.setStatisticsEnabled(true);
    try {
      statistics.clear();
      assertThat(customers.search("", "", null, PageRequest.of(0, 5))).hasSize(5);
      assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
    } finally {
      statistics.setStatisticsEnabled(false);
    }
  }

  private Page<CustomerView> search(String text) {
    return customers.search(text, text, null, PageRequest.of(0, 20));
  }

  private Payment savedPayment(Customer customer, User user, String amount) {
    return em.persist(payment(UUID.randomUUID(), customer, user, amount));
  }

  private void allocate(Payment payment, Invoice invoice) {
    em.persist(new PaymentAllocation(payment, invoice, payment.getAmount()));
  }
}
