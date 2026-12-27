package com.aljazeera.debts.backup;

import com.aljazeera.debts.audit.AuditLog;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.backup.BackupArchive.Manifest;
import com.aljazeera.debts.backup.RestoreService.Restored;
import com.aljazeera.debts.backup.RestoreService.UnknownOutcomeException;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.common.CommandErrors;
import com.aljazeera.debts.products.ImageStore;
import com.aljazeera.debts.settings.Settings;
import com.aljazeera.debts.users.User;
import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * The command {@code docker compose exec app restore <file>} (S-38). The script
 * backend/docker/restore starts it in a process of its own, beside the server, which goes on
 * running: its connections end at the switch, and the next ones reach the restored data.
 */
public final class RestoreCommand {

  private static final String[] SETTINGS = {
    "--logging.level.root=off",
    // Why pg_dump or pg_restore gave up: one line, without data
    "--logging.level.com.aljazeera.debts.backup.DatabaseDump=error",
    "--spring.datasource.hikari.maximum-pool-size=3",
    "--spring.datasource.hikari.minimum-idle=0",
    "--spring.datasource.hikari.connection-timeout=10000",
    "--spring.jpa.hibernate.ddl-auto=none",
    "--spring.jpa.database=postgresql",
    "--spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false"
  };

  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
  private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
  private static final String UNCHANGED = "\nلم تُستبدل بياناتك الحالية.";
  private static final int LISTED = 20;

  /** One for all the questions: a second reader would miss what the first one read ahead. */
  private static final BufferedReader INPUT =
      new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));

  private RestoreCommand() {}

  public static void main(String[] args) {
    System.exit(run(args));
  }

  private static int run(String[] args) {
    boolean confirmed = args.length == 2 && args[1].equals("--yes");
    boolean onlyOpen = args.length == 2 && args[0].equals("--open");
    if (args.length > 1 && !confirmed && !onlyOpen) {
      return failed("اكتب اسم ملف واحدًا بعد الأمر.");
    }
    SpringApplication application = new SpringApplication(Beans.class);
    application.setWebApplicationType(WebApplicationType.NONE);
    application.setBannerMode(Banner.Mode.OFF);
    try (ConfigurableApplicationContext context = application.run(SETTINGS)) {
      if (args.length == 0) {
        return list(context.getBean(BackupFiles.class));
      }
      String name = onlyOpen ? args[1] : args[0];
      if (onlyOpen || name.endsWith(EncryptedBackup.EXTENSION)) {
        name =
            context
                .getBean(RestoreService.class)
                .open(name, RestoreCommand::password, System.out::println);
      }
      if (onlyOpen) {
        System.out.println("فُتح الملف المشفر:\n" + name);
        return 0;
      }
      Restored restored =
          context
              .getBean(RestoreService.class)
              .restore(name, file -> confirmed || confirm(file), System.out::println);
      if (restored == null) {
        return failed("أُلغيت الاستعادة." + UNCHANGED);
      }
      succeeded(restored);
      return 0;
    } catch (UnknownOutcomeException e) {
      return failed(
          e.getMessage()
              + ".\nالبيانات كاملة: إما القديمة وإما المستعادة. شغّل النظام وافتح سجل العمليات."
              + "\nإذا ظهر فيه \"استعادة نسخة\" بوقت الآن فقد تمت، وإلا فأعد الأمر.");
    } catch (BackupException e) {
      // A message with a command to copy ends without a full stop
      return failed(e.getMessage() + (e.getMessage().contains("\n") ? "" : ".") + UNCHANGED);
    } catch (IOException | SQLException | RuntimeException e) {
      return failed(
          (CommandErrors.isConnectionProblem(e)
                  ? "قاعدة البيانات لا ترد. تأكد أنها تعمل، ثم أعد الأمر:\ndocker compose ps"
                  : "لم يكتمل الأمر بسبب خطأ غير متوقع. أعد المحاولة. نوع الخطأ:\n"
                      + CommandErrors.rootCause(e))
              + UNCHANGED);
    }
  }

  /**
   * Never an argument, which other programs of the computer can see. In a terminal it is not shown
   * while it is typed. scripts/import-backup.sh asks for it itself and sends it as the first line.
   */
  private static String password() {
    Console terminal = System.console();
    if (terminal != null && terminal.isTerminal()) {
      System.out.println("اكتب كلمة سر التشفير ثم اضغط Enter. لا تظهر أثناء الكتابة:");
      char[] typed = terminal.readPassword();
      return typed == null ? "" : new String(typed);
    }
    try {
      String line = INPUT.readLine();
      return line == null ? "" : line;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Typing the day of the file means that it was read. */
  private static boolean confirm(Manifest file) {
    ZonedDateTime made = Instant.parse(file.createdAt()).atZone(ClockConfiguration.ZONE);
    System.out.printf(
        """

        الملف سليم.
        تاريخ النسخة: %s
        الزبائن: %d
        الفواتير: %d
        مجموع الديون: %s دينار

        ستحل هذه النسخة محل كل البيانات الحالية. كل ما سُجل بعد تاريخها لن يظهر في النظام.
        تؤخذ قبل ذلك نسخة من البيانات الحالية.

        للموافقة اكتب يوم النسخة هكذا ثم اضغط Enter، ولأي شيء آخر تُلغى الاستعادة:
        %s
        """,
        MOMENT.format(made),
        file.rows().getOrDefault("customers", 0L),
        file.rows().getOrDefault("invoices", 0L),
        file.totalDebt(),
        DAY.format(made));
    try {
      String answer = INPUT.readLine();
      return answer != null && digits(answer).equals(DAY.format(made));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Arabic digits count too. */
  private static String digits(String typed) {
    return typed
        .strip()
        .codePoints()
        .mapToObj(c ->
            Character.isDigit(c) ? String.valueOf(Character.digit(c, 10)) : Character.toString(c))
        .collect(Collectors.joining());
  }

  private static void succeeded(Restored restored) {
    System.out.printf(
        """

        تمت الاستعادة. البيانات الآن كما كانت في %s.
        مجموع الديون: %s دينار

        سجّل الدخول من جديد على كل الأجهزة، وبكلمات السر التي كانت يوم النسخة.
        إذا أردت الرجوع إلى ما قبل الاستعادة، فالأمر هو:
        docker compose exec app restore %s
        """,
        MOMENT.format(
            Instant.parse(restored.manifest().createdAt()).atZone(ClockConfiguration.ZONE)),
        restored.manifest().totalDebt(),
        restored.previous());
    if (!restored.cleaned()) {
      System.out.println("بقيت البيانات القديمة على القرص، وتُحذف مع الاستعادة التالية.");
    }
  }

  private static int list(BackupFiles files) throws IOException {
    List<String> names = files.names();
    if (names.isEmpty()) {
      return failed("لا توجد نسخ في مجلد النسخ.");
    }
    System.out.println("اكتب بعد الأمر اسم الملف. آخر النسخ الموجودة:");
    names.stream().limit(LISTED).forEach(System.out::println);
    return 1;
  }

  private static int failed(String message) {
    System.err.println(message);
    return 1;
  }

  /**
   * Only what the command needs: no web server, migrations or scheduled work. Not a
   * {@code @Configuration}, which the web application would find and load.
   */
  @ImportAutoConfiguration({
    DataSourceAutoConfiguration.class,
    HibernateJpaAutoConfiguration.class,
    TransactionAutoConfiguration.class
  })
  @EntityScan(basePackageClasses = {User.class, AuditLog.class, Settings.class, Backup.class})
  @EnableJpaRepositories(
      basePackageClasses = {User.class, AuditLog.class, Settings.class, Backup.class})
  @Import({
    ClockConfiguration.class,
    AuditService.class,
    ImageStore.class,
    PostgresServer.class,
    DatabaseDump.class,
    BackupFiles.class,
    BackupService.class,
    RestoreDatabases.class,
    RestoreService.class
  })
  static class Beans {}
}
