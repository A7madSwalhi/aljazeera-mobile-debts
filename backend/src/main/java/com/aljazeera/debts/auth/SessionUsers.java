package com.aljazeera.debts.auth;

import com.aljazeera.debts.users.PermissionResource;
import com.aljazeera.debts.users.Role;
import com.aljazeera.debts.users.User;
import com.aljazeera.debts.users.UserPermission;
import com.aljazeera.debts.users.UserPermissionRepository;
import com.aljazeera.debts.users.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.stereotype.Component;

/**
 * Connects a session to its user. The session holds only the id and the username, never an object
 * of ours or of Spring Security: those may not be readable after an update of the application.
 */
@Component
class SessionUsers implements SecurityContextRepository {

  private static final String USER_ID = "userId";

  private final UserRepository users;
  private final UserPermissionRepository permissions;

  SessionUsers(UserRepository users, UserPermissionRepository permissions) {
    this.users = users;
    this.permissions = permissions;
  }

  /** The username fills PRINCIPAL_NAME, which finds all the sessions of a user to end them. */
  void attach(User user, HttpSession session) {
    session.setAttribute(USER_ID, user.getId());
    session.setAttribute(
        FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, user.getUsername());
  }

  /** Runs only when a request needs to know its user, so pages and files do not come here. */
  @Override
  public SecurityContext loadContext(HttpRequestResponseHolder holder) {
    SecurityContext context = new SecurityContextImpl();
    HttpSession session = holder.getRequest().getSession(false);
    if (session != null && session.getAttribute(USER_ID) instanceof Long id) {
      users
          .findById(id)
          .filter(User::isActive)
          .map(this::describe)
          .ifPresent(user ->
              context.setAuthentication(
                  UsernamePasswordAuthenticationToken.authenticated(user, null, List.of())));
    }
    return context;
  }

  /** Nothing to save: the login attaches the user to the session itself. */
  @Override
  public void saveContext(
      SecurityContext context, HttpServletRequest request, HttpServletResponse response) {}

  @Override
  public boolean containsContext(HttpServletRequest request) {
    HttpSession session = request.getSession(false);
    return session != null && session.getAttribute(USER_ID) != null;
  }

  private CurrentUser describe(User user) {
    return new CurrentUser(
        user.getId(),
        user.getUsername(),
        user.getFullName(),
        user.getRole(),
        user.isMustChangePassword(),
        user.getRole() == Role.CUSTOM ? permissionsOf(user) : List.of());
  }

  private List<String> permissionsOf(User user) {
    List<String> names = new ArrayList<>();
    permissions.findByUserId(user.getId()).stream()
        .sorted(Comparator.comparing(UserPermission::getResource))
        .forEach(permission -> {
          PermissionResource resource = permission.getResource();
          if (permission.isCanView()) {
            names.add(resource + ":view");
          }
          if (permission.isCanCreate()) {
            names.add(resource + ":create");
          }
          if (permission.isCanEdit()) {
            names.add(resource + ":edit");
          }
        });
    return List.copyOf(names);
  }
}
