package com.aljazeera.debts.auth;

import static com.aljazeera.debts.auth.Permission.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.users.Role;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.access.AccessDeniedException;

/** Every role against every permission, as in the tables of permissions.md. */
class CurrentUserTest {

  private static final Set<Permission> EVERYONE = EnumSet.of(PUBLIC, ANY_USER);
  private static final Set<Permission> VIEWS =
      EnumSet.of(
          CUSTOMERS_VIEW,
          PRODUCTS_VIEW,
          INVOICES_VIEW,
          PAYMENTS_VIEW,
          REPORTS_VIEW,
          AUDIT_LOGS_VIEW);

  /** The table of the custom permissions. Reports and logs are only viewed. */
  private static final Set<Permission> CHOICES =
      union(
          VIEWS,
          EnumSet.of(
              CUSTOMERS_CREATE,
              CUSTOMERS_EDIT,
              PRODUCTS_CREATE,
              PRODUCTS_EDIT,
              INVOICES_CREATE,
              INVOICES_EDIT,
              PAYMENTS_CREATE,
              PAYMENTS_EDIT));

  @Test
  void anAdminMayDoEverything() {
    assertThat(allowed(user(Role.ADMIN, Set.of()))).containsExactlyInAnyOrder(Permission.values());
  }

  @Test
  void aViewerOnlyViews() {
    assertThat(allowed(user(Role.VIEWER, Set.of()))).isEqualTo(union(EVERYONE, VIEWS));
    // Rows left from a time as CUSTOM give nothing
    assertThat(allowed(user(Role.VIEWER, CHOICES))).isEqualTo(union(EVERYONE, VIEWS));
  }

  @Test
  void aCustomUserMayDoOnlyWhatIsChosen() {
    assertThat(allowed(user(Role.CUSTOM, Set.of()))).isEqualTo(EVERYONE);
    assertThat(allowed(user(Role.CUSTOM, CHOICES))).isEqualTo(union(EVERYONE, CHOICES));
    for (Permission one : CHOICES) {
      assertThat(allowed(user(Role.CUSTOM, Set.of(one)))).isEqualTo(union(EVERYONE, Set.of(one)));
      Set<Permission> others = EnumSet.copyOf(CHOICES);
      others.remove(one);
      assertThat(allowed(user(Role.CUSTOM, others))).isEqualTo(union(EVERYONE, others));
    }
  }

  @ParameterizedTest
  @EnumSource(Permission.class)
  void requireRefusesWhatTheUserMayNotDo(Permission permission) {
    CurrentUser user = user(Role.CUSTOM, Set.of(INVOICES_CREATE));
    if (user.can(permission)) {
      user.require(permission);
    } else {
      assertThatThrownBy(() -> user.require(permission)).isInstanceOf(AccessDeniedException.class);
    }
  }

  static CurrentUser user(Role role, Set<Permission> permissions) {
    List<String> keys = permissions.stream().map(Permission::key).toList();
    return new CurrentUser(1L, "sara", "سارة", role, false, keys);
  }

  private static Set<Permission> allowed(CurrentUser user) {
    return Arrays.stream(Permission.values()).filter(user::can).collect(Collectors.toSet());
  }

  private static Set<Permission> union(Set<Permission> some, Set<Permission> more) {
    Set<Permission> all = EnumSet.copyOf(some);
    all.addAll(more);
    return all;
  }
}
