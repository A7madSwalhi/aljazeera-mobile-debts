package com.aljazeera.debts.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Runs pg_dump and pg_restore. The password goes to them in the environment, which only the account
 * of the application can read, and never in the command line, which every process can.
 */
@Component
class DatabaseDump {

  private static final Logger LOG = LoggerFactory.getLogger(DatabaseDump.class);

  /** A hanging program would otherwise stop all the backups after it. */
  private static final long LIMIT_MINUTES = 60;

  private static final int MAX_LOGGED = 300;

  private final String dumpProgram;
  private final String restoreProgram;
  private final PostgresServer server;

  DatabaseDump(
      @Value("${app.pg-dump}") String dumpProgram,
      @Value("${app.pg-restore}") String restoreProgram,
      PostgresServer server) {
    this.dumpProgram = dumpProgram;
    this.restoreProgram = restoreProgram;
    this.server = server;
  }

  /** In the custom format of PostgreSQL, for pg_restore. */
  void writeTo(String snapshot, OutputStream out) throws IOException {
    run(
        List.of(
            dumpProgram,
            "--format=custom",
            "--snapshot=" + snapshot,
            // The table without its rows: whoever has the file must not enter with a session
            "--exclude-table-data=public.spring_session*",
            "--lock-wait-timeout=60s",
            "--no-password"),
        server.database(),
        "تعذرت قراءة قاعدة البيانات",
        process -> {
          process.getOutputStream().close();
          try (InputStream dump = process.getInputStream()) {
            dump.transferTo(out);
          }
        });
  }

  /** Into an empty database, which is of no use if this fails. */
  void restore(BackupArchive.Source dump, String database) throws IOException {
    AtomicReference<IOException> broken = new AtomicReference<>();
    run(
        List.of(
            restoreProgram,
            "--dbname=" + database,
            "--exit-on-error",
            "--no-owner",
            "--no-privileges",
            "--no-password"),
        database,
        "تعذرت قراءة قاعدة البيانات التي في الملف",
        process -> {
          try (OutputStream in = process.getOutputStream()) {
            dump.writeTo(in);
          } catch (BackupException e) {
            throw e;
          } catch (IOException e) {
            // A program that gives up closes its input. What it says is the better reason
            broken.set(e);
          }
          process.getInputStream().transferTo(OutputStream.nullOutputStream());
        });
    if (broken.get() != null) {
      throw broken.get();
    }
  }

  @FunctionalInterface
  private interface Exchange {
    void with(Process process) throws IOException;
  }

  private void run(List<String> command, String database, String failure, Exchange exchange)
      throws IOException {
    ProcessBuilder builder = new ProcessBuilder(command);
    Map<String, String> environment = builder.environment();
    String path = environment.get("PATH");
    environment.clear();
    if (path != null) {
      environment.put("PATH", path);
    }
    environment.putAll(server.environment(database));

    Process process = start(builder, failure);
    CompletableFuture<Void> limit =
        CompletableFuture.runAsync(
            process::destroyForcibly,
            CompletableFuture.delayedExecutor(LIMIT_MINUTES, TimeUnit.MINUTES));
    CompletableFuture<String> complaint =
        CompletableFuture.supplyAsync(
            () -> read(process.getErrorStream()), Thread::startVirtualThread);
    try {
      exchange.with(process);
      int code = process.waitFor();
      if (code != 0) {
        LOG.error("{} ended with {}: {}", command.getFirst(), code, complaint.join());
        throw new BackupException(failure);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new BackupException("توقف النظام قبل أن تكتمل النسخة", e);
    } finally {
      limit.cancel(false);
      process.destroyForcibly();
    }
  }

  private static Process start(ProcessBuilder builder, String failure) throws BackupException {
    try {
      return builder.start();
    } catch (IOException e) {
      LOG.error("{} did not start", builder.command().getFirst(), e);
      throw new BackupException(failure, e);
    }
  }

  /** All of it, or the program would wait. Only the first line is kept: the rest may quote rows. */
  private static String read(InputStream errors) {
    try (errors) {
      String start = new String(errors.readNBytes(MAX_LOGGED), StandardCharsets.UTF_8);
      errors.transferTo(OutputStream.nullOutputStream());
      return start.lines().findFirst().orElse("");
    } catch (IOException e) {
      return "";
    }
  }
}
