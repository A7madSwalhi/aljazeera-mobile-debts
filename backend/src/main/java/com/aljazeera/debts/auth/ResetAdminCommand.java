package com.aljazeera.debts.auth;

import com.aljazeera.debts.audit.AuditLog;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.auth.ResetAdminService.RefusedException;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.users.User;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The command {@code docker compose exec app reset-admin <username>} (S-12). The script
 * backend/docker/reset-admin starts it in a process of its own, beside the server. The temporary
 * password goes to the terminal only, so nothing here is logged.
 */
public final class ResetAdminCommand {

  private static final String[] SETTINGS = {
    "--logging.level.root=off",
    "--spring.datasource.hikari.maximum-pool-size=1",
    "--spring.datasource.hikari.connection-timeout=10000",
    // A database that accepts the connection and then says nothing must not hang the terminal
    "--spring.datasource.hikari.data-source-properties.loginTimeout=10",
    "--spring.datasource.hikari.data-source-properties.socketTimeout=20",
    // The server has checked the schema. The first connection is then the first query, and a
    // database that does not answer gives a clear error
    "--spring.jpa.hibernate.ddl-auto=none",
    "--spring.jpa.database=postgresql",
    "--spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false"
  };

  private ResetAdminCommand() {}

  public static void main(String[] args) {
    System.exit(run(args));
  }

  private static int run(String[] args) {
    if (args.length != 1 || args[0].isBlank()) {
      return failed(
          "اكتب اسم مستخدم واحدًا بعد الأمر، مثل:\ndocker compose exec app reset-admin ahmad");
    }
    SpringApplication application = new SpringApplication(Beans.class);
    application.setWebApplicationType(WebApplicationType.NONE);
    application.setBannerMode(Banner.Mode.OFF);
    // The typed name is not among the arguments of Spring, where --name=value changes a setting
    try (ConfigurableApplicationContext context = application.run(SETTINGS)) {
      String password = context.getBean(ResetAdminService.class).reset(args[0]);
      // Alone on its line: Arabic beside it could change the order in which it is shown
      System.out.printf(
          """
          كلمة السر المؤقتة:

          %s

          تظهر هذه المرة فقط. سجّل الدخول بها، ثم اختر كلمة سر جديدة.
          الحساب غير مقفل الآن، وانتهت جلساته على كل الأجهزة.
          """,
          password);
      return 0;
    } catch (RefusedException e) {
      return failed(e.getMessage());
    } catch (RuntimeException e) {
      return failed(
          isConnectionProblem(e)
              ? "قاعدة البيانات لا ترد. تأكد أنها تعمل، ثم أعد الأمر:\ndocker compose ps"
              : "لم يكتمل الأمر بسبب خطأ غير متوقع. أعد المحاولة. نوع الخطأ:\n" + rootCause(e));
    }
  }

  private static int failed(String message) {
    System.err.println(message);
    return 1;
  }

  /** SQLSTATE class 08 is a connection that failed. The other type is the timeout of the pool. */
  private static boolean isConnectionProblem(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLTransientConnectionException
          || cause instanceof SQLException sql
              && sql.getSQLState() != null
              && sql.getSQLState().startsWith("08")) {
        return true;
      }
    }
    return false;
  }

  /** Only its type: a message may contain values. */
  private static String rootCause(Throwable error) {
    Throwable cause = error;
    while (cause.getCause() != null) {
      cause = cause.getCause();
    }
    return cause.getClass().getName();
  }

  /**
   * Only what the command needs: no web server, migrations or scheduled work. Not a
   * {@code @Configuration}, which the web application would find and load.
   */
  @ImportAutoConfiguration({
    DataSourceAutoConfiguration.class,
    JdbcTemplateAutoConfiguration.class,
    HibernateJpaAutoConfiguration.class,
    TransactionAutoConfiguration.class
  })
  @EntityScan(basePackageClasses = {User.class, AuditLog.class})
  @EnableJpaRepositories(basePackageClasses = {User.class, AuditLog.class})
  @Import({
    ClockConfiguration.class,
    AuditService.class,
    UserSessions.class,
    ResetAdminService.class
  })
  static class Beans {

    @Bean
    PasswordEncoder passwordEncoder() {
      return SecurityConfiguration.newPasswordEncoder();
    }

    /**
     * Spring Boot creates one for a web application only. With this template the sessions end in
     * the transaction of the reset, and without the cleanup nothing is scheduled.
     */
    @Bean
    JdbcIndexedSessionRepository sessionRepository(
        JdbcTemplate jdbc, TransactionTemplate transaction) {
      JdbcIndexedSessionRepository sessions = new JdbcIndexedSessionRepository(jdbc, transaction);
      sessions.setCleanupCron(Scheduled.CRON_DISABLED);
      return sessions;
    }
  }
}
