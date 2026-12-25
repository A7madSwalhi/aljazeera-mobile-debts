package com.aljazeera.debts.invoices;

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

/** A sale on credit, or the opening balance of an old debt. Its number comes from the database. */
@Entity
@Table(name = "invoices")
public class Invoice {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Generated
  @Column(name = "invoice_no", nullable = false, insertable = false, updatable = false)
  private Long invoiceNo;

  @Column(name = "request_key", nullable = false, updatable = false)
  private UUID requestKey;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "customer_id", nullable = false, updatable = false)
  private Customer customer;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", length = 20, nullable = false, updatable = false)
  private InvoiceType type;

  @Column(name = "invoice_date", nullable = false, updatable = false)
  private LocalDate invoiceDate;

  @Column(name = "due_date", updatable = false)
  private LocalDate dueDate;

  @Column(name = "total_amount", precision = 12, scale = 3, nullable = false, updatable = false)
  private BigDecimal totalAmount;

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
  private Invoice replaces;

  /** For JPA. */
  protected Invoice() {}

  public Invoice(
      UUID requestKey,
      Customer customer,
      InvoiceType type,
      LocalDate invoiceDate,
      LocalDate dueDate,
      BigDecimal totalAmount,
      String notes,
      User createdBy,
      Instant createdAt,
      Invoice replaces) {
    this.requestKey = requestKey;
    this.customer = customer;
    this.type = type;
    this.invoiceDate = invoiceDate;
    this.dueDate = dueDate;
    this.totalAmount = totalAmount;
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

  public Long getInvoiceNo() {
    return invoiceNo;
  }

  public UUID getRequestKey() {
    return requestKey;
  }

  public Customer getCustomer() {
    return customer;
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

  public Invoice getReplaces() {
    return replaces;
  }
}
