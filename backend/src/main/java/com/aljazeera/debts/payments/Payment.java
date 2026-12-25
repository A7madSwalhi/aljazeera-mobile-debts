package com.aljazeera.debts.payments;

import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.users.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.Generated;

/** Money received from a customer. Its receipt number comes from the database. */
@Entity
@Table(name = "payments")
public class Payment {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Generated
  @Column(name = "receipt_no", nullable = false, insertable = false, updatable = false)
  private Long receiptNo;

  @Column(name = "request_key", nullable = false, updatable = false)
  private UUID requestKey;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "customer_id", nullable = false, updatable = false)
  private Customer customer;

  @Column(name = "amount", precision = 12, scale = 3, nullable = false, updatable = false)
  private BigDecimal amount;

  @Enumerated(EnumType.STRING)
  @Column(name = "method", length = 20, nullable = false, updatable = false)
  private PaymentMethod method;

  @Column(name = "paid_at", nullable = false, updatable = false)
  private LocalDate paidAt;

  @Column(name = "notes", length = 500, updatable = false)
  private String notes;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "created_by", nullable = false, updatable = false)
  private User createdBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "voided_at")
  private Instant voidedAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "voided_by")
  private User voidedBy;

  @Column(name = "void_reason", length = 300)
  private String voidReason;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "replaces_id", updatable = false)
  private Payment replaces;

  /** For JPA. */
  protected Payment() {}

  public Payment(
      UUID requestKey,
      Customer customer,
      BigDecimal amount,
      PaymentMethod method,
      LocalDate paidAt,
      String notes,
      User createdBy,
      Instant createdAt,
      Payment replaces) {
    this.requestKey = requestKey;
    this.customer = customer;
    this.amount = amount;
    this.method = method;
    this.paidAt = paidAt;
    this.notes = notes;
    this.createdBy = createdBy;
    this.createdAt = createdAt;
    this.replaces = replaces;
  }

  /** Voiding is the only change allowed after saving. The row itself stays (BR-05). */
  public void markVoided(User by, Instant at, String reason) {
    this.voidedBy = by;
    this.voidedAt = at;
    this.voidReason = reason;
  }

  public Long getId() {
    return id;
  }

  public Long getReceiptNo() {
    return receiptNo;
  }

  public UUID getRequestKey() {
    return requestKey;
  }

  public Customer getCustomer() {
    return customer;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public PaymentMethod getMethod() {
    return method;
  }

  public LocalDate getPaidAt() {
    return paidAt;
  }

  public String getNotes() {
    return notes;
  }

  public User getCreatedBy() {
    return createdBy;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getVoidedAt() {
    return voidedAt;
  }

  public User getVoidedBy() {
    return voidedBy;
  }

  public String getVoidReason() {
    return voidReason;
  }

  public Payment getReplaces() {
    return replaces;
  }
}
