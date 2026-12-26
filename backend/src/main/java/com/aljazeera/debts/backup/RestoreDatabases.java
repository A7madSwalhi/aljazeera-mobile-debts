package com.aljazeera.debts.backup;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * The databases of a restore. The new data is prepared in a database beside the live one, and takes
 * its place by two renames in one transaction. Whatever dies and whenever, PostgreSQL shows either
 * the old database or the new one under the name that the application uses.
 *
 * <p>Only in the command, and not a bean of the web application.
 */
class RestoreDatabases {

  /** Lets a request know, in {@link RestoreInterceptor}. */
  static final String RESTORING = "38, 1";

  /** Advisory locks belong to one database, and this one stays the same through the renames. */
  private static final String MAINTENANCE = "postgres";

  private final PostgresServer server;

  RestoreDatabases(PostgresServer server) {
    this.server = server;
  }

  /** The database that is being prepared. Nothing else uses it. */
  String prepared() {
    return server.database() + "_restoring";
  }

  /** The old data between the switch and its deletion. */
  private String replaced() {
    return server.database() + "_replaced";
  }

  /** Only one restore at a time. Empty while another one runs. */
  Optional<Connection> begin() throws SQLException {
    Connection connection = server.connect(MAINTENANCE);
    try {
      if (bool(connection, "SELECT pg_try_advisory_lock(" + RESTORING + ")")) {
        return Optional.of(connection);
      }
    } catch (SQLException | RuntimeException e) {
      connection.close();
      throw e;
    }
    connection.close();
    return Optional.empty();
  }

  /**
   * From now on nothing can be saved in the shop, until the connection ends: with the switch, a
   * failure, or the death of this process. Reading goes on. The tables of a backup stay open for
   * the one that comes next, see {@link #closeAll}.
   */
  Connection stopSaving() throws SQLException {
    Connection guard = server.connect(server.database());
    try {
      guard.setAutoCommit(false);
      execute(guard, "SET LOCAL lock_timeout = '30s'");
      execute(guard, "SELECT pg_advisory_xact_lock(" + RESTORING + ")");
      lockTables(guard, "'audit_logs', 'backups'");
      return guard;
    } catch (SQLException | RuntimeException e) {
      guard.close();
      throw e;
    }
  }

  /** The rest, and no backup may start. The sessions stay open: every request writes there. */
  void closeAll(Connection guard) throws SQLException {
    execute(guard, "SELECT pg_advisory_xact_lock(" + DatabaseSnapshot.BACKUP + ")");
    lockTables(guard, "''");
  }

  /** SHARE waits for the changes that are under way, and stops new ones. */
  private static void lockTables(Connection guard, String except) throws SQLException {
    String tables;
    try (Statement statement = guard.createStatement();
        ResultSet result =
            statement.executeQuery(
                """
                SELECT string_agg(format('public.%%I', tablename), ', ' ORDER BY tablename)
                FROM pg_tables WHERE schemaname = 'public'
                AND tablename NOT LIKE 'spring\\_session%%' AND tablename NOT IN (%s)
                """
                    .formatted(except))) {
      result.next();
      tables = result.getString(1);
    }
    execute(guard, "LOCK TABLE " + tables + " IN SHARE MODE");
  }

  /** Empty, without what an interrupted restore left. */
  void createPrepared(Connection maintenance) throws SQLException {
    dropLeftovers(maintenance);
    execute(maintenance, "CREATE DATABASE " + quoted(prepared()) + " TEMPLATE template0");
  }

  void dropLeftovers(Connection maintenance) throws SQLException {
    for (String database : new String[] {prepared(), replaced()}) {
      execute(maintenance, "DROP DATABASE IF EXISTS " + quoted(database) + " WITH (FORCE)");
    }
  }

  long size(Connection maintenance) throws SQLException {
    try (PreparedStatement statement = maintenance.prepareStatement("SELECT pg_database_size(?)")) {
      statement.setString(1, server.database());
      try (ResultSet result = statement.executeQuery()) {
        result.next();
        return result.getLong(1);
      }
    }
  }

  /**
   * The prepared database becomes the live one.
   *
   * <p>The rename locks the name first, so that nobody can connect, and then waits five seconds for
   * the others to leave. Meanwhile they are sent away, and the guard goes last: whoever waits for
   * it to save something is gone by then, and has seen an error instead of a success.
   *
   * @throws SQLException when nothing changed, or when only the answer was lost. See {@link
   *     #isSwitched}
   */
  void makeLive(Connection maintenance, Connection guard) throws SQLException, IOException {
    int guardId = processId(guard);
    try (Connection switcher = server.connect(MAINTENANCE)) {
      switcher.setAutoCommit(false);
      CompletableFuture<Void> renamed =
          CompletableFuture.runAsync(() -> rename(switcher, server.database(), replaced()));
      try {
        while (!renamed.isDone() && !onlyGuardIsLeft(maintenance, guardId)) {
          Thread.sleep(20);
        }
        if (!renamed.isDone()) {
          // If it was lost before, something could have been saved since: this fails, and the old
          // data stays
          execute(guard, "SELECT 1");
          guard.close();
        }
        renamed.join();
        rename(switcher, prepared(), server.database());
        switcher.commit();
      } catch (CompletionException e) {
        throw e.getCause() instanceof SQLException sql ? sql : new SQLException(e.getCause());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new BackupException("توقفت الاستعادة", e);
      }
    }
  }

  /** The prepared database exists until the switch, and not after it. */
  boolean isSwitched() throws SQLException {
    try (Connection connection = server.connect(MAINTENANCE);
        PreparedStatement statement =
            connection.prepareStatement(
                "SELECT NOT EXISTS (SELECT FROM pg_database WHERE datname = ?)")) {
      statement.setString(1, prepared());
      try (ResultSet result = statement.executeQuery()) {
        result.next();
        return result.getBoolean(1);
      }
    }
  }

  /** Only once the name is locked: before that, whoever is sent away comes back. */
  private boolean onlyGuardIsLeft(Connection maintenance, int guard) throws SQLException {
    try (PreparedStatement locked =
            maintenance.prepareStatement(
                """
                SELECT EXISTS (
                  SELECT FROM pg_locks l JOIN pg_database d ON d.oid = l.objid
                  WHERE l.locktype = 'object' AND l.classid = 'pg_database'::regclass
                    AND d.datname = ? AND l.mode = 'AccessExclusiveLock' AND l.granted)
                """);
        PreparedStatement others =
            maintenance.prepareStatement(
                """
                SELECT count(pg_terminate_backend(pid)) FROM pg_stat_activity
                WHERE datname = ? AND pid <> ?
                """)) {
      locked.setString(1, server.database());
      try (ResultSet result = locked.executeQuery()) {
        result.next();
        if (!result.getBoolean(1)) {
          return false;
        }
      }
      others.setString(1, server.database());
      others.setInt(2, guard);
      try (ResultSet result = others.executeQuery()) {
        result.next();
        return result.getInt(1) == 0;
      }
    }
  }

  private static void rename(Connection connection, String from, String to) {
    try {
      execute(connection, "ALTER DATABASE " + quoted(from) + " RENAME TO " + quoted(to));
    } catch (SQLException e) {
      throw new CompletionException(e);
    }
  }

  private static int processId(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery("SELECT pg_backend_pid()")) {
      result.next();
      return result.getInt(1);
    }
  }

  private static boolean bool(Connection connection, String sql) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery(sql)) {
      result.next();
      return result.getBoolean(1);
    }
  }

  private static void execute(Connection connection, String sql) throws SQLException {
    try (Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  private static String quoted(String name) {
    return "\"" + name.replace("\"", "\"\"") + "\"";
  }
}
