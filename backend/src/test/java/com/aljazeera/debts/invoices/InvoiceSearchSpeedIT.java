package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.common.Period;
import com.aljazeera.debts.invoices.InvoiceSearch.Filter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** NFR-03 for the list of invoices, on database/big-data.sql in a database of its own. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class InvoiceSearchSpeedIT {

  private static final Duration LIMIT = Duration.ofSeconds(2);

  @Autowired private PostgreSQLContainer postgres;
  @Autowired private JdbcTemplate shop;

  @Test
  void everySearchOf50000InvoicesAnswersInTwoSeconds() throws Exception {
    JdbcTemplate big = throwaway();
    big.execute(Files.readString(Path.of("../database/big-data.sql")));
    InvoiceSearch search = new InvoiceSearch(JdbcClient.create(big), Clock.systemUTC());

    assertThat(timed(search, "", null, 0).total()).isEqualTo(50_500);
    // The last page, and digits that are in most numbers and in some amounts
    assertThat(timed(search, "", null, 2524).items()).hasSize(20);
    assertThat(timed(search, "1", null, 0).items()).hasSize(20);
    timed(search, "0790", null, 0);
    timed(search, "احمد", null, 0);
    timed(search, "90", InvoiceStatus.PARTIALLY_PAID, 0);
    assertThat(timed(search, "لا أحد", null, 0).total()).isZero();

    // Every invoice has one status, by the same rule as its line
    long all = 0;
    for (InvoiceStatus status : InvoiceStatus.values()) {
      PageView<InvoiceLine> found = timed(search, "", status, 0);
      assertThat(found.items()).isNotEmpty().allMatch(line -> line.status() == status);
      all += found.total();
    }
    assertThat(all).isEqualTo(50_500);
  }

  private static PageView<InvoiceLine> timed(
      InvoiceSearch search, String q, InvoiceStatus status, int page) {
    Filter filter =
        new Filter(
            q, Period.BETWEEN, LocalDate.of(2000, 1, 1), LocalDate.of(9999, 1, 1), status, true);
    long start = System.nanoTime();
    PageView<InvoiceLine> answer = search.search(filter, PageView.request(page, 20));
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(LIMIT);
    return answer;
  }

  /** On the same server, built by the same migrations. */
  private JdbcTemplate throwaway() {
    shop.execute("CREATE DATABASE invoices_throwaway");
    String url =
        postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/invoices_throwaway");
    DriverManagerDataSource source =
        new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword());
    Flyway.configure().dataSource(source).load().migrate();
    return new JdbcTemplate(source);
  }
}
