package com.aljazeera.debts.invoices;

import com.aljazeera.debts.users.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** An invoice that is not finished. It is not a debt and has no number (BR-26). */
@Entity
@Table(name = "invoice_drafts")
class InvoiceDraft {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  /** Of the form, and then of its invoice: a form gives one draft and one invoice at most. */
  @Column(name = "request_key", nullable = false, updatable = false)
  private UUID requestKey;

  /** {@link DraftContent} as JSON text, so amounts are never parsed into a double. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "content", nullable = false)
  private String content;

  @Column(name = "version", nullable = false)
  private int version;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "created_by", nullable = false, updatable = false)
  private User createdBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** For JPA. */
  protected InvoiceDraft() {}

  InvoiceDraft(UUID requestKey, DraftContent content, User createdBy, Instant createdAt) {
    this.requestKey = requestKey;
    this.content = content.toJson();
    this.version = 1;
    this.createdBy = createdBy;
    this.createdAt = createdAt;
    this.updatedAt = createdAt;
  }

  void edit(DraftContent content, Instant at) {
    this.content = content.toJson();
    this.version++;
    this.updatedAt = at;
  }

  Long getId() {
    return id;
  }

  UUID getRequestKey() {
    return requestKey;
  }

  DraftContent getContent() {
    return DraftContent.fromJson(content);
  }

  int getVersion() {
    return version;
  }

  User getCreatedBy() {
    return createdBy;
  }

  Instant getCreatedAt() {
    return createdAt;
  }

  Instant getUpdatedAt() {
    return updatedAt;
  }
}
