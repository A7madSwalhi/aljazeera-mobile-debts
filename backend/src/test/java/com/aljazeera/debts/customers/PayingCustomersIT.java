package com.aljazeera.debts.customers;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.users.Role;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/** The customer of a payment, for a user who may take payments and not see the customers. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class PayingCustomersIT {

  private static final CurrentUser CASHIER =
      new CurrentUser(
          1L, "sara", "سارة", Role.CUSTOM, false, List.of("PAYMENTS:view", "PAYMENTS:create"));

  private static final CurrentUser INVOICE_READER =
      new CurrentUser(
          1L, "sara", "سارة", Role.CUSTOM, false, List.of("PAYMENTS:create", "INVOICES:view"));

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private long user;
  private long ahmad;
  private long stopped;
  private long paid;

  /** In a transaction that is rolled back, so the other tests see only the seed. */
  @BeforeEach
  void customersWithAndWithoutADebt() {
    user =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('paying', '-', 'سارة', 'VIEWER') RETURNING id
            """,
            Long.class);
    stopped = insertCustomer("عمر زيدان", "0770000107", false);
    owe(stopped, "12.5", false);
    ahmad = insertCustomer("أحمد النمر", "0790000103", true);
    owe(ahmad, "40", false);
    owe(ahmad, "0.001", false);
    owe(ahmad, "99", true);
    paid = insertCustomer("ليث قاسم", "0790000104", true);
    owe(paid, "30", false);
    jdbc.update(
        """
        WITH p AS (
          INSERT INTO payments (request_key, customer_id, amount, method, paid_at, created_by)
          VALUES (gen_random_uuid(), ?, 30, 'CASH', '2026-12-01', ?) RETURNING id)
        INSERT INTO payment_allocations (payment_id, invoice_id, amount)
        SELECT p.id, i.id, 30 FROM p, invoices i WHERE i.customer_id = ?
        """,
        paid,
        user,
        paid);
    owe(insertCustomer("هبة ناصر", "0790000105", true), "5", true);
    insertCustomer("سارة حداد", "0790000106", true);
  }

  /** By name, and without what they owe. */
  @Test
  void onlyWhoOwesIsFoundActiveOrStopped() throws Exception {
    search("")
        .andExpect(
            content()
                .json(
                    """
                    {"items": [
                      {"id": %d, "fullName": "أحمد النمر", "phone": "0790000103"},
                      {"id": %d, "fullName": "عمر زيدان", "phone": "0770000107"}],
                     "page": 0, "size": 20, "total": 2}
                    """
                        .formatted(ahmad, stopped),
                    JsonCompareMode.STRICT));
  }

  @Test
  void theSearchIsThatOfTheCustomers() throws Exception {
    search("احمد").andExpect(jsonPath("$.items.length()").value(1));
    search("٠٧٧ ٠٠٠").andExpect(jsonPath("$.items[0].id").value(stopped));
    search("ليث").andExpect(jsonPath("$.total").value(0));
    mvc.perform(
            get("/api/payments/customers").param("size", "1").param("page", "1").with(cashier()))
        .andExpect(jsonPath("$.items[0].id").value(stopped))
        .andExpect(jsonPath("$.total").value(2));
  }

  @Test
  void oneCustomerComesWithWhatRemains() throws Exception {
    read(ahmad)
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    {"id": %d, "fullName": "أحمد النمر", "remaining": "40.001", "invoices": null}
                    """
                        .formatted(ahmad),
                    JsonCompareMode.STRICT));
    read(stopped).andExpect(jsonPath("$.remaining").value("12.500"));
    read(paid).andExpect(jsonPath("$.remaining").value("0.000"));
    read(paid + 1000)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
  }

  /** Only with INVOICES:view. The oldest first, an old debt too, and no voided or paid one. */
  @Test
  void whoSeesInvoicesGetsTheOpenOnes() throws Exception {
    owe(ahmad, "7", false);
    jdbc.update(
        """
        UPDATE invoices SET invoice_date = '2025-03-10', type = 'OPENING_BALANCE'
        WHERE customer_id = ? AND total_amount = 7
        """,
        ahmad);
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            """
            SELECT id, invoice_no FROM invoices WHERE customer_id = ? AND voided_at IS NULL
            ORDER BY invoice_date, invoice_no
            """,
            ahmad);
    mvc.perform(get("/api/payments/customers/{id}", ahmad).with(as(INVOICE_READER)))
        .andExpect(
            content()
                .json(
                    """
                    {"id": %d, "fullName": "أحمد النمر", "remaining": "47.001", "invoices": [
                      {"id": %s, "invoiceNo": %s, "type": "OPENING_BALANCE",
                       "invoiceDate": "2025-03-10", "remaining": "7.000"},
                      {"id": %s, "invoiceNo": %s, "type": "SALE",
                       "invoiceDate": "2026-12-01", "remaining": "40.000"},
                      {"id": %s, "invoiceNo": %s, "type": "SALE",
                       "invoiceDate": "2026-12-01", "remaining": "0.001"}]}
                    """
                        .formatted(
                            Stream.concat(
                                    Stream.of(ahmad),
                                    rows.stream().flatMap(row -> row.values().stream()))
                                .toArray()),
                    JsonCompareMode.STRICT));
    mvc.perform(get("/api/payments/customers/{id}", paid).with(as(INVOICE_READER)))
        .andExpect(jsonPath("$.invoices").isEmpty())
        .andExpect(jsonPath("$.invoices").isArray());
  }

  private ResultActions search(String q) throws Exception {
    return mvc.perform(get("/api/payments/customers").param("q", q).with(cashier()))
        .andExpect(status().isOk());
  }

  private ResultActions read(long id) throws Exception {
    return mvc.perform(get("/api/payments/customers/{id}", id).with(cashier()));
  }

  private static RequestPostProcessor cashier() {
    return as(CASHIER);
  }

  private static RequestPostProcessor as(CurrentUser user) {
    return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
  }

  private long insertCustomer(String name, String phone, boolean active) {
    return jdbc.queryForObject(
        "INSERT INTO customers (full_name, phone, is_active) VALUES (?, ?, ?) RETURNING id",
        Long.class,
        name,
        phone,
        active);
  }

  private void owe(long customer, String amount, boolean voided) {
    jdbc.update(
        """
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by,
          voided_at, voided_by, void_reason)
        SELECT gen_random_uuid(), ?, 'SALE', '2026-12-01', ?::numeric, u.id,
          CASE WHEN v THEN now() END, CASE WHEN v THEN u.id END, CASE WHEN v THEN 'خطأ' END
        FROM users u, (VALUES (?)) AS x(v) WHERE u.id = ?
        """,
        customer,
        amount,
        voided,
        user);
  }
}
