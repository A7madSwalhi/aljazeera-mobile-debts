package com.aljazeera.debts.audit;

/** Who did it. The caller always says so, even when there is no user. */
public final class AuditActor {

  private static final AuditActor NONE = new AuditActor(null);

  private final Long userId;

  private AuditActor(Long userId) {
    this.userId = userId;
  }

  public static AuditActor user(Long userId) {
    if (userId == null) {
      throw new IllegalArgumentException("The user has no id. Use AuditActor.none() on purpose");
    }
    return new AuditActor(userId);
  }

  /** No signed-in user: a login with an unknown name, the first setup, or a command or schedule. */
  public static AuditActor none() {
    return NONE;
  }

  Long userId() {
    return userId;
  }
}
