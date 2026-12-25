package com.aljazeera.debts.users;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * What a CUSTOM user may do, as names such as CUSTOMERS:view: the format of the API and of the
 * audit log. The other roles have none, whatever is stored.
 */
@Component
public class UserPermissions {

  private static final String VIEW = ":view";
  private static final String CREATE = ":create";
  private static final String EDIT = ":edit";

  private final UserPermissionRepository permissions;

  UserPermissions(UserPermissionRepository permissions) {
    this.permissions = permissions;
  }

  /** In the order of {@link PermissionResource}, so two equal choices are equal lists. */
  public List<String> namesOf(User user) {
    if (user.getRole() != Role.CUSTOM) {
      return List.of();
    }
    List<String> names = new ArrayList<>();
    for (UserPermission permission : permissions.findByUserId(user.getId())) {
      if (permission.isCanView()) {
        names.add(permission.getResource() + VIEW);
      }
      if (permission.isCanCreate()) {
        names.add(permission.getResource() + CREATE);
      }
      if (permission.isCanEdit()) {
        names.add(permission.getResource() + EDIT);
      }
    }
    return available().filter(names::contains).toList();
  }

  /** Replaces what is stored, so nothing is left from an earlier choice or role. */
  void replace(User user, List<String> names) {
    permissions.deleteByUserId(user.getId());
    for (PermissionResource resource : PermissionResource.values()) {
      if (names.contains(resource + VIEW)) {
        permissions.save(
            new UserPermission(
                user,
                resource,
                true,
                names.contains(resource + CREATE),
                names.contains(resource + EDIT)));
      }
    }
  }

  static boolean areAvailable(Collection<String> names) {
    return available().toList().containsAll(names);
  }

  /** In order and without repetition. Creating and editing include viewing (BR-14). */
  static List<String> normalize(Collection<String> names) {
    return available()
        .filter(name -> names.contains(name) || (name.endsWith(VIEW) && usesSection(names, name)))
        .toList();
  }

  private static boolean usesSection(Collection<String> names, String view) {
    String section = view.substring(0, view.length() - VIEW.length());
    return names.contains(section + CREATE) || names.contains(section + EDIT);
  }

  /** The table of docs/02-requirements/permissions.md. */
  private static Stream<String> available() {
    return Stream.of(PermissionResource.values())
        .flatMap(resource ->
            switch (resource) {
              case REPORTS, AUDIT_LOGS -> Stream.of(resource + VIEW);
              default -> Stream.of(resource + VIEW, resource + CREATE, resource + EDIT);
            });
  }
}
