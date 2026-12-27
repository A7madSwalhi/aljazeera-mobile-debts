package com.aljazeera.debts.backup;

import com.aljazeera.debts.backup.BackupQueries.Problem;
import com.aljazeera.debts.backup.GoogleClient.Progress;
import com.aljazeera.debts.backup.GoogleClient.RemoteFile;
import com.aljazeera.debts.backup.GoogleClient.Token;
import jakarta.annotation.PreDestroy;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Puts an encrypted copy of the newest backup in Google Drive, and deletes the old ones there
 * (FR-25). It works on finished files in a thread of its own, without a transaction or a lock, so
 * no sale and no backup waits for it.
 */
@Service
class GoogleUploads {

  static final int DAYS_KEPT = 30;

  /** The line may be back soon. */
  static final Duration RETRY_AFTER = Duration.ofMinutes(15);

  /** Needs someone who frees some space. */
  static final Duration RETRY_FULL_AFTER = Duration.ofHours(1);

  private static final Logger LOG = LoggerFactory.getLogger(GoogleUploads.class);

  /** A multiple of 256 KiB, as Google asks. */
  private static final int PART = 1024 * 1024;

  /** One after the other without a new byte in Drive. */
  private static final int INTERRUPTIONS = 5;

  /** Google can forget an unfinished upload, which then starts from its first byte. */
  private static final int STARTS = 3;

  private static final String INSTALLATION = "installation";
  private static final String BACKUP = "backup";
  private static final String CREATED = "createdAt";
  private static final String MD5 = "md5";
  private static final String FOLDER = "folder";

  private final GoogleClient google;
  private final GoogleConnectionFile connections;
  private final BackupService backups;
  private final BackupFiles files;
  private final Clock clock;
  private final Duration pause;
  private final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          Thread.ofPlatform().daemon().name("google-upload").factory());

  private Future<?> current;

  GoogleUploads(
      GoogleClient google,
      GoogleConnectionFile connections,
      BackupService backups,
      BackupFiles files,
      Clock clock,
      @Value("${app.google-pause:1s}") Duration pause) {
    this.google = google;
    this.connections = connections;
    this.backups = backups;
    this.files = files;
    this.clock = clock;
    this.pause = pause;
  }

  // ---- when

  /** Called every minute. Without a connection it only looks for a file on the disk. */
  void startIfDue() {
    GoogleConnection connection = connection();
    if (connection == null || connection.failure() == GoogleProblem.ENDED || isRunning()) {
      return;
    }
    if (connection.failedAt() != null) {
      Duration wait = connection.failure() == GoogleProblem.FULL ? RETRY_FULL_AFTER : RETRY_AFTER;
      Instant now = clock.instant();
      // A failure in the future is from a clock that was wrong
      if (!connection.failedAt().isAfter(now) && connection.failedAt().plus(wait).isAfter(now)) {
        return;
      }
    }
    backups.complete().stream()
        .filter(backup -> backup.getKind() == BackupKind.AUTO)
        .findFirst()
        .filter(backup ->
            connection.uploadedBackupAt() == null
                || backup.getCreatedAt().isAfter(connection.uploadedBackupAt()))
        .ifPresent(this::start);
  }

  /** The newest one of any kind. False if there is none. */
  boolean startNewest() {
    List<Backup> complete = backups.complete();
    if (complete.isEmpty()) {
      return false;
    }
    start(complete.getFirst());
    return true;
  }

  private synchronized void start(Backup backup) {
    if (!isRunning()) {
      current = worker.submit(() -> run(backup));
    }
  }

  synchronized boolean isRunning() {
    return current != null && !current.isDone();
  }

  /** Returns when it ended, or after this time, while it goes on. */
  void await(Duration time) throws InterruptedException {
    Future<?> running;
    synchronized (this) {
      running = current;
    }
    if (running == null) {
      return;
    }
    try {
      running.get(time.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException | CancellationException e) {
      // The state says how it is
    } catch (ExecutionException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Before the connection changes. What it had started writes nothing about it any more. */
  synchronized void cancel() {
    if (current != null) {
      current.cancel(true);
    }
  }

  @PreDestroy
  void stop() {
    worker.shutdownNow();
  }

  // ---- how it goes

  /** Also while its file is damaged: the ADMIN counts on it. */
  boolean isUsed() {
    try {
      return connections.read() != null;
    } catch (IOException e) {
      return true;
    }
  }

  /** Null when all is well, or without a connection. */
  Problem problem(Instant now) {
    GoogleConnection connection;
    try {
      connection = connections.read();
    } catch (IOException e) {
      return Problem.DRIVE_ENDED;
    }
    if (connection == null) {
      return null;
    }
    if (connection.failure() == GoogleProblem.ENDED) {
      return Problem.DRIVE_ENDED;
    }
    if (connection.failure() == GoogleProblem.FULL) {
      return Problem.DRIVE_FULL;
    }
    Instant since =
        connection.uploadedAt() == null || connection.connectedAt().isAfter(connection.uploadedAt())
            ? connection.connectedAt()
            : connection.uploadedAt();
    return since.plus(BackupService.TOO_OLD).isAfter(now) ? null : Problem.DRIVE_LATE;
  }

  private GoogleConnection connection() {
    try {
      return connections.read();
    } catch (IOException e) {
      LOG.warn("The Google connection cannot be read: {}", e.getClass().getSimpleName());
      return null;
    }
  }

  // ---- one upload

  private void run(Backup backup) {
    GoogleConnection connection = connection();
    if (connection == null) {
      return;
    }
    try {
      try {
        upload(connection, backup);
        connections.update(
            connection.installation(),
            state -> state.uploaded(backup.getCreatedAt(), clock.instant()));
        LOG.info("The backup {} is in Google Drive", backup.getFileName());
      } catch (GoogleException e) {
        // No cause: nothing of the request may reach the log
        LOG.warn(
            "The backup {} did not reach Google Drive: {}", backup.getFileName(), e.getMessage());
        fail(connection, e.problem());
      } catch (IOException | RuntimeException e) {
        LOG.warn("The backup {} could not be prepared for Google Drive", backup.getFileName(), e);
        fail(connection, GoogleProblem.LOCAL);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (IOException e) {
      LOG.error("The state of the Google connection was not saved", e);
    }
  }

  private void fail(GoogleConnection connection, GoogleProblem problem)
      throws IOException, InterruptedException {
    if (Thread.interrupted()) {
      throw new InterruptedException();
    }
    connections.update(connection.installation(), state -> state.failed(problem, clock.instant()));
  }

  private void upload(GoogleConnection connection, Backup backup)
      throws IOException, InterruptedException {
    Access access = new Access(connection);
    String name = backup.getFileName();
    List<RemoteFile> ours = ours(connection, access);
    // Also after a stop between the last byte and our note of it
    if (ours.stream()
        .noneMatch(file -> isComplete(file) && name.equals(file.properties().get(BACKUP)))) {
      Path source = files.resolve(name);
      // What leaves the computer must be usable
      BackupArchive.verify(source);
      Path encrypted = files.scratch("google-upload");
      try {
        String md5 = encrypt(source, encrypted, connection.key());
        send(connection, access, backup, encrypted, md5);
      } finally {
        Files.deleteIfExists(encrypted);
      }
      ours = ours(connection, access);
    }
    deleteUnneeded(ours, access);
  }

  private String encrypt(Path source, Path target, EncryptedBackup.Key key) throws IOException {
    MessageDigest md5 = md5();
    try (InputStream in = new BufferedInputStream(Files.newInputStream(source));
        OutputStream out = new DigestOutputStream(files.openScratch(target), md5)) {
      EncryptedBackup.encrypt(in, out, key);
    }
    return HexFormat.of().formatHex(md5.digest());
  }

  /** The only sum that Google calculates. It finds damage, and the encryption finds changes. */
  private static MessageDigest md5() {
    try {
      return MessageDigest.getInstance("MD5");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private void send(
      GoogleConnection connection, Access access, Backup backup, Path encrypted, String md5)
      throws IOException, InterruptedException {
    Map<String, String> properties =
        Map.of(
            INSTALLATION,
            connection.installation(),
            BACKUP,
            backup.getFileName(),
            CREATED,
            backup.getCreatedAt().toString(),
            MD5,
            md5);
    String folder = folder(connection, access);
    String name = backup.getFileName() + EncryptedBackup.EXTENSION;
    long size = Files.size(encrypted);
    String id = null;
    for (int start = 1; id == null; start++) {
      URI address = google.startUpload(access.token(), name, folder, size, properties);
      try {
        id = sendParts(address, encrypted, size);
      } catch (GoogleException e) {
        // 404 and 410 say that the upload is forgotten
        if (start == STARTS || (e.status() != 404 && e.status() != 410)) {
          throw e;
        }
      }
    }
    RemoteFile arrived = google.file(access.token(), id);
    if (arrived.size() != size || !arrived.md5().equals(md5)) {
      google.delete(access.token(), id);
      throw new GoogleException(GoogleProblem.INCOMPLETE, 200, "size or md5");
    }
  }

  /** Goes on after an interruption where Google says that it stopped. */
  private String sendParts(URI address, Path encrypted, long size)
      throws IOException, InterruptedException {
    byte[] part = new byte[PART];
    long received = 0;
    int interruptions = 0;
    boolean unsure = false;
    try (RandomAccessFile file = new RandomAccessFile(encrypted.toFile(), "r")) {
      while (true) {
        try {
          Progress progress;
          if (unsure) {
            progress = google.ask(address, size);
            unsure = false;
          } else {
            int length = (int) Math.min(PART, size - received);
            file.seek(received);
            file.readFully(part, 0, length);
            progress = google.sendPart(address, part, length, received, size);
          }
          if (progress.id() != null) {
            return progress.id();
          }
          if (progress.received() > received) {
            interruptions = 0;
          } else if (++interruptions >= INTERRUPTIONS) {
            throw new GoogleException(GoogleProblem.INCOMPLETE, 308, "no progress");
          }
          received = progress.received();
          if (received >= size) {
            // All is there, and the answer with the number is still missing
            unsure = true;
          }
        } catch (GoogleException e) {
          boolean mayPass =
              e.problem() == GoogleProblem.UNREACHABLE || e.problem() == GoogleProblem.BUSY;
          if (!mayPass || ++interruptions >= INTERRUPTIONS) {
            throw e;
          }
          Thread.sleep(pause.multipliedBy(1L << interruptions));
          unsure = true;
        }
      }
    }
  }

  // ---- what is there

  private List<RemoteFile> ours(GoogleConnection connection, Access access)
      throws IOException, InterruptedException {
    return google
        .find(
            access.token(),
            marked(connection) + " and mimeType != 'application/vnd.google-apps.folder'")
        .stream()
        // Google looked already. Nothing is deleted on its word alone
        .filter(file -> connection.installation().equals(file.properties().get(INSTALLATION)))
        .filter(file -> file.properties().containsKey(BACKUP))
        .toList();
  }

  private static String marked(GoogleConnection connection) {
    return "appProperties has { key='%s' and value='%s' } and trashed = false"
        .formatted(INSTALLATION, connection.installation());
  }

  private static boolean isComplete(RemoteFile file) {
    return !file.md5().isEmpty() && file.md5().equals(file.properties().get(MD5));
  }

  private String folder(GoogleConnection connection, Access access)
      throws IOException, InterruptedException {
    List<RemoteFile> folders =
        google.find(
            access.token(),
            marked(connection) + " and mimeType = 'application/vnd.google-apps.folder'");
    if (!folders.isEmpty()) {
      return folders.getFirst().id();
    }
    return google.createFolder(
        access.token(),
        "نسخ نظام الديون " + connection.installation().substring(0, 4),
        Map.of(INSTALLATION, connection.installation(), FOLDER, "true"));
  }

  /** The copy of today is safe. If this fails, the next upload tries again. */
  private void deleteUnneeded(List<RemoteFile> ours, Access access) throws InterruptedException {
    List<RemoteFile> newestFirst =
        ours.stream()
            .filter(GoogleUploads::isComplete)
            .filter(file -> createdAt(file) != null)
            .sorted(Comparator.comparing(GoogleUploads::createdAt).reversed())
            .toList();
    // A stopped upload can still arrive after its backup was sent again: one of the two is enough
    Set<String> names = new HashSet<>();
    List<RemoteFile> unneeded =
        new ArrayList<>(
            newestFirst.stream()
                .filter(file -> !names.add(file.properties().get(BACKUP)))
                .toList());
    List<RemoteFile> single =
        newestFirst.stream().filter(file -> !unneeded.contains(file)).toList();
    unneeded.addAll(BackupRetention.unneeded(single, GoogleUploads::createdAt, DAYS_KEPT));
    try {
      for (RemoteFile file : unneeded) {
        google.delete(access.token(), file.id());
      }
    } catch (IOException e) {
      LOG.warn("The old copies in Google Drive were not deleted: {}", e.getMessage());
    }
  }

  private static Instant createdAt(RemoteFile file) {
    try {
      return Instant.parse(file.properties().getOrDefault(CREATED, ""));
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /** The short permission, which an upload over a slow line outlives. */
  private final class Access {

    private final GoogleConnection connection;
    private String token;
    private Instant until;

    Access(GoogleConnection connection) {
      this.connection = connection;
    }

    String token() throws IOException, InterruptedException {
      if (token == null || !clock.instant().isBefore(until)) {
        Token fresh = google.refresh(connection);
        token = fresh.access();
        until = clock.instant().plusSeconds(Math.max(0, fresh.expiresIn() - 60));
      }
      return token;
    }
  }
}
