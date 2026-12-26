package com.aljazeera.debts.backup;

import com.aljazeera.debts.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Tells the user that nothing can be saved while a backup is being restored. It is for the message
 * only: the locks of {@link RestoreDatabases#stopSaving} are what stops a change.
 */
@Configuration(proxyBeanMethods = false)
class RestoreInterceptor implements WebMvcConfigurer, HandlerInterceptor {

  private final JdbcTemplate jdbc;

  RestoreInterceptor(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/api/**");
  }

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (!HttpMethod.GET.matches(request.getMethod())
        && !HttpMethod.HEAD.matches(request.getMethod())
        && !Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT pg_try_advisory_xact_lock_shared(" + RestoreDatabases.RESTORING + ")",
                Boolean.class))) {
      throw new ApiException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "RESTORING",
          "تجري الآن استعادة نسخة احتياطية، ولم يُحفظ شيء. انتظر دقائق ثم سجّل الدخول من جديد.");
    }
    return true;
  }
}
