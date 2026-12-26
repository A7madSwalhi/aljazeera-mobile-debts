package com.aljazeera.debts.auth;

import com.aljazeera.debts.common.ApiException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Every /api address needs a signed-in user unless it is listed here. The sessions are in
 * PostgreSQL (Spring Session), and {@link SessionUsers} finds the user of each one. What the user
 * may do there is checked by {@link AccessCheck}.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

  private static final int BCRYPT_STRENGTH = 12;

  /**
   * Everything comes from this server (NFR-05), and no other site may show it in a frame. blob: is
   * the photo that the user chose, before it is saved, and data: a small font that the build puts
   * inside the CSS.
   */
  private static final String CONTENT_SECURITY_POLICY =
      "default-src 'self'; img-src 'self' blob:; font-src 'self' data:; object-src 'none';"
          + " base-uri 'none'; form-action 'self'; frame-ancestors 'none'";

  /** Also for {@link ResetAdminCommand}, which runs without the web security. */
  static PasswordEncoder newPasswordEncoder() {
    return new BCryptPasswordEncoder(BCRYPT_STRENGTH);
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return newPasswordEncoder();
  }

  /** The token is kept in the session. Its header is X-CSRF-TOKEN. */
  @Bean
  CsrfTokenRepository csrfTokenRepository() {
    return new HttpSessionCsrfTokenRepository();
  }

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      SessionUsers sessionUsers,
      CsrfTokenRepository csrfTokenRepository,
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
    return http.authorizeHttpRequests(requests ->
            requests
                .requestMatchers(HttpMethod.GET, "/api/setup", "/api/auth/csrf")
                .permitAll()
                .requestMatchers(HttpMethod.POST, "/api/setup", "/api/auth/login")
                .permitAll()
                .requestMatchers("/api/**")
                .authenticated()
                // The pages and their files, and the health check. They hold no data
                .anyRequest()
                .permitAll())
        .securityContext(context -> context.securityContextRepository(sessionUsers))
        .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository))
        // Besides the defaults of Spring Security: nosniff, no frames, and HSTS over HTTPS
        .headers(headers ->
            headers
                .contentSecurityPolicy(policy -> policy.policyDirectives(CONTENT_SECURITY_POLICY))
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.SAME_ORIGIN)))
        // First, so the answer does not depend on what the user may do
        .addFilterBefore(new PasswordChangeFilter(exceptionResolver), AuthorizationFilter.class)
        // The same error format as the controllers, from ApiExceptionHandler
        .exceptionHandling(errors ->
            errors
                .authenticationEntryPoint((request, response, exception) ->
                    exceptionResolver.resolveException(request, response, null, unauthenticated()))
                .accessDeniedHandler((request, response, exception) ->
                    exceptionResolver.resolveException(
                        request,
                        response,
                        null,
                        exception instanceof CsrfException ? invalidCsrf() : forbidden())))
        // Would open a session for every refused request, to return to it after a login form
        .requestCache(AbstractHttpConfigurer::disable)
        // AuthController has the logout, under /api like every other address
        .logout(AbstractHttpConfigurer::disable)
        .build();
  }

  private static ApiException unauthenticated() {
    return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "سجّل الدخول للمتابعة.");
  }

  private static ApiException invalidCsrf() {
    return new ApiException(
        HttpStatus.FORBIDDEN, "CSRF_INVALID", "انتهت صلاحية الطلب. حاول مرة أخرى.");
  }

  private static ApiException forbidden() {
    return new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "لا تملك صلاحية لهذه العملية.");
  }
}
