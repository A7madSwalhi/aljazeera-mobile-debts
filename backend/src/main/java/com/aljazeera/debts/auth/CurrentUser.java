package com.aljazeera.debts.auth;

import com.aljazeera.debts.users.Role;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticatedPrincipal;

/**
 * The signed-in user, read from the database for every request, so a change by an ADMIN takes
 * effect at once. In a controller: {@code @AuthenticationPrincipal CurrentUser user}.
 *
 * @param permissions what a CUSTOM user may do, such as CUSTOMERS:view. Empty for the other roles
 */
public record CurrentUser(
    Long id,
    String username,
    String fullName,
    Role role,
    boolean mustChangePassword,
    List<String> permissions)
    implements AuthenticatedPrincipal {

  public boolean can(Permission permission) {
    return switch (permission) {
      case PUBLIC, ANY_USER -> true;
      case ADMIN -> role == Role.ADMIN;
      default ->
          switch (role) {
            case ADMIN -> true;
            case VIEWER -> permission.isView();
            case CUSTOM -> permissions.contains(permission.key());
          };
    };
  }

  /**
   * For a permission that depends on the content of the request, such as a payment with the
   * invoice. The answer is 403 with ACCESS_DENIED. {@link Access} checks all the others.
   */
  public void require(Permission permission) {
    if (!can(permission)) {
      throw new AccessDeniedException("Needs " + permission);
    }
  }

  /** For Spring Security. The API shows the username already. */
  @Override
  @JsonIgnore
  public String getName() {
    return username;
  }
}
