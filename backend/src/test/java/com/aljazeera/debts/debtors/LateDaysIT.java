package com.aljazeera.debts.debtors;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.ClockConfiguration;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * The late days from the settings page to the debtors (FR-21, BR-21). Every request commits, as in
 * the shop, so the rows are removed by hand.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LateDaysIT {

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private RequestPostProcessor owner;

  /** Owes 70.000 since 20 days, and never paid. */
  @BeforeEach
  void aDebtor() {
    long user =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role, is_active)
            VALUES ('late-' || nextval('invoice_no_seq'), 'hash', 'سارة', 'VIEWER', false)
            RETURNING id
            """,
            Long.class);
    owner =
        authentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new CurrentUser(user, "sara", "سارة", Role.ADMIN, false, List.of()),
                null,
                List.of()));
    jdbc.update(
        """
        WITH c AS (
          INSERT INTO customers (full_name, phone) VALUES ('رنا عودة', '0770000105') RETURNING id)
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        SELECT gen_random_uuid(), id, 'SALE', ?, 70, ? FROM c
        """,
        LocalDate.now(ClockConfiguration.ZONE).minusDays(20),
        user);
  }

  /** The other tests with this database expect the first migration. */
  @AfterEach
  void removeAll() {
    jdbc.update("DELETE FROM invoices");
    jdbc.update("DELETE FROM customers");
    jdbc.update("UPDATE settings SET late_days = 30");
  }

  @Test
  void aChangeInTheSettingsChangesTheLateOnesAtOnce() throws Exception {
    expectLate(false);
    saveLateDays(10);
    expectLate(true);
    saveLateDays(25);
    expectLate(false);
  }

  private void saveLateDays(int days) throws Exception {
    String settings =
        mvc.perform(get("/api/settings").with(owner))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String changed = JsonPath.parse(settings).set("$.lateDays", days).jsonString();
    mvc.perform(
            put("/api/settings")
                .with(csrf())
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content(changed))
        .andExpect(status().isOk());
  }

  private void expectLate(boolean late) throws Exception {
    mvc.perform(get("/api/debtors").with(owner))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].late").value(late))
        .andExpect(jsonPath("$.totals.lateDebt").value(late ? "70.000" : "0.000"));
    mvc.perform(get("/api/debtors").param("late", "true").with(owner))
        .andExpect(jsonPath("$.total").value(late ? 1 : 0));
  }
}
