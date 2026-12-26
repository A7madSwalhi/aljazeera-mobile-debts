package com.aljazeera.debts.invoices;

import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.users.Role;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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

/**
 * The searches inside a new invoice, as a user who may create invoices and see neither the
 * customers nor the products (docs/02-requirements/permissions.md).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class InvoiceChoicesIT {

  private static final CurrentUser SELLER = user("INVOICES:view", "INVOICES:create");

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  private long ahmad;
  private long charger;

  /** In a transaction that is rolled back, so the other tests see only the seed. */
  @BeforeEach
  void customersAndProducts() {
    ahmad = insertCustomer("أحمد النمر", "0790000103", true);
    long owing = insertCustomer("يزن حداد", "0790000104", true);
    insertCustomer("أحمد الموقوف", "0790000105", false);
    jdbc.update(
        """
        WITH new_user AS (
          INSERT INTO users (username, password_hash, full_name, role)
          VALUES ('choices', '-', 'سارة', 'VIEWER') RETURNING id)
        INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount, created_by)
        SELECT gen_random_uuid(), ?, 'SALE', '2026-12-01', 90, id FROM new_user
        """,
        owing);
    charger = insertProduct("شاحن تجربة", "77001", true);
    insertProduct("شاحن تجربة موقوف", "77002", false);
  }

  @Test
  void aCustomerIsFoundWithTheNameAndThePhoneOnly() throws Exception {
    search("customers", "q", "احمد")
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    {"items": [{"id": %d, "fullName": "أحمد النمر", "phone": "0790000103"}],
                     "page": 0, "size": 20, "total": 1}
                    """
                        .formatted(ahmad),
                    JsonCompareMode.STRICT));
    search("customers", "q", "٠٧٩ ٠٠٠ ٠١٠٣").andExpect(jsonPath("$.items[0].id").value(ahmad));
    search("customers", "q", "0790000105").andExpect(jsonPath("$.total").value(0));
  }

  /** The list of the customers starts with the largest debt, which this user may not know. */
  @Test
  void theOrderOfTheCustomersDoesNotTellWhoOwes() throws Exception {
    search("customers", "q", "07900001")
        .andExpect(jsonPath("$.items[*].fullName", contains("أحمد النمر", "يزن حداد")));
    mvc.perform(
            get("/api/invoices/customers")
                .param("q", "07900001")
                .param("page", "1")
                .param("size", "1")
                .with(as(SELLER)))
        .andExpect(jsonPath("$.items[*].fullName", contains("يزن حداد")))
        .andExpect(jsonPath("$.total").value(2));
  }

  @Test
  void aProductIsFoundWithTheNameAndThePriceOnly() throws Exception {
    String found =
        """
        {"items": [{"id": %d, "name": "شاحن تجربة", "defaultPrice": "5.000", "active": true}],
         "page": 0, "size": 20, "total": 1}
        """
            .formatted(charger);
    search("products", "q", "تجربه شاحن")
        .andExpect(status().isOk())
        .andExpect(content().json(found, JsonCompareMode.STRICT));
    search("products", "barcode", "٧٧٠ ٠١")
        .andExpect(content().json(found, JsonCompareMode.STRICT));
    search("products", "barcode", "7700").andExpect(jsonPath("$.total").value(0));
  }

  /** #84: as in the list of the products, but never a stopped one. */
  @ParameterizedTest
  @CsvSource({
    "ابل, Apple", "آيفون, Apple", "سامسونج, Samsung", "جالكسي, Samsung", "شاومي, Xiaomi",
    "ريدمي, Xiaomi", "هونر, Honor", "أوبو, Oppo", "ريلمي, Realme", "تكنو, Tecno",
    "انفنكس, Infinix", "زين, Zain", "أورنج, Orange", "اورانج, Orange", "امنيه, Umniah",
  })
  void aProductIsFoundByTheArabicNameOfItsBrand(String arabic, String brand) throws Exception {
    insertProduct("QX7 sold", "77003", true);
    insertProduct("QX7 stopped", "77004", false);
    insertProduct("QX7 other", "77005", true);
    jdbc.update(
        "UPDATE products SET brand = ? WHERE barcode IN ('77003', '77004')",
        brand.toUpperCase(Locale.ROOT));
    jdbc.update("UPDATE products SET brand = 'Anker' WHERE barcode = '77005'");

    search("products", "q", "qx7 " + arabic)
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[*].name", contains("QX7 sold")));
    search("products", "q", arabic + " QX8").andExpect(jsonPath("$.total").value(0));
    search("products", "barcode", arabic).andExpect(jsonPath("$.total").value(0));
  }

  @Test
  void aStoppedProductIsFoundOnlyByItsBarcode() throws Exception {
    search("products", "barcode", "77002")
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].name").value("شاحن تجربة موقوف"))
        .andExpect(jsonPath("$.items[0].active").value(false));
    search("products", "q", "77002").andExpect(jsonPath("$.total").value(0));
    // Not a barcode at all
    mvc.perform(
            get("/api/invoices/products")
                .param("q", "موقوف")
                .param("barcode", " ")
                .with(as(SELLER)))
        .andExpect(jsonPath("$.total").value(0));
  }

  /** What the seller may search in an invoice opens nothing else. */
  @ParameterizedTest
  @ValueSource(
      strings = {"/api/customers", "/api/products", "/api/categories", "/api/products/1/image"})
  void theListsStayClosed(String path) throws Exception {
    mvc.perform(get(path).with(as(SELLER)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
  }

  @ParameterizedTest
  @CsvSource({"/api/invoices/customers", "/api/invoices/products"})
  void withoutThePermissionToCreateInvoicesNothingIsFound(String path) throws Exception {
    for (CurrentUser user :
        List.of(
            user("INVOICES:view", "CUSTOMERS:view", "PRODUCTS:view"),
            new CurrentUser(1L, "viewer", "سارة", Role.VIEWER, false, List.of()))) {
      mvc.perform(get(path).with(as(user)))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
  }

  // ---- helpers

  private static CurrentUser user(String... permissions) {
    return new CurrentUser(1L, "seller", "سارة", Role.CUSTOM, false, List.of(permissions));
  }

  private static RequestPostProcessor as(CurrentUser user) {
    return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
  }

  private ResultActions search(String what, String parameter, String text) throws Exception {
    return mvc.perform(get("/api/invoices/" + what).param(parameter, text).with(as(SELLER)));
  }

  private long insertCustomer(String name, String phone, boolean active) {
    return jdbc.queryForObject(
        """
        INSERT INTO customers (full_name, phone, address, notes, is_active)
        VALUES (?, ?, 'ماركا', 'ملاحظة', ?) RETURNING id
        """,
        Long.class,
        name,
        phone,
        active);
  }

  private long insertProduct(String name, String barcode, boolean active) {
    return jdbc.queryForObject(
        """
        INSERT INTO products (category_id, name, barcode, default_price, is_active)
        SELECT min(id), ?, ?, 5, ? FROM categories RETURNING id
        """,
        Long.class,
        name,
        barcode,
        active);
  }
}
