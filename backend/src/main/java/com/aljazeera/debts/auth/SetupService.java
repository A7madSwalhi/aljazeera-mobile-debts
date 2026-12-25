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
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SetupService {

  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final AuditService auditService;
  private final Clock clock;

  SetupService(
      UserRepository users,
      PasswordEncoder passwordEncoder,
      AuditService auditService,
      Clock clock) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.auditService = auditService;
    this.clock = clock;
  }

  boolean isRequired() {
    return users.count() == 0;
  }

  @Transactional
  void createFirstAdmin(SetupRequest request) {
    // Before the slow hash, which anyone could otherwise keep the server busy with
    refuseIfDone();
    String fullName = AccountRules.normalizeFullName(request.fullName());
    String username = AccountRules.normalizeUsername(request.username());
    new FieldErrors()
        .add("fullName", AccountRules.checkFullName(fullName))
        .add("username", AccountRules.checkUsername(username))
        .add("password", AccountRules.checkPassword(request.password()))
        .throwIfAny();
    String passwordHash = passwordEncoder.encode(request.password());

    // Of two requests at once, the second waits here and then finds the account of the first
    users.lockTable();
    refuseIfDone();
    User admin = users.save(User.firstAdmin(username, passwordHash, fullName, clock.instant()));
    auditService.record(
        AuditActor.none(),
        AuditAction.CREATE,
        AuditEntityType.USER,
        admin.getId(),
        AuditValues.none(),
        AuditValues.of("username", admin.getUsername())
            .with("fullName", admin.getFullName())
            .with("role", admin.getRole())
            .with("active", admin.isActive())
            .with("mustChangePassword", admin.isMustChangePassword()));
  }

  private void refuseIfDone() {
    if (!isRequired()) {
      throw new ApiException(
          HttpStatus.CONFLICT, "SETUP_DONE", "تم إعداد النظام سابقًا. سجّل الدخول بحسابك.");
    }
  }
}
