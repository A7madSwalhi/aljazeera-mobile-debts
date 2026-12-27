package com.aljazeera.debts.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.TestcontainersConfiguration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Starts the application on an empty database. The property gives this class a context and a
 * container of its own, because checks.sql expects a database without any other rows.
 */
@SpringBootTest(properties = "spring.application.name=migration-it")
@Import(TestcontainersConfiguration.class)
class MigrationIT {

  @Autowired private JdbcTemplate jdbc;
  @Autowired private DataSource dataSource;

  @Value("${spring.jpa.hibernate.ddl-auto}")
  private String ddlAuto;

  @Test
  void startupBuildsAnEmptyDatabaseInOrder() {
    List<String> applied =
        jdbc.queryForList(
            "SELECT version || ' ' || success FROM flyway_schema_history ORDER BY installed_rank",
            String.class);

    assertThat(applied)
        .containsExactly("1 true", "2 true", "3 true", "4 true", "5 true", "6 true", "7 true");
  }

  @Test
  void theSeedHas250Products() {
    assertThat(count("SELECT count(*) FROM products")).isEqualTo(250);
    assertThat(
            count(
                "SELECT count(*) FROM products p JOIN categories c ON c.id = p.category_id"
                    + " WHERE c.is_card"))
        .isEqualTo(40);
  }

  @Test
  void hibernateOnlyValidatesTheSchema() {
    assertThat(ddlAuto).isEqualTo("validate");
  }

  /** BR-01, and the rule that every amount is numeric(12,3). */
  @Test
  void amountsAreExactAndNoTableStoresABalance() {
    List<String> wrong =
        jdbc.queryForList(
            """
            SELECT c.table_name || '.' || c.column_name
            FROM information_schema.columns c JOIN information_schema.tables t
              USING (table_schema, table_name)
            WHERE c.table_schema = 'public' AND t.table_type = 'BASE TABLE'
              AND (c.data_type IN ('real', 'double precision', 'money')
                OR (c.data_type = 'numeric'
                  AND (c.numeric_precision, c.numeric_scale) IS DISTINCT FROM (12, 3))
                OR c.column_name ~ 'balance|remaining')
            """,
            String.class);

    assertThat(wrong).isEmpty();
  }

  /** The same file that the pipeline runs with psql. Any failed check raises an error. */
  @Test
  void checksSqlPasses() throws Exception {
    String checks = Files.readString(Path.of("../database/checks.sql"));
    String result = null;

    try (Connection connection = dataSource.getConnection();
        Statement statement = connection.createStatement()) {
      try {
        boolean rows = statement.execute(checks);
        while (rows || statement.getUpdateCount() != -1) {
          if (rows) {
            result = lastRow(statement.getResultSet());
          }
          rows = statement.getMoreResults();
        }
      } finally {
        statement.execute("ROLLBACK");
      }
    }

    assertThat(result).isEqualTo("all checks passed, 250");
    assertThat(count("SELECT count(*) FROM invoices")).isZero();
  }

  private static String lastRow(ResultSet rows) throws Exception {
    String last = null;
    while (rows.next()) {
      last = rows.getString(1);
      if (rows.getMetaData().getColumnCount() > 1) {
        last += ", " + rows.getString(2);
      }
    }
    return last;
  }

  private int count(String sql) {
    return jdbc.queryForObject(sql, Integer.class);
  }
}
