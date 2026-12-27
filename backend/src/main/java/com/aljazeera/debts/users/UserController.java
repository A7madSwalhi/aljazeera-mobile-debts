package com.aljazeera.debts.users;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The accounts and what each may do (FR-18). A user is deactivated, never deleted. */
@RestController
@RequestMapping("/api/users")
class UserController {

  private final UserService users;

  UserController(UserService users) {
    this.users = users;
  }

  @GetMapping
  @Access(Permission.ADMIN)
  List<UserView> list() {
    return users.list();
  }

  @PostMapping
  @Access(Permission.ADMIN)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void create(@RequestBody UserRequest request, @AuthenticationPrincipal CurrentUser actor) {
    users.create(actor.id(), request);
  }

  @PutMapping("/{id}")
  @Access(Permission.ADMIN)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void update(
      @PathVariable Long id,
      @RequestBody UserRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    users.update(actor.id(), id, request);
  }

  @PostMapping("/{id}/status")
  @Access(Permission.ADMIN)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeStatus(
      @PathVariable Long id,
      @RequestBody StatusRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    users.changeStatus(actor.id(), id, request.active());
  }

  /**
   * @param updatedAt sent back with an edit, to notice one that was saved since
   */
  record UserView(
      Long id,
      String username,
      String fullName,
      Role role,
      boolean active,
      List<String> permissions,
      Instant updatedAt) {}

  record StatusRequest(boolean active) {}
}
