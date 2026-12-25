package com.aljazeera.debts.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.common.AbstractRepositoryIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class UserRepositoryIT extends AbstractRepositoryIT {

  @Autowired private UserRepository users;
  @Autowired private UserPermissionRepository permissions;

  @Test
  void aNewUserIsActiveAndMustChangeThePassword() {
    Long id = users.save(new User("sara", "hash", "سارة", Role.CUSTOM, NOW)).getId();
    flushAndClear();

    User user = users.findByUsername("sara").orElseThrow();

    assertThat(user.getId()).isEqualTo(id);
    assertThat(user.getUsername()).isEqualTo("sara");
    assertThat(user.getPasswordHash()).isEqualTo("hash");
    assertThat(user.getFullName()).isEqualTo("سارة");
    assertThat(user.getRole()).isEqualTo(Role.CUSTOM);
    assertThat(user.isActive()).isTrue();
    assertThat(user.isMustChangePassword()).isTrue();
    assertThat(user.getFailedAttempts()).isZero();
    assertThat(user.getLockedUntil()).isNull();
    assertThat(user.getCreatedAt()).isEqualTo(NOW);
  }

  @Test
  void anUnknownUsernameIsNotFound() {
    assertThat(users.findByUsername("nobody")).isEmpty();
  }

  @Test
  void aRepeatedUsernameIsRejected() {
    users.save(new User("sara", "hash", "سارة", Role.VIEWER, NOW));

    assertThatThrownBy(() -> users.save(new User("sara", "hash", "سارة 2", Role.VIEWER, NOW)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void permissionsAreReadPerUser() {
    User user = savedUser();
    permissions.save(new UserPermission(user, PermissionResource.PAYMENTS, true, true, false));
    flushAndClear();

    assertThat(permissions.findByUserId(user.getId()))
        .singleElement()
        .satisfies(p -> {
          assertThat(p.getId()).isNotNull();
          assertThat(p.getUser().getId()).isEqualTo(user.getId());
          assertThat(p.getResource()).isEqualTo(PermissionResource.PAYMENTS);
          assertThat(p.isCanView()).isTrue();
          assertThat(p.isCanCreate()).isTrue();
          assertThat(p.isCanEdit()).isFalse();
        });
    assertThat(permissions.findByUserId(-1L)).isEmpty();
  }
}
