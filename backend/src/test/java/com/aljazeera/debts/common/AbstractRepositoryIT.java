package com.aljazeera.debts.common;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.invoices.Invoice;
import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.Payment;
import com.aljazeera.debts.payments.PaymentMethod;
import com.aljazeera.debts.users.Role;
import com.aljazeera.debts.users.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

/** Repositories on a real PostgreSQL built by the migrations. Every test rolls back. */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
public abstract class AbstractRepositoryIT {

  protected static final Instant NOW = Instant.parse("2026-12-25T09:30:00Z");
  protected static final LocalDate TODAY = LocalDate.of(2026, 12, 25);

  @Autowired protected TestEntityManager em;

  protected User savedUser() {
    return em.persist(new User("owner", "hash", "صاحب المحل", Role.ADMIN, NOW));
  }

  protected Customer savedCustomer() {
    return em.persist(new Customer("محمد العلي", "0790000101", null, null, NOW));
  }

  protected Invoice savedInvoice(Customer customer, User user, String total) {
    return em.persist(invoice(UUID.randomUUID(), customer, user, total));
  }

  protected static Invoice invoice(UUID requestKey, Customer customer, User user, String total) {
    return new Invoice(
        requestKey,
        customer,
        InvoiceType.SALE,
        TODAY,
        null,
        new BigDecimal(total),
        null,
        user,
        NOW,
        null);
  }

  protected static Payment payment(UUID requestKey, Customer customer, User user, String amount) {
    return new Payment(
        requestKey,
        customer,
        new BigDecimal(amount),
        PaymentMethod.CASH,
        TODAY,
        null,
        user,
        NOW,
        null);
  }

  /** Writes to the database and forgets the objects, so the next read comes from the tables. */
  protected void flushAndClear() {
    em.flush();
    em.clear();
  }
}
