package com.aljazeera.debts.auth;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.users.AccountRules;
import com.aljazeera.debts.users.User;
import com.aljazeera.debts.users.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** A user changes their own password (FR-19). A wrong one counts towards the lock of the login. */
@Service
class PasswordService {

  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final AuditService auditService;
  private final FindByIndexNameSessionRepository<?> sessions;
  private final TransactionTemplate transaction;
  private final Clock clock;

  PasswordService(
      UserRepository users,
      PasswordEncoder passwordEncoder,
      AuditService auditService,
      FindByIndexNameSessionRepository<?> sessions,
      TransactionTemplate transaction,
      Clock clock) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.auditService = auditService;
    this.sessions = sessions;
    this.transaction = transaction;
    this.clock = clock;
  }

  /**
   * @param sessionId the session of this request, the only one that stays open
   */
  void change(Long userId, String sessionId, PasswordChangeRequest request) {
    String current = request.currentPassword() == null ? "" : request.currentPassword();
    String next = request.newPassword();
    new FieldErrors()
        .add("currentPassword", when(current.isEmpty(), "أدخل كلمة السر الحالية"))
        .add(
            "newPassword",
            when(!current.isEmpty() && current.equals(next), "اختر كلمة سر مختلفة عن الحالية"))
        .add("newPassword", AccountRules.checkPassword(next))
        .throwIfAny();

    User user = users.findById(userId).orElseThrow();
    if (user.isLockedAt(clock.instant())) {
      // Before the comparison, or the time of the answer would tell whether the password is correct
      throw LoginService.locked();
    }
    // Slow on purpose, so both run before the transaction and not while the row is locked
    String checkedHash = user.getPasswordHash();
    boolean matches = passwordEncoder.matches(current, checkedHash);
    String newHash = matches ? passwordEncoder.encode(next) : null;
    // Thrown after the commit, which keeps the count and the audit log
    Optional<ApiException> refusal =
        transaction.execute(status -> decide(userId, sessionId, checkedHash, newHash));
    if (refusal.isPresent()) {
      throw refusal.get();
    }
  }

  /**
   * With the row locked, attempts at the same time are counted one after another.
   *
   * @param newHash null when the current password is wrong
   */
  private Optional<ApiException> decide(
      Long userId, String sessionId, String checkedHash, String newHash) {
    User user = users.findByIdForUpdate(userId).orElseThrow();
    Instant now = clock.instant();
    if (user.isLockedAt(now)) {
      return Optional.of(LoginService.locked());
    }
    // Changed since the comparison, by another device or by an ADMIN, so it is not counted
    if (!checkedHash.equals(user.getPasswordHash())) {
      return Optional.of(wrongPassword());
    }
    if (newHash == null) {
      return Optional.of(countWrongPassword(user, now));
    }
    user.loginSucceeded();
    save(user, sessionId, newHash);
    return Optional.empty();
  }

  private ApiException countWrongPassword(User user, Instant now) {
    user.loginFailed(now);
    if (!user.isLockedAt(now)) {
      return wrongPassword();
    }
    auditService.record(
        AuditActor.user(user.getId()),
        AuditAction.LOCK,
        AuditEntityType.USER,
        user.getId(),
        AuditValues.none(),
        AuditValues.of("lockedUntil", user.getLockedUntil()));
    return LoginService.locked();
  }

  private void save(User user, String sessionId, String newHash) {
    AuditValues before = AuditValues.of("mustChangePassword", user.isMustChangePassword());
    user.changePassword(newHash);
    auditService.record(
        AuditActor.user(user.getId()),
        AuditAction.PASSWORD_CHANGE,
        AuditEntityType.USER,
        user.getId(),
        before,
        AuditValues.of("mustChangePassword", user.isMustChangePassword()));
    // Before the commit: if it fails, the password stays as it was and the user tries again
    sessions.findByPrincipalName(user.getUsername()).keySet().stream()
        .filter(id -> !id.equals(sessionId))
        .forEach(sessions::deleteById);
  }

  private static ApiException wrongPassword() {
    String message = "كلمة السر الحالية غير صحيحة";
    return new ApiException(
        HttpStatus.UNPROCESSABLE_CONTENT,
        "WRONG_PASSWORD",
        message,
        Map.of("currentPassword", message));
  }

  private static Optional<String> when(boolean wrong, String message) {
    return wrong ? Optional.of(message) : Optional.empty();
  }
}
