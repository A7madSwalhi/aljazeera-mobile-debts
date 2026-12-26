package com.aljazeera.debts.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.stereotype.Component;

/**
 * Runs pg_dump. The password goes to it in the environment, which only the account of the
 * application can read, and never in the command line, which every process can.
 */
@Component
class DatabaseDump {

  private static final Logger LOG = LoggerFactory.getLogger(DatabaseDump.class);
  private static final String FAILED = "تعذرت قراءة قاعدة البيانات";

  /** A hanging program would otherwise stop all the backups after it. */
  private static final long LIMIT_MINUTES = 60;

  private static final int MAX_LOGGED = 300;

  private final String program;
  private final JdbcConnectionDetails database;

  DatabaseDump(@Value("${app.pg-dump}") String program, JdbcConnectionDetails database) {
    this.program = program;
    this.database = database;
  }

  /** In the custom format of PostgreSQL, for pg_restore. */
  void writeTo(String snapshot, OutputStream out) throws IOException {
    ProcessBuilder builder =
        new ProcessBuilder(
            List.of(
                program,
                "--format=custom",
                "--snapshot=" + snapshot,
                // The table without its rows: whoever has the file must not enter with a session
                "--exclude-table-data=public.spring_session*",
                "--lock-wait-timeout=60s",
                "--no-password"));
    Map<String, String> environment = builder.environment();
    String path = environment.get("PATH");
    environment.clear();
    if (path != null) {
      environment.put("PATH", path);
    }
    environment.putAll(connection());

    Process process = start(builder);
    CompletableFuture<Void> limit =
        CompletableFuture.runAsync(
            process::destroyForcibly,
            CompletableFuture.delayedExecutor(LIMIT_MINUTES, TimeUnit.MINUTES));
    CompletableFuture<String> complaint =
        CompletableFuture.supplyAsync(
            () -> read(process.getErrorStream()), Thread::startVirtualThread);
    try (InputStream dump = process.getInputStream()) {
      process.getOutputStream().close();
      dump.transferTo(out);
      int code = process.waitFor();
      if (code != 0) {
        LOG.error("pg_dump ended with {}: {}", code, complaint.join());
        throw new BackupException(FAILED);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new BackupException("توقف النظام قبل أن تكتمل النسخة", e);
    } finally {
      limit.cancel(false);
      process.destroyForcibly();
    }
  }

  private static Process start(ProcessBuilder builder) throws BackupException {
    try {
      return builder.start();
    } catch (IOException e) {
      LOG.error("pg_dump did not start", e);
      throw new BackupException(FAILED, e);
    }
  }

  /** From an address such as jdbc:postgresql://db:5432/debts. */
  private Map<String, String> connection() {
    URI address = URI.create(database.getJdbcUrl().substring("jdbc:".length()));
    return Map.of(
        "PGHOST", address.getHost(),
        "PGPORT", String.valueOf(address.getPort() < 0 ? 5432 : address.getPort()),
        "PGDATABASE", address.getPath().substring(1),
        "PGUSER", database.getUsername(),
        "PGPASSWORD", database.getPassword(),
        "PGCONNECT_TIMEOUT", "10");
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
