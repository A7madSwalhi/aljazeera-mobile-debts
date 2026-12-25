package com.aljazeera.debts.payments;

import com.aljazeera.debts.invoices.Invoice;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import org.hibernate.annotations.Immutable;

/** How much of a payment went to an invoice. */
@Entity
@Immutable
@Table(name = "payment_allocations")
public class PaymentAllocation {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "payment_id", nullable = false)
  private Payment payment;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "invoice_id", nullable = false)
  private Invoice invoice;

  @Column(name = "amount", precision = 12, scale = 3, nullable = false)
  private BigDecimal amount;

  /** For JPA. */
  protected PaymentAllocation() {}

  public PaymentAllocation(Payment payment, Invoice invoice, BigDecimal amount) {
    this.payment = payment;
    this.invoice = invoice;
    this.amount = amount;
  }

  public Long getId() {
    return id;
  }

  public Payment getPayment() {
    return payment;
  }

  public Invoice getInvoice() {
    return invoice;
  }

  public BigDecimal getAmount() {
    return amount;
  }
}
