package com.aljazeera.debts.customers;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.common.AbstractRepositoryIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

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
}
