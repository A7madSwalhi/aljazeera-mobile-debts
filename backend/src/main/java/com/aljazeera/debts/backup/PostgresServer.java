package com.aljazeera.debts.backup;

import java.net.URI;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.stereotype.Component;

/** The server of our database, for pg_dump and pg_restore, and for the databases beside ours. */
@Component
class PostgresServer {

  private final JdbcConnectionDetails details;
  private final URI address;

  PostgresServer(JdbcConnectionDetails details) {
    this.details = details;
    // Such as jdbc:postgresql://db:5432/debts
    this.address = URI.create(details.getJdbcUrl().substring("jdbc:".length()));
  }

  /** The database of the application. */
  String database() {
    return address.getPath().substring(1);
  }

  String url(String database) {
    return "jdbc:postgresql://" + address.getHost() + ":" + port() + "/" + database;
  }

  String user() {
    return details.getUsername();
  }

  String password() {
    return details.getPassword();
  }

  /** Not from the pool, which knows our own database only. */
  Connection connect(String database) throws SQLException {
    return DriverManager.getConnection(url(database), user(), password());
  }

  /** What the programs of PostgreSQL read. The password is never in a command line. */
  Map<String, String> environment(String database) {
    return Map.of(
        "PGHOST", address.getHost(),
        "PGPORT", String.valueOf(port()),
        "PGDATABASE", database,
        "PGUSER", user(),
        "PGPASSWORD", password(),
        "PGCONNECT_TIMEOUT", "10");
  }

  private int port() {
    return address.getPort() < 0 ? 5432 : address.getPort();
  }
}
