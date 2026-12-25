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
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** A user changes their own password (FR-19). */
@Service
class PasswordService {

  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final AuditService auditService;
  private final FindByIndexNameSessionRepository<?> sessions;
  private final TransactionTemplate transaction;

  PasswordService(
      UserRepository users,
      PasswordEncoder passwordEncoder,
      AuditService auditService,
      FindByIndexNameSessionRepository<?> sessions,
      TransactionTemplate transaction) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.auditService = auditService;
    this.sessions = sessions;
    this.transaction = transaction;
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

    // Slow on purpose, so both run before the transaction and not while the row is locked
    String checkedHash = users.findById(userId).orElseThrow().getPasswordHash();
    if (!passwordEncoder.matches(current, checkedHash)) {
      throw wrongPassword();
    }
    String newHash = passwordEncoder.encode(next);
    transaction.executeWithoutResult(status -> save(userId, sessionId, checkedHash, newHash));
  }

  private void save(Long userId, String sessionId, String checkedHash, String newHash) {
    User user = users.findByIdForUpdate(userId).orElseThrow();
    // Changed since the comparison, by another device or by an ADMIN
    if (!checkedHash.equals(user.getPasswordHash())) {
      throw wrongPassword();
    }
    AuditValues before = AuditValues.of("mustChangePassword", user.isMustChangePassword());
    user.changePassword(newHash);
    auditService.record(
        AuditActor.user(userId),
        AuditAction.PASSWORD_CHANGE,
        AuditEntityType.USER,
        userId,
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
