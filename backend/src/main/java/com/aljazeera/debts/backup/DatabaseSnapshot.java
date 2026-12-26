package com.aljazeera.debts.backup;

import com.aljazeera.debts.backup.BackupArchive.Contents;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import javax.sql.DataSource;

/**
 * One moment of the database, open until it is closed. pg_dump reads the same moment through {@link
 * #id}, so the dump, the list of photos and the totals agree, whatever is sold meanwhile. It also
 * holds the lock that allows one backup at a time, in this process or another. PostgreSQL lets go
 * of both by itself if the process dies.
 */
final class DatabaseSnapshot implements AutoCloseable {

  /** Two numbers: a space apart from the request keys, which lock with one. */
  static final String BACKUP = "37, 1";

  private final Connection connection;
  private final String id;

  private DatabaseSnapshot(Connection connection, String id) {
    this.connection = connection;
    this.id = id;
  }

  /** Empty while another backup is running. */
  static Optional<DatabaseSnapshot> open(DataSource dataSource) throws SQLException {
    Connection connection = dataSource.getConnection();
    try {
      connection.setAutoCommit(false);
      connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
      connection.setReadOnly(true);
      if (texts(connection, "SELECT pg_try_advisory_xact_lock(" + BACKUP + ")")
          .equals(List.of("t"))) {
        String id = texts(connection, "SELECT pg_export_snapshot()").getFirst();
        return Optional.of(new DatabaseSnapshot(connection, id));
      }
    } catch (SQLException | RuntimeException e) {
      connection.close();
      throw e;
    }
    connection.close();
    return Optional.empty();
  }

  String id() {
    return id;
  }

  /** The names in the products. Each has its small photo beside it. */
  List<String> images() throws SQLException {
    return images(connection);
  }

  static List<String> images(Connection connection) throws SQLException {
    return texts(
        connection,
        "SELECT DISTINCT image_path FROM products WHERE image_path IS NOT NULL ORDER BY 1");
  }

  /** To compare after a restore. */
  Contents contents() throws SQLException {
    return contents(connection);
  }

  static Contents contents(Connection connection) throws SQLException {
    List<String> tables =
        texts(
            connection,
            """
            SELECT tablename FROM pg_tables
            WHERE schemaname = 'public' AND tablename NOT LIKE 'spring\\_session%' ORDER BY 1
            """);
    Map<String, Long> rows = new TreeMap<>();
    for (String table : tables) {
      try (PreparedStatement count =
              connection.prepareStatement(
                  "SELECT count(*) FROM public.\"" + table.replace("\"", "\"\"") + "\"");
          ResultSet result = count.executeQuery()) {
        result.next();
        rows.put(table, result.getLong(1));
      }
    }
    String version =
        texts(
                connection,
                """
                SELECT version FROM flyway_schema_history
                WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1
                """)
            .getFirst();
    String debt =
        texts(connection, "SELECT coalesce(sum(remaining), 0) FROM invoice_balances").getFirst();
    return new Contents(version, rows, new BigDecimal(debt).setScale(3).toPlainString());
  }

  /** The pool ends the transaction and puts the settings of the connection back. */
  @Override
  public void close() throws SQLException {
    connection.close();
  }

  private static List<String> texts(Connection connection, String sql) throws SQLException {
    List<String> values = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery(sql)) {
      while (result.next()) {
        values.add(result.getString(1));
      }
    }
    return values;
  }
}
