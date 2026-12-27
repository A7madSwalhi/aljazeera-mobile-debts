package com.aljazeera.debts.backup;

import com.aljazeera.debts.audit.AuditAction;
import com.aljazeera.debts.audit.AuditActor;
import com.aljazeera.debts.audit.AuditEntityType;
import com.aljazeera.debts.audit.AuditService;
import com.aljazeera.debts.audit.AuditValues;
import com.aljazeera.debts.backup.GoogleClient.Code;
import com.aljazeera.debts.backup.GoogleClient.Token;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.FieldErrors;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Connects the backups to a Google account and ends that (FR-25). Until the ADMIN has confirmed
 * that the password is saved, everything is only in memory: a restart or another start forgets it.
 */
@Service
class GoogleConnections {

  private static final Logger LOG = LoggerFactory.getLogger(GoogleConnections.class);

  private static final Pattern CLIENT_ID =
      Pattern.compile("[0-9]+-[a-z0-9]+\\.apps\\.googleusercontent\\.com");

  private static final Pattern CLIENT_SECRET = Pattern.compile("[A-Za-z0-9_-]{10,200}");

  /** To write the password down. */
  private static final Duration TIME_TO_SAVE = Duration.ofHours(1);

  private static final String GOOGLE_PAGE = "https://www.google.com/device";

  enum State {
    NONE,
    /** Waits for the code to be typed at Google. */
    CODE,
    /** Waits for the ADMIN to save the password. */
    PASSWORD,
    CONNECTED
  }

  /**
   * @param problem as in the warning on every page, null when all is well
   * @param failure why the last upload failed, also when it is too early for a warning
   * @param uploadedBackupAt when the newest backup in Drive was made. Null before the first one,
   *     and until the next upload after connecting again
   * @param code with the state CODE
   * @param password once, in the answer to the check that Google approved
   */
  record View(
      State state,
      String account,
      Instant connectedAt,
      Instant uploadedAt,
      Instant uploadedBackupAt,
      boolean uploading,
      BackupQueries.Problem problem,
      String failure,
      CodeView code,
      String password) {}

  record CodeView(String userCode, String address, Instant expiresAt) {}

  /**
   * @param actorId the only one who can go on with it
   * @param token null until Google approved
   */
  private record Pending(
      Long actorId,
      String clientId,
      String clientSecret,
      Code code,
      Instant expiresAt,
      Token token,
      String account,
      String password) {

    @Override
    public String toString() {
      return "Pending";
    }
  }

  private final GoogleClient google;
  private final GoogleConnectionFile connections;
  private final GoogleUploads uploads;
  private final AuditService auditService;
  private final TransactionTemplate transaction;
  private final Clock clock;

  private volatile Pending pending;
  private Duration interval = Duration.ZERO;
  private long askedAt;

  GoogleConnections(
      GoogleClient google,
      GoogleConnectionFile connections,
      GoogleUploads uploads,
      AuditService auditService,
      TransactionTemplate transaction,
      Clock clock) {
    this.google = google;
    this.connections = connections;
    this.uploads = uploads;
    this.auditService = auditService;
    this.transaction = transaction;
    this.clock = clock;
  }

  // ---- how it is

  View view(Long actorId) {
    return view(actorId, null);
  }

  private View view(Long actorId, String password) {
    Pending mine = pending;
    if (mine != null && (!mine.actorId().equals(actorId) || isOver(mine))) {
      mine = null;
    }
    GoogleConnection connection = readable();
    State state =
        mine != null
            ? mine.token() == null ? State.CODE : State.PASSWORD
            : connection != null ? State.CONNECTED : State.NONE;
    return new View(
        state,
        connection == null ? null : connection.account(),
        connection == null ? null : connection.connectedAt(),
        connection == null ? null : connection.uploadedAt(),
        connection == null ? null : connection.uploadedBackupAt(),
        uploads.isRunning(),
        uploads.problem(clock.instant()),
        connection == null || connection.failure() == null ? null : connection.failure().text(),
        state == State.CODE
            ? new CodeView(mine.code().userCode(), address(mine.code()), mine.expiresAt())
            : null,
        password);
  }

  /** A link that the ADMIN opens. */
  private static String address(Code code) {
    return code.address().startsWith("https://") ? code.address() : GOOGLE_PAGE;
  }

  private boolean isOver(Pending started) {
    return !clock.instant().isBefore(started.expiresAt());
  }

  /** Null for a damaged file too: then only a new connection helps. */
  private GoogleConnection readable() {
    try {
      return connections.read();
    } catch (IOException e) {
      LOG.warn("The Google connection cannot be read: {}", e.getClass().getSimpleName());
      return null;
    }
  }

  // ---- connecting

  /** Both are empty to connect again with those that are saved. */
  synchronized View start(Long actorId, String typedId, String typedSecret) {
    String clientId = typedId == null ? "" : typedId.strip();
    String clientSecret = typedSecret == null ? "" : typedSecret.strip();
    GoogleConnection saved = readable();
    if (clientId.isEmpty() && clientSecret.isEmpty() && saved != null) {
      clientId = saved.clientId();
      clientSecret = saved.clientSecret();
    }
    new FieldErrors()
        .add(
            "clientId",
            error(
                CLIENT_ID,
                clientId,
                "انسخ الـ Client ID كاملًا، وآخره ‎.apps.googleusercontent.com"))
        .add("clientSecret", error(CLIENT_SECRET, clientSecret, "انسخ الـ Client secret كاملًا"))
        .throwIfAny();
    pending = null;
    Code code;
    try {
      code = google.requestCode(clientId);
    } catch (GoogleException e) {
      throw refused(e);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    } catch (InterruptedException e) {
      throw interrupted();
    }
    interval = Duration.ofSeconds(code.interval());
    askedAt = System.nanoTime();
    pending =
        new Pending(
            actorId,
            clientId,
            clientSecret,
            code,
            clock.instant().plusSeconds(code.expiresIn()),
            null,
            null,
            null);
    return view(actorId);
  }

  private static Optional<String> error(Pattern pattern, String value, String message) {
    return pattern.matcher(value).matches() ? Optional.empty() : Optional.of(message);
  }

  /**
   * Asks Google once whether the code was approved. The first time that it was, with the password.
   */
  synchronized View check(Long actorId) {
    Pending started = mine(actorId);
    if (started.token() != null) {
      throw over();
    }
    Token token;
    String account;
    try {
      // Google refuses who asks too often
      long early = interval.toNanos() - (System.nanoTime() - askedAt);
      if (early > 0) {
        Thread.sleep(Duration.ofNanos(early));
      }
      askedAt = System.nanoTime();
      token =
          google.redeem(started.clientId(), started.clientSecret(), started.code().deviceCode());
      // The user can approve and still take the tick away from the files
      if (!List.of(token.scope().split(" ")).contains(GoogleClient.SCOPE)) {
        pending = null;
        throw new ApiException(
            HttpStatus.CONFLICT,
            "GOOGLE_REFUSED",
            "لم يُسمح للنظام بحفظ الملفات. ابدأ من جديد، وعلّم مربع Google Drive في صفحة Google.");
      }
      account = google.account(token.access());
    } catch (GoogleException e) {
      return notYet(actorId, e);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    } catch (InterruptedException e) {
      throw interrupted();
    }

    GoogleConnection saved = readable();
    if (saved != null) {
      save(
          actorId,
          saved.renewed(
              started.clientId(),
              started.clientSecret(),
              token.refresh(),
              account,
              clock.instant()));
      return view(actorId);
    }
    String password = EncryptedBackup.randomPassword();
    pending =
        new Pending(
            actorId,
            started.clientId(),
            started.clientSecret(),
            started.code(),
            clock.instant().plus(TIME_TO_SAVE),
            token,
            account,
            password);
    return view(actorId, password);
  }

  private View notYet(Long actorId, GoogleException e) {
    switch (e.reason()) {
      case "authorization_pending" -> {
        return view(actorId);
      }
      case "slow_down" -> {
        interval = interval.plusSeconds(5);
        return view(actorId);
      }
      case "access_denied" -> {
        pending = null;
        throw new ApiException(
            HttpStatus.CONFLICT, "GOOGLE_REFUSED", "رُفض الربط في صفحة Google. لم يتغير شيء.");
      }
      case "invalid_grant", "expired_token" -> {
        pending = null;
        throw over();
      }
      default -> {
        if (e.problem() != GoogleProblem.UNREACHABLE && e.problem() != GoogleProblem.BUSY) {
          pending = null;
        }
        throw refused(e);
      }
    }
  }

  /** The ADMIN has the password. From now on the copies go to Drive. */
  synchronized View confirm(Long actorId) {
    Pending started = mine(actorId);
    if (started.token() == null) {
      throw over();
    }
    save(
        actorId,
        new GoogleConnection(
            UUID.randomUUID().toString(),
            started.clientId(),
            started.clientSecret(),
            started.token().refresh(),
            started.account(),
            clock.instant(),
            EncryptedBackup.newKey(started.password()),
            null,
            null,
            null,
            null));
    return view(actorId);
  }

  private Pending mine(Long actorId) {
    Pending started = pending;
    if (started == null || !started.actorId().equals(actorId) || isOver(started)) {
      throw over();
    }
    return started;
  }

  /** With its line in the audit log, or not at all. */
  private void save(Long actorId, GoogleConnection connection) {
    uploads.cancel();
    replace(
        connection,
        () ->
            auditService.record(
                AuditActor.user(actorId),
                AuditAction.CONNECT,
                AuditEntityType.GOOGLE_DRIVE,
                null,
                AuditValues.none(),
                AuditValues.of("googleAccount", connection.account())));
    pending = null;
    uploads.startNewest();
  }

  /** Forgets a start that is not finished, or ends the connection. The files in Drive stay. */
  synchronized View end(Long actorId) {
    boolean onlyStarted = pending != null && pending.actorId().equals(actorId) && !isOver(pending);
    pending = null;
    if (!onlyStarted && uploads.isUsed()) {
      GoogleConnection saved = readable();
      uploads.cancel();
      replace(
          null,
          () ->
              auditService.record(
                  AuditActor.user(actorId),
                  AuditAction.DISCONNECT,
                  AuditEntityType.GOOGLE_DRIVE,
                  null,
                  saved == null
                      ? AuditValues.none()
                      : AuditValues.of("googleAccount", saved.account()),
                  AuditValues.none()));
    }
    return view(actorId);
  }

  /** The file last, and back as it was if the line in the log is not saved after all. */
  private void replace(GoogleConnection connection, Runnable audit) {
    GoogleConnection before = readable();
    try {
      transaction.executeWithoutResult(_ -> {
        audit.run();
        write(connection);
      });
    } catch (RuntimeException e) {
      write(before);
      throw e;
    }
  }

  private void write(GoogleConnection connection) {
    try {
      if (connection == null) {
        connections.delete();
      } else {
        connections.write(connection);
      }
    } catch (IOException e) {
      LOG.error("The Google connection was not saved: {}", e.getClass().getSimpleName());
      throw new ApiException(
          HttpStatus.INTERNAL_SERVER_ERROR,
          "GOOGLE_NOT_SAVED",
          "تعذر حفظ الربط على هذا الجهاز. راجع المساحة الفارغة ثم حاول مرة أخرى.");
    }
  }

  // ---- refusals

  private static ApiException refused(GoogleException e) {
    LOG.warn("Google refused the connection: {}", e.getMessage());
    return switch (e.problem()) {
      case ENDED ->
          new ApiException(
              HttpStatus.CONFLICT,
              "GOOGLE_CLIENT_REFUSED",
              "لم تقبل Google الـ Client ID أو الـ secret. تأكد منهما، وأن نوعهما"
                  + " TVs and Limited Input devices.");
      case DRIVE_OFF ->
          new ApiException(
              HttpStatus.CONFLICT,
              "GOOGLE_DRIVE_OFF",
              e.problem().text() + ". فعّلها كما في الدليل، ثم ابدأ من جديد.");
      default ->
          new ApiException(
              HttpStatus.BAD_GATEWAY,
              "GOOGLE_UNAVAILABLE",
              e.problem().text() + ". حاول مرة أخرى بعد قليل.");
    };
  }

  private static ApiException over() {
    return new ApiException(
        HttpStatus.CONFLICT, "GOOGLE_CODE_OVER", "انتهى وقت الرمز أو بدأ ربط آخر. ابدأ من جديد.");
  }

  private static ApiException interrupted() {
    Thread.currentThread().interrupt();
    return new ApiException(
        HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_UNAVAILABLE", "يتوقف النظام الآن. حاول بعد قليل.");
  }
}
