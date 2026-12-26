package com.aljazeera.debts.backup;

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

/** A backup file and how it ended. */
@Entity
@Table(name = "backups")
public class Backup {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "file_name", length = 200, nullable = false)
  private String fileName;

  @Enumerated(EnumType.STRING)
  @Column(name = "kind", length = 20, nullable = false)
  private BackupKind kind;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", length = 20, nullable = false)
  private BackupStatus status;

  @Column(name = "size_bytes")
  private Long sizeBytes;

  @Column(name = "error", length = 500)
  private String error;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "created_by")
  private User createdBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  /** For JPA. */
  protected Backup() {}

  public Backup(
      String fileName,
      BackupKind kind,
      BackupStatus status,
      Long sizeBytes,
      String error,
      User createdBy,
      Instant createdAt) {
    this.fileName = fileName;
    this.kind = kind;
    this.status = status;
    this.sizeBytes = sizeBytes;
    this.error = error;
    this.createdBy = createdBy;
    this.createdAt = createdAt;
  }

  void succeed(long sizeBytes) {
    this.status = BackupStatus.DONE;
    this.sizeBytes = sizeBytes;
  }

  /**
   * @param error Arabic text for the ADMIN, without the text of an exception
   */
  void fail(String error) {
    this.status = BackupStatus.FAILED;
    this.sizeBytes = null;
    this.error = error;
  }

  public Long getId() {
    return id;
  }

  public String getFileName() {
    return fileName;
  }

  public BackupKind getKind() {
    return kind;
  }

  public BackupStatus getStatus() {
    return status;
  }

  public Long getSizeBytes() {
    return sizeBytes;
  }

  public String getError() {
    return error;
  }

  public User getCreatedBy() {
    return createdBy;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
