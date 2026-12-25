package com.aljazeera.debts.auth;

import com.aljazeera.debts.users.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {

  private final LoginService loginService;
  private final PasswordService passwordService;
  private final SessionUsers sessionUsers;
  private final CsrfTokenRepository csrfTokens;

  AuthController(
      LoginService loginService,
      PasswordService passwordService,
      SessionUsers sessionUsers,
      CsrfTokenRepository csrfTokens) {
    this.loginService = loginService;
    this.passwordService = passwordService;
    this.sessionUsers = sessionUsers;
    this.csrfTokens = csrfTokens;
  }

  @PostMapping("/login")
  @Access(Permission.PUBLIC)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void login(
      @RequestBody LoginRequest login, HttpServletRequest request, HttpServletResponse response) {
    User user = loginService.login(login);
    // A new session and not only a new id, so nothing from before the login stays in it
    HttpSession before = request.getSession(false);
    if (before != null) {
      before.invalidate();
    }
    sessionUsers.attach(user, request.getSession(true));
    // Created now, or two pages asking for the first token at once would each get a different one
    csrfTokens.saveToken(csrfTokens.generateToken(request), request, response);
  }

  @PostMapping("/logout")
  @Access(Permission.ANY_USER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void logout(HttpSession session) {
    session.invalidate();
  }

  @PostMapping("/password")
  @Access(Permission.ANY_USER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changePassword(
      @AuthenticationPrincipal CurrentUser user,
      @RequestBody PasswordChangeRequest change,
      HttpServletRequest request) {
    passwordService.change(user.id(), request.getSession().getId(), change);
    // Someone who knew the old id is out too. The CSRF token stays with the session
    request.changeSessionId();
  }

  @GetMapping("/me")
  @Access(Permission.ANY_USER)
  CurrentUser me(@AuthenticationPrincipal CurrentUser user) {
    return user;
  }
}
