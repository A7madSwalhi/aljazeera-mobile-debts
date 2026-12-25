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
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Checks a name and password, counts the failures and locks the account (UC-01). */
@Service
class LoginService {

  private enum Result {
    ACCEPTED,
    REFUSED,
    LOCKED
  }

  private record Attempt(Result result, User user) {}

  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final AuditService auditService;
  private final TransactionTemplate transaction;
  private final Clock clock;

  /** Compared when the name is unknown, so the answer takes as long as for a wrong password. */
  private final String unknownUserHash;

  LoginService(
      UserRepository users,
      PasswordEncoder passwordEncoder,
      AuditService auditService,
      TransactionTemplate transaction,
      Clock clock) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.auditService = auditService;
    this.transaction = transaction;
    this.clock = clock;
    this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
  }

  /** Every refusal is thrown after the commit, which keeps the count and the audit log. */
  User login(LoginRequest request) {
    String username = AccountRules.normalizeUsername(request.username());
    String password = request.password() == null ? "" : request.password();
    new FieldErrors()
        .add("username", required(username, "أدخل اسم المستخدم"))
        .add("password", required(password, "أدخل كلمة السر"))
        .throwIfAny();

    Optional<User> found =
        AccountRules.checkUsername(username).isEmpty()
            ? users.findByUsername(username)
            : Optional.empty();
    String hash = found.map(User::getPasswordHash).orElse(unknownUserHash);
    // Slow on purpose, so it runs before the transaction and not while the row is locked
    boolean matches = passwordEncoder.matches(password, hash);

    Attempt attempt =
        transaction.execute(status ->
            found.map(user -> decide(user.getId(), hash, matches)).orElseGet(this::unknownName));
    return switch (attempt.result()) {
      case ACCEPTED -> attempt.user();
      case REFUSED -> throw refused();
      case LOCKED -> throw locked();
    };
  }

  /** The typed name is not recorded: people type their password there by mistake. */
  private Attempt unknownName() {
    auditService.record(
        AuditActor.none(),
        AuditAction.LOGIN_FAILED,
        AuditEntityType.USER,
        null,
        AuditValues.none(),
        AuditValues.none());
    return new Attempt(Result.REFUSED, null);
  }

  /** With the row locked, attempts at the same time are counted one after another. */
  private Attempt decide(Long userId, String checkedHash, boolean matches) {
    User user = users.findByIdForUpdate(userId).orElseThrow();
    Instant now = clock.instant();
    if (!user.isActive()) {
      // Like an unknown name. It is not counted either, or a lock would show that it exists
      return failed(user, Result.REFUSED);
    }
    if (user.isLockedAt(now)) {
      return failed(user, Result.LOCKED);
    }
    // The password may have been changed since the comparison
    if (matches && checkedHash.equals(user.getPasswordHash())) {
      user.loginSucceeded();
      record(user, AuditAction.LOGIN, AuditValues.none());
      return new Attempt(Result.ACCEPTED, user);
    }
    user.loginFailed(now);
    if (!user.isLockedAt(now)) {
      return failed(user, Result.REFUSED);
    }
    Attempt attempt = failed(user, Result.LOCKED);
    record(user, AuditAction.LOCK, AuditValues.of("lockedUntil", user.getLockedUntil()));
    return attempt;
  }

  private Attempt failed(User user, Result result) {
    record(user, AuditAction.LOGIN_FAILED, AuditValues.none());
    return new Attempt(result, user);
  }

  private void record(User user, AuditAction action, AuditValues after) {
    auditService.record(
        AuditActor.user(user.getId()),
        action,
        AuditEntityType.USER,
        user.getId(),
        AuditValues.none(),
        after);
  }

  private static ApiException refused() {
    return new ApiException(
        HttpStatus.UNPROCESSABLE_CONTENT, "BAD_CREDENTIALS", "اسم المستخدم أو كلمة السر غير صحيحة");
  }

  /**
   * As in design/screens/states/login-locked.png. It shows that the account exists. To hide that,
   * return {@link #refused()} here: nothing else depends on it.
   */
  private static ApiException locked() {
    return new ApiException(
        HttpStatus.UNPROCESSABLE_CONTENT,
        "ACCOUNT_LOCKED",
        "الحساب مقفل مؤقتًا بعد %d محاولات. حاول بعد %d دقيقة."
            .formatted(User.MAX_FAILED_ATTEMPTS, User.LOCK_DURATION.toMinutes()));
  }

  private static Optional<String> required(String value, String message) {
    return value.isEmpty() ? Optional.of(message) : Optional.empty();
  }
}
