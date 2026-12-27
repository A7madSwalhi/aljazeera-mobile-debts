package com.aljazeera.debts.users;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;

/** An account. It is deactivated, never deleted. */
@Entity
@Table(name = "users")
public class User {

  /**
   * Wrong passwords in a row, at login or on changing it, before the account locks
   * (docs/03-system-design/security.md).
   */
  public static final int MAX_FAILED_ATTEMPTS = 5;

  public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "username", length = 30, nullable = false)
  private String username;

  @Column(name = "password_hash", length = 100, nullable = false)
  private String passwordHash;

  @Column(name = "full_name", length = 100, nullable = false)
  private String fullName;

  @Enumerated(EnumType.STRING)
  @Column(name = "role", length = 20, nullable = false)
  private Role role;

  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @Column(name = "must_change_password", nullable = false)
  private boolean mustChangePassword = true;

  @Column(name = "failed_attempts", nullable = false)
  private int failedAttempts;

  @Column(name = "locked_until")
  private Instant lockedUntil;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  /**
   * Of the fields of {@link #edit} and the permissions. A login, a password or the status is not.
   */
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** For JPA. */
  protected User() {}

  public User(String username, String passwordHash, String fullName, Role role, Instant createdAt) {
    this.username = username;
    this.passwordHash = passwordHash;
    this.fullName = fullName;
    this.role = role;
    this.createdAt = createdAt;
    this.updatedAt = createdAt;
  }

  /** The account of the first setup. Its owner chose the password, so it is not temporary. */
  public static User firstAdmin(
      String username, String passwordHash, String fullName, Instant createdAt) {
    User user = new User(username, passwordHash, fullName, Role.ADMIN, createdAt);
    user.mustChangePassword = false;
    return user;
  }

  /** The lock opens by itself: nothing changes in the row when its time passes. */
  public boolean isLockedAt(Instant now) {
    return lockedUntil != null && now.isBefore(lockedUntil);
  }

  /** Counts a wrong password. The last allowed one locks the account. Lock the row first. */
  public void loginFailed(Instant now) {
    if (lockedUntil != null && !isLockedAt(now)) {
      // The attempts before a lock that has ended do not count again
      loginSucceeded();
    }
    failedAttempts++;
    if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
      lockedUntil = now.plus(LOCK_DURATION);
    }
  }

  public void loginSucceeded() {
    failedAttempts = 0;
    lockedUntil = null;
  }

  /** The user chose it, so it is no longer temporary. Lock the row first. */
  public void changePassword(String passwordHash) {
    this.passwordHash = passwordHash;
    mustChangePassword = false;
  }

  /** Chosen for the user, who must change it at the next login. Lock the row first. */
  public void setTemporaryPassword(String passwordHash) {
    this.passwordHash = passwordHash;
    mustChangePassword = true;
    failedAttempts = 0;
    lockedUntil = null;
  }

  /** Lock the row first. Also when only the permissions change, for the moment. */
  void edit(String username, String fullName, Role role, Instant updatedAt) {
    this.username = username;
    this.fullName = fullName;
    this.role = role;
    this.updatedAt = updatedAt;
  }

  /** Lock the row first. */
  void setActive(boolean active) {
    this.active = active;
  }

  public Long getId() {
    return id;
  }

  public String getUsername() {
    return username;
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public String getFullName() {
    return fullName;
  }

  public Role getRole() {
    return role;
  }

  public boolean isActive() {
    return active;
  }

  public boolean isMustChangePassword() {
    return mustChangePassword;
  }

  public int getFailedAttempts() {
    return failedAttempts;
  }

  public Instant getLockedUntil() {
    return lockedUntil;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
