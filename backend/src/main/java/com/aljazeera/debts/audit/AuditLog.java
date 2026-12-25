package com.aljazeera.debts.audit;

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
import java.time.Instant;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One change in the system. Append-only: the database rejects updates and deletes (BR-12). */
@Entity
@Immutable
@Table(name = "audit_logs")
public class AuditLog {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "user_id")
  private User user;

  @Enumerated(EnumType.STRING)
  @Column(name = "action", length = 30, nullable = false)
  private AuditAction action;

  @Enumerated(EnumType.STRING)
  @Column(name = "entity_type", length = 30, nullable = false)
  private AuditEntityType entityType;

  @Column(name = "entity_id")
  private Long entityId;

  /** The changed fields only, as JSON text, so amounts are never parsed into a double. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "old_values")
  private String oldValues;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "new_values")
  private String newValues;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  /** For JPA. */
  protected AuditLog() {}

  /** Only {@link AuditService} creates logs. */
  AuditLog(
      User user,
      AuditAction action,
      AuditEntityType entityType,
      Long entityId,
      String oldValues,
      String newValues,
      Instant createdAt) {
    this.user = user;
    this.action = action;
    this.entityType = entityType;
    this.entityId = entityId;
    this.oldValues = oldValues;
    this.newValues = newValues;
    this.createdAt = createdAt;
  }

  public Long getId() {
    return id;
  }

  public User getUser() {
    return user;
  }

  public AuditAction getAction() {
    return action;
  }

  public AuditEntityType getEntityType() {
    return entityType;
  }

  public Long getEntityId() {
    return entityId;
  }

  public String getOldValues() {
    return oldValues;
  }

  public String getNewValues() {
    return newValues;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
