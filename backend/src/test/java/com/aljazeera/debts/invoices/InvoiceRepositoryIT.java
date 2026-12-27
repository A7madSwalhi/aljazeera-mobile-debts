package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.common.AbstractRepositoryIT;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.products.Category;
import com.aljazeera.debts.products.Product;
import com.aljazeera.debts.users.User;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class InvoiceRepositoryIT extends AbstractRepositoryIT {

  @Autowired private InvoiceRepository invoices;
  @Autowired private InvoiceItemRepository items;

  private User user;
  private Customer customer;

  @BeforeEach
  void savePeople() {
    user = savedUser();
    customer = savedCustomer();
  }

  @Test
  void theDatabaseGivesConsecutiveNumbersFrom1001() {
    Invoice first = invoices.save(invoice(UUID.randomUUID(), customer, user, "90.000"));
    Invoice second = invoices.save(invoice(UUID.randomUUID(), customer, user, "90.000"));

    assertThat(first.getInvoiceNo()).isGreaterThanOrEqualTo(1001);
    assertThat(second.getInvoiceNo()).isEqualTo(first.getInvoiceNo() + 1);
  }

  @Test
  void aCorrectionIsFoundByItsRequestKeyWithAllItsFields() {
    Invoice wrong = savedInvoice(customer, user, "90.000");
    UUID key = UUID.randomUUID();
    invoices.save(
        new Invoice(
            key,
            customer,
            InvoiceType.OPENING_BALANCE,
            TODAY.minusYears(1),
            TODAY,
            new BigDecimal("40.500"),
            "من الدفتر",
            user,
            NOW,
            wrong));
    flushAndClear();

    Invoice invoice = invoices.findByRequestKey(key).orElseThrow();

    assertThat(invoice.getId()).isNotNull();
    assertThat(invoice.getRequestKey()).isEqualTo(key);
    assertThat(invoice.getCustomer().getId()).isEqualTo(customer.getId());
    assertThat(invoice.getType()).isEqualTo(InvoiceType.OPENING_BALANCE);
    assertThat(invoice.getInvoiceDate()).isEqualTo(TODAY.minusYears(1));
    assertThat(invoice.getDueDate()).isEqualTo(TODAY);
    assertThat(invoice.getTotalAmount()).isEqualTo("40.500");
    assertThat(invoice.getNotes()).isEqualTo("من الدفتر");
    assertThat(invoice.getCreatedBy().getId()).isEqualTo(user.getId());
    assertThat(invoice.getCreatedAt()).isEqualTo(NOW);
    assertThat(invoice.getReplaces().getId()).isEqualTo(wrong.getId());
    assertThat(invoice.getVoidedAt()).isNull();
  }

  @Test
  void aRepeatedRequestKeyIsRejected() {
    UUID key = UUID.randomUUID();
    invoices.save(invoice(key, customer, user, "90.000"));

    assertThatThrownBy(() -> invoices.save(invoice(key, customer, user, "90.000")))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  /** BR-05 */
  @Test
  void aVoidedInvoiceKeepsItsRowAndTheReason() {
    Invoice invoice = savedInvoice(customer, user, "90.000");
    invoice.markVoided(user, NOW.plusSeconds(60), "سعر خاطئ");
    flushAndClear();

    Invoice voided = invoices.findById(invoice.getId()).orElseThrow();

    assertThat(voided.getTotalAmount()).isEqualTo("90.000");
    assertThat(voided.getVoidedAt()).isEqualTo(NOW.plusSeconds(60));
    assertThat(voided.getVoidedBy().getId()).isEqualTo(user.getId());
    assertThat(voided.getVoidReason()).isEqualTo("سعر خاطئ");
  }

  @Test
  void itemsAreReadInTheOrderTheyWereAdded() {
    Category category = em.persist(new Category("تجريبي", false, NOW));
    Product product =
        em.persist(
            new Product(category, "غطاء هاتف", null, null, null, new BigDecimal("5.000"), NOW));
    Invoice invoice = savedInvoice(customer, user, "14.500");
    items.save(
        new InvoiceItem(
            invoice, product, "غطاء", "SN-1", 3, new BigDecimal("4.500"), new BigDecimal("5.000")));
    items.save(new InvoiceItem(invoice, product, "غطاء", null, 1, new BigDecimal("1.000"), null));
    flushAndClear();

    var found = items.findByInvoiceIdOrderById(invoice.getId());

    assertThat(found).hasSize(2);
    InvoiceItem first = found.getFirst();
    assertThat(first.getId()).isLessThan(found.getLast().getId());
    assertThat(first.getInvoice().getId()).isEqualTo(invoice.getId());
    assertThat(first.getProduct().getId()).isEqualTo(product.getId());
    assertThat(first.getDescription()).isEqualTo("غطاء");
    assertThat(first.getSerialNo()).isEqualTo("SN-1");
    assertThat(first.getQuantity()).isEqualTo(3);
    assertThat(first.getUnitPrice()).isEqualTo("4.500");
    assertThat(first.getListPrice()).isEqualTo("5.000");
    assertThat(first.getLineTotal()).isEqualTo("13.500");
    assertThat(found.getLast().getListPrice()).isNull();
  }
}
