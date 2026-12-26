package com.aljazeera.debts.debtors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.debtors.DebtorsPage.Debtor;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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

/** NFR-03, on the data of database/big-data.sql in a database of its own. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BigDataIT {

  private static final Duration LIMIT = Duration.ofSeconds(2);
  private static final Clock CLOCK = Clock.system(ClockConfiguration.ZONE);

  @Autowired private PostgreSQLContainer postgres;
  @Autowired private JdbcTemplate shop;

  @Test
  void aShopWith5000CustomersAnd50000InvoicesOpensInTwoSeconds() throws Exception {
    String script = Files.readString(Path.of("../database/big-data.sql"));

    // Any database that is not named as throwaway, even an empty one
    assertThatThrownBy(() -> shop.execute(script)).hasMessageContaining("is not a throwaway");
    assertThat(shop.queryForObject("SELECT count(*) FROM customers", Long.class)).isZero();

    JdbcTemplate big = throwaway();
    big.execute(script);
    assertThat(big.queryForObject("SELECT count(*) FROM customers", Long.class)).isEqualTo(5000);
    assertThat(big.queryForObject("SELECT count(*) FROM invoice_balances", Long.class))
        .isEqualTo(50_000);
    assertThatThrownBy(() -> big.execute(script)).hasMessageContaining("is not empty");

    DebtorSearch search = new DebtorSearch(JdbcClient.create(big), CLOCK);
    DebtorsPage first = timed(search, "", false, 0);
    timed(search, "احمد", false, 0);
    timed(search, "", true, 0);
    timed(search, "", false, 200);

    // Against the movements themselves, without the view and without the search
    assertThat(first.totals().debt())
        .isEqualByComparingTo(
            big.queryForObject(
                """
                SELECT (SELECT sum(total_amount) FROM invoices WHERE voided_at IS NULL)
                     - (SELECT sum(amount) FROM payments WHERE voided_at IS NULL)
                """,
                BigDecimal.class));
    List<Debtor> all = everyone(search);
    assertThat(all).hasSize((int) first.totals().debtors()).hasSizeGreaterThan(4000);
    assertThat(all)
        .doesNotHaveDuplicates()
        .isSortedAccordingTo((a, b) -> b.remaining().compareTo(a.remaining()));
    assertThat(sum(all)).isEqualByComparingTo(first.totals().debt());
    assertThat(sum(all.stream().filter(Debtor::late).toList()))
        .isEqualByComparingTo(first.totals().lateDebt())
        .isPositive()
        .isLessThan(first.totals().debt());
  }

  private static DebtorsPage timed(DebtorSearch search, String q, boolean late, int page) {
    long start = System.nanoTime();
    DebtorsPage answer = search.search(q, late, PageView.request(page, 20), true);
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(LIMIT);
    assertThat(answer.items()).hasSize(20);
    return answer;
  }

  private static List<Debtor> everyone(DebtorSearch search) {
    List<Debtor> all = new ArrayList<>();
    for (int page = 0; ; page++) {
      DebtorsPage answer = search.search("", false, PageView.request(page, 100), true);
      all.addAll(answer.items());
      if (answer.items().size() < 100) {
        return all;
      }
    }
  }

  private static BigDecimal sum(List<Debtor> debtors) {
    return debtors.stream().map(Debtor::remaining).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /** On the same server, built by the same migrations. */
  private JdbcTemplate throwaway() {
    shop.execute("CREATE DATABASE big_throwaway");
    String url = postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/big_throwaway");
    DriverManagerDataSource source =
        new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword());
    Flyway.configure().dataSource(source).load().migrate();
    return new JdbcTemplate(source);
  }
}
