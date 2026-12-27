package com.aljazeera.debts.users;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.auth.UserSessions;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.SeenValues;
import com.aljazeera.debts.users.UserController.UserView;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An ADMIN manages the accounts (UC-12). Every change first locks the row of its user and then the
 * table, in this order: a login does the same when it saves, so the two never wait for each other.
 */
@Service
class UserService {

  static final int MAX_ACTIVE_USERS = 7;

  /** The checked fields of a request. */
  private record Account(String fullName, String username, Role role, List<String> permissions) {}

  /** Of an edit that was refused, with the moment that lets the next one through. */
  private record Current(
      String fullName, String username, Role role, List<String> permissions, Instant updatedAt) {}

  private final UserRepository users;
  private final UserPermissions permissions;
  private final PasswordEncoder passwordEncoder;
  private final AuditService auditService;
  private final UserSessions sessions;
  private final TransactionTemplate transaction;
  private final Clock clock;

  UserService(
      UserRepository users,
      UserPermissions permissions,
      PasswordEncoder passwordEncoder,
      AuditService auditService,
      UserSessions sessions,
      TransactionTemplate transaction,
      Clock clock) {
    this.users = users;
    this.permissions = permissions;
    this.passwordEncoder = passwordEncoder;
    this.auditService = auditService;
    this.sessions = sessions;
    this.transaction = transaction;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  List<UserView> list() {
    return users.findAllByOrderById().stream()
        .map(user ->
            new UserView(
                user.getId(),
                user.getUsername(),
                user.getFullName(),
                user.getRole(),
                user.isActive(),
                permissions.namesOf(user),
                user.getUpdatedAt()))
        .toList();
  }

  void create(Long actorId, UserRequest request) {
    Account account = check(request, true);
    // Slow on purpose, so it runs before the transaction and not while the table is locked
    String passwordHash = passwordEncoder.encode(request.password());
    transaction.executeWithoutResult(status -> {
      users.lockTable();
      refuseBeyondLimit();
      User user =
          save(
              new User(
                  account.username(),
                  passwordHash,
                  account.fullName(),
                  account.role(),
                  clock.instant()));
      permissions.replace(user, account.permissions());
      record(
          actorId,
          AuditAction.CREATE,
          user,
          AuditValues.none(),
          describe(user)
              .with("active", user.isActive())
              .with("mustChangePassword", user.isMustChangePassword()));
    });
  }

  void update(Long actorId, Long id, UserRequest request) {
    SeenValues.require(request.updatedAt());
    boolean newPassword = request.password() != null && !request.password().isEmpty();
    Account account = check(request, newPassword);
    String passwordHash = newPassword ? passwordEncoder.encode(request.password()) : null;
    transaction.executeWithoutResult(status -> {
      User user = lock(id);
      String oldUsername = user.getUsername();
      Role oldRole = user.getRole();
      List<String> oldPermissions = permissions.namesOf(user);
      boolean edited =
          !oldUsername.equals(account.username())
              || !user.getFullName().equals(account.fullName())
              || oldRole != account.role()
              || !oldPermissions.equals(account.permissions());
      // The values that are saved already erase nothing, so a retry after a lost answer succeeds
      if (edited) {
        SeenValues.refuseIfChanged(
            request.updatedAt(),
            user.getUpdatedAt(),
            "USER_CHANGED",
            "عدّل مستخدم آخر هذا الحساب بعد أن فتحته، ولم يُحفظ تعديلك.",
            new Current(
                user.getFullName(), oldUsername, oldRole, oldPermissions, user.getUpdatedAt()));
      }
      if (account.role() != Role.ADMIN && isLastAdmin(user)) {
        throw lastAdmin("هذا آخر حساب بصلاحية كاملة، ولا يمكن تغيير نوعه");
      }

      if (edited) {
        AuditValues before = describe(user);
        user.edit(account.username(), account.fullName(), account.role(), clock.instant());
        save(user);
        permissions.replace(user, account.permissions());
        record(actorId, AuditAction.UPDATE, user, before, describe(user));
      }
      if (newPassword) {
        AuditValues temporaryBefore =
            AuditValues.of("mustChangePassword", user.isMustChangePassword());
        user.setTemporaryPassword(passwordHash);
        record(
            actorId,
            AuditAction.PASSWORD_CHANGE,
            user,
            temporaryBefore,
            AuditValues.of("mustChangePassword", user.isMustChangePassword()));
      }

      // Not for a new name alone. The sessions are found by the username, so a new one ends them
      if (newPassword
          || oldRole != account.role()
          || !oldPermissions.equals(account.permissions())
          || !oldUsername.equals(account.username())) {
        sessions.endAll(oldUsername);
      }
    });
  }

  /** Asking for the status that the user already has changes nothing. */
  void changeStatus(Long actorId, Long id, boolean active) {
    transaction.executeWithoutResult(status -> {
      User user = lock(id);
      if (user.isActive() == active) {
        return;
      }
      if (active) {
        refuseBeyondLimit();
      } else if (isLastAdmin(user)) {
        throw lastAdmin("لا يمكن إيقاف آخر حساب بصلاحية كاملة");
      }
      user.setActive(active);
      record(
          actorId,
          active ? AuditAction.ACTIVATE : AuditAction.DEACTIVATE,
          user,
          AuditValues.of("active", !active),
          AuditValues.of("active", active));
      // Also when activating, so that no session from before the deactivation comes back
      sessions.endAll(user.getUsername());
    });
  }

  private Account check(UserRequest request, boolean withPassword) {
    String fullName = AccountRules.normalizeFullName(request.fullName());
    String username = AccountRules.normalizeUsername(request.username());
    List<String> chosen =
        request.role() == Role.CUSTOM && request.permissions() != null
            ? request.permissions()
            : List.of();
    new FieldErrors()
        .add("fullName", AccountRules.checkFullName(fullName))
        .add("username", AccountRules.checkUsername(username))
        .add(
            "password",
            withPassword ? AccountRules.checkPassword(request.password()) : Optional.empty())
        .add("role", when(request.role() == null, "اختر نوع الحساب"))
        .add(
            "permissions",
            when(!UserPermissions.areAvailable(chosen), "إحدى الصلاحيات المختارة غير متاحة"))
        .add(
            "permissions",
            when(request.role() == Role.CUSTOM && chosen.isEmpty(), "اختر صلاحية واحدة على الأقل"))
        .throwIfAny();
    return new Account(fullName, username, request.role(), UserPermissions.normalize(chosen));
  }

  private User lock(Long id) {
    User user =
        users
            .findByIdForUpdate(id)
            .orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "المستخدم غير موجود"));
    users.lockTable();
    return user;
  }

  /** Written at once: the database decides whether the username is free. */
  private User save(User user) {
    try {
      return users.saveAndFlush(user);
    } catch (DataIntegrityViolationException e) {
      String message = "اسم المستخدم مستخدم لحساب آخر";
      throw new ApiException(
          HttpStatus.CONFLICT, "USERNAME_TAKEN", message, Map.of("username", message));
    }
  }

  private boolean isLastAdmin(User user) {
    return user.isActive()
        && user.getRole() == Role.ADMIN
        && users.countByRoleAndActiveTrue(Role.ADMIN) == 1;
  }

  private void refuseBeyondLimit() {
    if (users.countByActiveTrue() >= MAX_ACTIVE_USERS) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "USER_LIMIT",
          "الحد الأقصى %d مستخدمين فعالين".formatted(MAX_ACTIVE_USERS));
    }
  }

  private static ApiException lastAdmin(String message) {
    return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "LAST_ADMIN", message);
  }

  private AuditValues describe(User user) {
    return AuditValues.of("username", user.getUsername())
        .with("fullName", user.getFullName())
        .with("role", user.getRole())
        .with("permissions", permissions.namesOf(user));
  }

  private void record(
      Long actorId, AuditAction action, User user, AuditValues before, AuditValues after) {
    auditService.record(
        AuditActor.user(actorId), action, AuditEntityType.USER, user.getId(), before, after);
  }

  private static Optional<String> when(boolean wrong, String message) {
    return wrong ? Optional.of(message) : Optional.empty();
  }
}
