package com.aljazeera.debts.auth;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.users.AccountRules;
import com.aljazeera.debts.users.Role;
import com.aljazeera.debts.users.User;
import com.aljazeera.debts.users.UserRepository;
import java.security.SecureRandom;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Opens the account of an ADMIN who forgot the password (S-12). Not a {@code @Service} on purpose:
 * only {@link ResetAdminCommand} creates it, so the web application does not contain it.
 */
class ResetAdminService {

  /** Nothing was changed. The message is for the person at the terminal. */
  static class RefusedException extends RuntimeException {
    RefusedException(String message) {
      super(message);
    }
  }

  /** Without the characters that look alike: 0 and o, and 1, i and l. */
  private static final String CHARACTERS = "abcdefghjkmnpqrstuvwxyz23456789";

  private static final int GROUPS = 4;
  private static final int GROUP_LENGTH = 4;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final AuditService auditService;
  private final UserSessions sessions;
  private final TransactionTemplate transaction;

  ResetAdminService(
      UserRepository users,
      PasswordEncoder passwordEncoder,
      AuditService auditService,
      UserSessions sessions,
      TransactionTemplate transaction) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.auditService = auditService;
    this.sessions = sessions;
    this.transaction = transaction;
  }

  /** Returns the temporary password, after the commit. It is not kept anywhere. */
  String reset(String typedUsername) {
    String username = AccountRules.normalizeUsername(typedUsername);
    Long userId =
        users
            .findByUsername(username)
            .map(User::getId)
            .orElseThrow(() -> new RefusedException("لا يوجد حساب بهذا الاسم. لم يتغير شيء."));
    String password = randomPassword();
    // Slow on purpose, so it runs before the transaction and not while the row is locked
    String hash = passwordEncoder.encode(password);
    transaction.executeWithoutResult(status -> save(userId, hash));
    return password;
  }

  private void save(Long userId, String hash) {
    User user = users.findByIdForUpdate(userId).orElseThrow();
    if (user.getRole() != Role.ADMIN) {
      throw new RefusedException("هذا الأمر لحسابات ADMIN فقط. لم يتغير شيء.");
    }
    if (!user.isActive()) {
      throw new RefusedException("هذا الحساب موقوف، ولا يفتحه هذا الأمر. لم يتغير شيء.");
    }
    AuditValues before = values(user);
    user.setTemporaryPassword(hash);
    auditService.record(
        AuditActor.none(),
        AuditAction.PASSWORD_CHANGE,
        AuditEntityType.USER,
        userId,
        before,
        values(user));
    sessions.endAll(user.getUsername());
  }

  private static AuditValues values(User user) {
    return AuditValues.of("mustChangePassword", user.isMustChangePassword())
        .with("lockedUntil", user.getLockedUntil());
  }

  /** Such as k7mw-p3xd-9hta-re4n: about 79 random bits, in groups that are easy to type. */
  static String randomPassword() {
    StringBuilder password = new StringBuilder();
    for (int i = 0; i < GROUPS * GROUP_LENGTH; i++) {
      if (i > 0 && i % GROUP_LENGTH == 0) {
        password.append('-');
      }
      password.append(CHARACTERS.charAt(RANDOM.nextInt(CHARACTERS.length())));
    }
    return password.toString();
  }
}
