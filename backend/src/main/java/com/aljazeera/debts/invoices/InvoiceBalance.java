package com.aljazeera.debts.invoices;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.annotations.Immutable;

/**
 * Paid and remaining amounts of an invoice that is not voided. A database view, computed on every
 * read (BR-01).
 */
@Entity
@Immutable
@Table(name = "invoice_balances")
public class InvoiceBalance {

  @Id
  @Column(name = "invoice_id")
  private Long invoiceId;

  @Column(name = "customer_id", nullable = false)
  private Long customerId;

  @Column(name = "invoice_no", nullable = false)
  private Long invoiceNo;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false)
  private InvoiceType type;

  @Column(name = "invoice_date", nullable = false)
  private LocalDate invoiceDate;

  @Column(name = "due_date")
  private LocalDate dueDate;

  @Column(name = "total_amount", precision = 12, scale = 3, nullable = false)
  private BigDecimal totalAmount;

  @Column(name = "paid", precision = 12, scale = 3, nullable = false)
  private BigDecimal paid;

  @Column(name = "remaining", precision = 12, scale = 3, nullable = false)
  private BigDecimal remaining;

  /** For JPA. */
  protected InvoiceBalance() {}

  public Long getInvoiceId() {
    return invoiceId;
  }

  public Long getCustomerId() {
    return customerId;
  }

  public Long getInvoiceNo() {
    return invoiceNo;
  }

  public InvoiceType getType() {
    return type;
  }

  public LocalDate getInvoiceDate() {
    return invoiceDate;
  }

  public LocalDate getDueDate() {
    return dueDate;
  }

  public BigDecimal getTotalAmount() {
    return totalAmount;
  }

  public BigDecimal getPaid() {
    return paid;
  }

  public BigDecimal getRemaining() {
    return remaining;
  }
}
