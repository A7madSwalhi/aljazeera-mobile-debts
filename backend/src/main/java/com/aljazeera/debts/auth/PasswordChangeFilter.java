package com.aljazeera.debts.auth;

import com.aljazeera.debts.common.ApiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * A user with a temporary password reaches only what is needed to change it or to leave. Every
 * other /api address is refused, so a new endpoint is covered without a line here.
 */
class PasswordChangeFilter extends OncePerRequestFilter {

  private static final RequestMatcher API = path(null, "/api/**");
  private static final RequestMatcher ALLOWED =
      new OrRequestMatcher(
          path(HttpMethod.GET, "/api/auth/csrf"),
          path(HttpMethod.GET, "/api/auth/me"),
          path(HttpMethod.POST, "/api/auth/password"),
          path(HttpMethod.POST, "/api/auth/logout"));

  private final HandlerExceptionResolver exceptionResolver;

  PasswordChangeFilter(HandlerExceptionResolver exceptionResolver) {
    this.exceptionResolver = exceptionResolver;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !API.matches(request) || ALLOWED.matches(request);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null
        && authentication.getPrincipal() instanceof CurrentUser user
        && user.mustChangePassword()) {
      exceptionResolver.resolveException(request, response, null, passwordChangeRequired());
      return;
    }
    chain.doFilter(request, response);
  }

  private static ApiException passwordChangeRequired() {
    return new ApiException(
        HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED", "غيّر كلمة السر المؤقتة للمتابعة.");
  }

  private static RequestMatcher path(HttpMethod method, String pattern) {
    return PathPatternRequestMatcher.withDefaults().matcher(method, pattern);
  }
}
