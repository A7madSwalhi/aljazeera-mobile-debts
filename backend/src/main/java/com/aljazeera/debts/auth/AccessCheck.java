package com.aljazeera.debts.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

/**
 * Checks {@link Access} before the request body is read. {@link SecurityConfiguration} turns the
 * refusal into 403 with ACCESS_DENIED, and has already refused whoever is not signed in.
 */
@Component
class AccessCheck implements HandlerInterceptor, WebMvcConfigurer {

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/api/**");
  }

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    // No endpoint has this address, so the answer is 404
    if (handler instanceof ResourceHttpRequestHandler) {
      return true;
    }
    Access access =
        handler instanceof HandlerMethod method ? method.getMethodAnnotation(Access.class) : null;
    if (access == null) {
      throw new AccessDeniedException("No @Access on " + handler);
    }
    if (access.value() != Permission.PUBLIC) {
      signedInUser().require(access.value());
    }
    return true;
  }

  private static CurrentUser signedInUser() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getPrincipal() instanceof CurrentUser user) {
      return user;
    }
    throw new AccessDeniedException("No signed-in user");
  }
}
