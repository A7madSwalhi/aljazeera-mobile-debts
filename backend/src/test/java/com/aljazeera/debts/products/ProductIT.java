package com.aljazeera.debts.products;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aljazeera.debts.TestcontainersConfiguration;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.users.Role;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** The products and prices (FR-03, UC-03) on a real PostgreSQL. AccessIT tries the permissions. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProductIT {

  private static final List<String> BRANDS =
      List.of(
          "Apple", "Samsung", "Xiaomi", "Honor", "Oppo", "Realme", "Tecno", "Infinix", "Zain",
          "Orange", "Umniah");

  private static final String NAME_TAKEN = "PRODUCT_NAME_TAKEN";

  @Autowired private MockMvc mvc;
  @Autowired private ProductRepository products;
  @Autowired private CategoryRepository categories;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private CurrentUser actor;
  private long lastProduct;
  private long lastCategory;
  private long chargers;
  private long cards;

  @BeforeEach
  void oneEditorAndTwoCategories() {
    long id =
        jdbc.queryForObject(
            """
            INSERT INTO users (username, password_hash, full_name, role)
            VALUES ('products-' || nextval('invoice_no_seq'), 'hash', 'سارة', 'VIEWER')
            RETURNING id
            """,
            Long.class);
    jdbc.update("UPDATE users SET is_active = false WHERE id = ?", id);
    actor = new CurrentUser(id, "sara", "سارة", Role.ADMIN, false, List.of());
    lastProduct = jdbc.queryForObject("SELECT max(id) FROM products", Long.class);
    lastCategory = jdbc.queryForObject("SELECT max(id) FROM categories", Long.class);
    chargers = insertCategory("شواحن", false);
    // Its name does not say that it holds cards
    cards = insertCategory("ألعاب", true);
  }

  /** The other tests with this database expect only the seed. */
  @AfterEach
  void onlyTheSeedStays() {
    jdbc.update("DELETE FROM invoice_items WHERE product_id > ?", lastProduct);
    jdbc.update("DELETE FROM invoices WHERE created_by = ?", actor.id());
    jdbc.update("DELETE FROM customers WHERE full_name = 'زبون سلعة'");
    jdbc.update("DELETE FROM products WHERE id > ?", lastProduct);
    jdbc.update("DELETE FROM categories WHERE id > ?", lastCategory);
  }

  // ---- search

  @Test
  void aLineOfTheListHasTheAmountsAsText() throws Exception {
    long card = insert(cards, "بطاقة ٥", "Zain", "6251", "5", "7.31", true);
    long plain = insert(chargers, "شاحن", null, null, null, "4", false);

    search("categoryId", "" + cards)
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0]").value(aMapWithSize(11)))
        .andExpect(jsonPath("$.items[0].id").value(card))
        .andExpect(jsonPath("$.items[0].name").value("بطاقة ٥"))
        .andExpect(jsonPath("$.items[0].categoryId").value(cards))
        .andExpect(jsonPath("$.items[0].categoryName").value("ألعاب"))
        .andExpect(jsonPath("$.items[0].brand").value("Zain"))
        .andExpect(jsonPath("$.items[0].barcode").value("6251"))
        .andExpect(jsonPath("$.items[0].faceValue").value("5.000"))
        .andExpect(jsonPath("$.items[0].defaultPrice").value("7.310"))
        .andExpect(jsonPath("$.items[0].active").value(true))
        .andExpect(jsonPath("$.items[0].image").value(nullValue()));
    search("categoryId", "" + chargers)
        .andExpect(jsonPath("$.items[0].id").value(plain))
        .andExpect(jsonPath("$.items[0].brand").value(nullValue()))
        .andExpect(jsonPath("$.items[0].barcode").value(nullValue()))
        .andExpect(jsonPath("$.items[0].faceValue").value(nullValue()))
        .andExpect(jsonPath("$.items[0].active").value(false));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "شاحن سريع     | شاحن سريع 25W",
        "سريع  شاحن    | شاحن سريع 25W",
        "٢٥w           | شاحن سريع 25W",
        "ANKER         | شاحن سريع 25W",
        "سلك ٣         | سلك ٣ متر",
        "سلك 3         | سلك ٣ متر",
        "6251000000017 | سلك ٣ متر",
        "٦٢٥١٠٠٠       | سلك ٣ متر",
        "6 251000 00   | سلك ٣ متر",
        "abc-9         | خصم 50% على_الكل",
        "%             | خصم 50% على_الكل",
        "_             | خصم 50% على_الكل",
        "\\            |",
        "شاحن سلك      |",
      })
  void everyWordIsFoundInTheNameBrandOrBarcode(String q, String name) throws Exception {
    insert(chargers, "شاحن سريع 25W", "Anker", null, null, "9", true);
    insert(chargers, "سلك ٣ متر", null, "6251000000017", null, "2", true);
    insert(chargers, "خصم 50% على_الكل", null, "ABC-9", null, "1", true);

    ResultActions answer = search("categoryId", "" + chargers, "q", q);
    if (name == null) {
      answer.andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty());
    } else {
      answer.andExpect(jsonPath("$.items[*].name", contains(name)));
    }
  }

  /** #84: every Arabic name, also in another spelling, with other words, and in any order. */
  @ParameterizedTest
  @CsvSource({
    "ابل, Apple",
    "أبل, Apple",
    "ايفون, Apple",
    "آيفون, Apple",
    "إيفون, Apple",
    "سامسونج, Samsung",
    "جالكسي, Samsung",
    "شاومي, Xiaomi",
    "ريدمي, Xiaomi",
    "هونر, Honor",
    "اوبو, Oppo",
    "أوبو, Oppo",
    "ريلمي, Realme",
    "تكنو, Tecno",
    "انفنكس, Infinix",
    "إنفنكس, Infinix",
    "زين, Zain",
    "اورنج, Orange",
    "أورنج, Orange",
    "اورانج, Orange",
    "أورانج, Orange",
    "امنية, Umniah",
    "أمنيه, Umniah",
  })
  void aBrandIsFoundByItsArabicName(String arabic, String brand) throws Exception {
    for (String other : BRANDS) {
      insert(chargers, "X1 " + other, other, null, null, "9", true);
    }
    insert(chargers, "X1 small", brand.toLowerCase(Locale.ROOT), "6251", null, "9", true);
    insert(chargers, "X1 none", null, null, null, "9", true);
    insert(chargers, "X2 other", "Anker", null, null, "9", true);

    String category = "" + chargers;
    search("categoryId", category, "q", arabic).andExpect(namesAre("X1 " + brand, "X1 small"));
    search("categoryId", category, "q", "SMALL " + arabic + " x١").andExpect(namesAre("X1 small"));
    search("categoryId", category, "q", arabic + " 6251").andExpect(namesAre("X1 small"));
    search("categoryId", category, "q", arabic + " X2").andExpect(jsonPath("$.total").value(0));
    // The filter of the brand stays exact
    search("categoryId", category, "q", arabic, "brand", brand).andExpect(namesAre("X1 " + brand));
    search("categoryId", category, "brand", arabic).andExpect(jsonPath("$.total").value(0));
    search("categoryId", category, "barcode", arabic).andExpect(jsonPath("$.total").value(0));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        // The start of the name, as while typing it
        "سامس       | Galaxy",
        // Two brands never belong to one product
        "سامسونج زين |",
        // In the middle of امنية, ايفون, شاومي and اورنج
        "من         |",
        "فون        |",
        "ومي        |",
        "رنج        |",
        "سامسونجات  |",
        // A name that has the word is found whatever its brand, as before
        "زين        | بطاقة زين;Voice;خزين",
        "ابل        | كابل",
        "كابل       | كابل",
        // Brands that are not in the list
        "anker      | كابل",
        "انكر       |",
        "نوكيا      | N1",
        "nokia      |",
        "Zain Plus  | خزين",
      })
  void anArabicNameFindsNoOtherBrand(String q, String names) throws Exception {
    insert(chargers, "Galaxy", "Samsung", null, null, "9", true);
    insert(chargers, "بطاقة زين", null, null, null, "9", true);
    insert(chargers, "Voice", "Zain", null, null, "9", true);
    insert(chargers, "خزين", "Zain Plus", null, null, "9", true);
    insert(chargers, "كابل", "Anker", null, null, "9", true);
    insert(chargers, "SIM", "Umniah", null, null, "9", true);
    insert(chargers, "N1", "نوكيا", null, null, "9", true);
    insert(chargers, "Mi", "Xiaomi", null, null, "9", true);
    insert(chargers, "Net", "Orange", null, null, "9", true);

    ResultActions answer = search("categoryId", "" + chargers, "q", q);
    if (names == null) {
      answer.andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty());
    } else {
      answer.andExpect(namesAre(names.split(";")));
    }
  }

  @Test
  void theProductsOfAnArabicBrandNameAreCountedAndPaged() throws Exception {
    for (int i = 1; i <= 5; i++) {
      insert(chargers, "S" + i, "Samsung", null, null, "9", true);
      // Found by the name and by the brand, and counted once
      insert(chargers, "سامسونج " + i, "samsung", null, null, "9", true);
      insert(chargers, "A" + i, "Apple", null, null, "9", true);
    }
    String category = "" + chargers;
    search("categoryId", category, "q", "سامسونج", "size", "4")
        .andExpect(jsonPath("$.total").value(10))
        .andExpect(namesAre("S1", "سامسونج 1", "S2", "سامسونج 2"));
    search("categoryId", category, "q", "سامسونج", "size", "4", "page", "2")
        .andExpect(jsonPath("$.total").value(10))
        .andExpect(namesAre("S5", "سامسونج 5"));
  }

  /** The name itself stays as it was typed. */
  @ParameterizedTest
  @CsvSource({
    "أورنج بطاقة إضافية, اورنج بطاقه اضافيه",
    "اورنج بطاقه اضافيه, أورنج بطاقة إضافية",
    "سماعة آيفون, ايفون سماعه",
    "سماعه ايفون, إيفون سماعة",
  })
  void theSearchIgnoresHowALetterIsSpelled(String name, String q) throws Exception {
    insert(chargers, name, null, null, null, "9", true);
    insert(chargers, "شاحن", null, null, null, "9", true);
    search("categoryId", "" + chargers, "q", q).andExpect(namesAre(name));
  }

  @Test
  void theFiltersWorkAloneAndTogether() throws Exception {
    insert(chargers, "شاحن 1", "Anker", null, null, "9", true);
    insert(chargers, "شاحن 2", "Anker", null, null, "9", false);
    insert(cards, "بطاقة 1", "Anker", null, "5", "7", true);
    insert(cards, "بطاقة 2", "Anker Pro", null, "5", "7", true);

    search("brand", "Anker").andExpect(namesAre("شاحن 1", "شاحن 2", "بطاقة 1"));
    search("brand", "Anker", "active", "true").andExpect(namesAre("شاحن 1", "بطاقة 1"));
    search("brand", "Anker", "active", "false").andExpect(namesAre("شاحن 2"));
    search("brand", "Anker", "categoryId", "" + cards).andExpect(namesAre("بطاقة 1"));
    search("brand", "Anker", "categoryId", "" + chargers, "active", "true", "q", "1")
        .andExpect(namesAre("شاحن 1"));
    search("brand", "", "categoryId", "" + cards, "active", "", "q", " ")
        .andExpect(namesAre("بطاقة 1", "بطاقة 2"));
    search("categoryId", "", "q", "Anker Pro").andExpect(namesAre("بطاقة 2"));
  }

  /** What a scanner sends, and only the product that has exactly this barcode. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "6251001      | سلك",
        "٦٢٥١٠٠١      | سلك",
        "' 6251 001 ' | سلك",
        "62510011     | شاحن 6251001",
        "625100       |",
        "251001       |",
        "ABC-9        | غطاء",
        "abc-9        |",
        "%            |",
      })
  void aBarcodeIsFoundOnlyWhole(String barcode, String name) throws Exception {
    insert(chargers, "شاحن 6251001", null, "62510011", null, "9", true);
    insert(chargers, "سلك", null, "6251001", null, "2", true);
    insert(chargers, "غطاء", null, "ABC-9", null, "2", true);

    ResultActions answer = search("barcode", barcode);
    if (name == null) {
      answer.andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty());
    } else {
      answer.andExpect(namesAre(name));
    }
  }

  @Test
  void theBarcodeWorksWithTheOtherFilters() throws Exception {
    insert(chargers, "سلك", null, "6251001", null, "2", false);
    search("barcode", "6251001", "active", "true").andExpect(jsonPath("$.total").value(0));
    search("barcode", "6251001", "active", "false").andExpect(namesAre("سلك"));
    search("barcode", " ", "categoryId", "" + chargers).andExpect(namesAre("سلك"));
  }

  @Test
  void theListComesInPages() throws Exception {
    search()
        .andExpect(jsonPath("$.items.length()").value(20))
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(20))
        .andExpect(jsonPath("$.total").value(250))
        .andExpect(jsonPath("$.items[0].name").value("Apple iPhone 18 Pro Max 256GB"));
    search("page", "12")
        .andExpect(jsonPath("$.items.length()").value(10))
        .andExpect(jsonPath("$.page").value(12));
    search("page", "-1", "size", "1000")
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.items.length()").value(100));
  }

  @Test
  void theBrandsForTheFilterDoNotDependOnTheSearch() throws Exception {
    insert(chargers, "شاحن 1", "Anker", null, null, "9", false);
    insert(chargers, "شاحن 2", "Anker", null, null, "9", true);
    search("q", "لا شيء")
        .andExpect(jsonPath("$.items").isEmpty())
        .andExpect(jsonPath("$.brands", hasItems("Anker", "Apple", "Zain")))
        .andExpect(jsonPath("$.brands[?(@ == 'Anker')]", contains("Anker")));
  }

  /** The page, its total and the brands. */
  @ParameterizedTest
  @ValueSource(strings = {"1", "100"})
  void theListTakesThreeQueriesHoweverManyProducts(String size) throws Exception {
    Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    statistics.setStatisticsEnabled(true);
    try {
      statistics.clear();
      search("size", size);
      assertThat(statistics.getPrepareStatementCount()).isEqualTo(3);
    } finally {
      statistics.setStatisticsEnabled(false);
    }
  }

  // ---- create

  @Test
  void aNewProductIsSavedAndLogged() throws Exception {
    create(request("  شاحن   سريع ", chargers, " Anker ", "٦٢٥١ ٠٠١", null, "٩٫٥"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$").value(aMapWithSize(2)))
        .andExpect(jsonPath("$.id").value(idOf("شاحن سريع")));

    long id = idOf("شاحن سريع");
    assertThat(row(id)).isEqualTo("شاحن سريع|" + chargers + "|Anker|6251001|null|9.500|true");
    assertThat(logs(id))
        .containsExactly(
            "CREATE null {\"name\": \"شاحن سريع\", \"brand\": \"Anker\", \"active\": true,"
                + " \"barcode\": \"6251001\", \"categoryName\": \"شواحن\","
                + " \"defaultPrice\": \"9.500\"}");
  }

  /** TC-36, BR-24 */
  @ParameterizedTest
  @ValueSource(strings = {"", "0", "0.000", "-5", "5.0001", "abc"})
  void aCardWithoutItsFaceValueIsRefused(String faceValue) throws Exception {
    long id = insert(cards, "بطاقة 1", null, null, "5", "7.31", true);
    long charger = insert(chargers, "شاحن", null, null, null, "7", true);
    ProductRequest request = request("بطاقة 2", cards, null, null, faceValue, "7.31");
    for (ResultActions answer :
        List.of(create(request), update(id, request), update(charger, request))) {
      refused(
          answer, Map.of("faceValue", "أدخل قيمة رصيد أكبر من صفر، بثلاث منازل عشرية كحد أقصى"));
    }
    assertThat(row(id)).startsWith("بطاقة 1|");
    assertThat(row(charger)).startsWith("شاحن|" + chargers);
    assertThat(count("بطاقة 2")).isZero();
  }

  /** The price is separate, and may be less than the credit. */
  @Test
  void aCardKeepsItsFaceValueBesideThePrice() throws Exception {
    create(request("بطاقة", cards, null, null, "٦٫٥", "6")).andExpect(status().isCreated());
    assertThat(row(idOf("بطاقة"))).isEqualTo("بطاقة|" + cards + "|null|null|6.500|6.000|true");
  }

  @Test
  void allTheMistakesAreShownTogether() throws Exception {
    ProductRequest empty = new ProductRequest(null, null, null, null, null, null, null);
    refused(
        create(empty),
        Map.of(
            "name", "اكتب اسم السلعة",
            "categoryId", "اختر التصنيف",
            "defaultPrice", "أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى"));
    refused(
        create(request("س".repeat(201), cards, "ش".repeat(51), "1".repeat(51), "", "0")),
        Map.of(
            "name", "الاسم 200 حرف على الأكثر",
            "brand", "اسم الشركة 50 حرفًا على الأكثر",
            "barcode", "الباركود 50 حرفًا على الأكثر",
            "faceValue", "أدخل قيمة رصيد أكبر من صفر، بثلاث منازل عشرية كحد أقصى",
            "defaultPrice", "أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى"));
  }

  @Test
  void theLongestValuesFit() throws Exception {
    create(
            request(
                "س".repeat(200),
                cards,
                "ش".repeat(50),
                "1".repeat(50),
                "999999999.999",
                "999999999.999"))
        .andExpect(status().isCreated());
  }

  // ---- the name and the barcode are unique

  @Test
  void aTakenBarcodeIsRefusedHoweverItIsTyped() throws Exception {
    insert(chargers, "شاحن 1", null, "6251001", null, "5", false);
    long other = insert(chargers, "شاحن 2", null, "6251002", null, "5", true);
    ProductRequest request = request("شاحن 2", chargers, null, "٦٢٥١ ٠٠١", null, "5");
    taken(update(other, request), "BARCODE_TAKEN", "barcode", "هذا الباركود مستخدم لسلعة أخرى");
    ProductRequest third = request("شاحن 3", chargers, null, " 6251001 ", null, "5");
    taken(create(third), "BARCODE_TAKEN", "barcode", "هذا الباركود مستخدم لسلعة أخرى");
    assertThat(row(other)).contains("|6251002|");
    assertThat(logs(other)).isEmpty();
  }

  @Test
  void manyProductsHaveNoBarcode() throws Exception {
    create(request("شاحن 1", chargers, "", "", null, "5")).andExpect(status().isCreated());
    create(request("شاحن 2", chargers, " ", "  ", null, "5")).andExpect(status().isCreated());
    create(request("شاحن 3", chargers, null, null, null, "5")).andExpect(status().isCreated());
    for (int i = 1; i <= 3; i++) {
      assertThat(row(idOf("شاحن " + i))).contains("|null|null|null|");
    }
  }

  @Test
  void aTakenNameIsRefused() throws Exception {
    insert(chargers, "شاحن 1", null, null, null, "5", false);
    long other = insert(chargers, "شاحن 2", null, null, null, "5", true);
    ProductRequest request = request(" شاحن  1 ", cards, null, null, "5", "5");
    for (ResultActions answer : List.of(create(request), update(other, request))) {
      taken(answer, NAME_TAKEN, "name", "توجد سلعة بهذا الاسم");
    }
    assertThat(row(other)).startsWith("شاحن 2|" + chargers);
  }

  @ParameterizedTest
  @CsvSource({"شاحن, شاحن, 1, 2", "شاحن 1, شاحن 2, 6251, 6251"})
  void ofTwoEqualProductsAtOnceOneIsCreated(
      String name1, String name2, String barcode1, String barcode2) throws Exception {
    assertThat(
            together(
                products::lockTable,
                List.of(
                    () -> code(create(request(name1, chargers, null, barcode1, null, "5"))),
                    () -> code(create(request(name2, chargers, null, barcode2, null, "5"))))))
        .containsExactlyInAnyOrder(201, 409);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM products WHERE category_id = ?", Long.class, chargers))
        .isEqualTo(1);
  }

  /** Without the lock of the table each waits for the name of the other, and one gets a 500. */
  @Test
  void twoNamesExchangedAtOnceAreRefusedAndNotBroken() throws Exception {
    long first = insert(chargers, "شاحن 1", null, null, null, "5", true);
    long second = insert(chargers, "شاحن 2", null, null, null, "5", true);
    assertThat(
            together(
                products::lockTable,
                List.of(
                    () -> code(update(first, request("شاحن 2", chargers, null, null, null, "5"))),
                    () ->
                        code(update(second, request("شاحن 1", chargers, null, null, null, "5"))))))
        .containsExactly(409, 409);
  }

  // ---- update

  /** BR-02, TC-02: every column of the invoice, its items and what is left of it. */
  @Test
  void anOldInvoiceDoesNotChangeWithTheProduct() throws Exception {
    long id = insert(chargers, "شاحن", "Anker", "6251", null, "25", true);
    long customer =
        jdbc.queryForObject(
            """
            INSERT INTO customers (full_name, phone) VALUES ('زبون سلعة', '0790000199')
            RETURNING id
            """,
            Long.class);
    long invoice =
        jdbc.queryForObject(
            """
            INSERT INTO invoices (request_key, customer_id, type, invoice_date, total_amount,
              created_by)
            VALUES (gen_random_uuid(), ?, 'SALE', '2026-12-01', 46.000, ?) RETURNING id
            """,
            Long.class,
            customer,
            actor.id());
    jdbc.update(
        """
        INSERT INTO invoice_items (invoice_id, product_id, description, quantity, unit_price,
          list_price, line_total)
        VALUES (?, ?, 'شاحن', 2, 23.000, 25.000, 46.000)
        """,
        invoice,
        id);
    List<Map<String, Object>> before = invoiceRows(invoice);
    assertThat(before).hasSize(1);

    update(id, request("شاحن جديد", cards, "Zain", "99", "5", "40")).andExpect(status().isOk());
    changeStatus(id, false).andExpect(status().isNoContent());

    assertThat(row(id)).isEqualTo("شاحن جديد|" + cards + "|Zain|99|5.000|40.000|false");
    assertThat(invoiceRows(invoice)).isEqualTo(before);
  }

  private List<Map<String, Object>> invoiceRows(long invoice) {
    return jdbc.queryForList(
        """
        SELECT to_jsonb(i)::text AS invoice, to_jsonb(t)::text AS item, to_jsonb(b)::text AS balance
        FROM invoices i JOIN invoice_items t ON t.invoice_id = i.id
          JOIN invoice_balances b ON b.invoice_id = i.id
        WHERE i.id = ?
        """,
        invoice);
  }

  @Test
  void aNewPriceIsLoggedAloneAndOnce() throws Exception {
    long id = insert(chargers, "شاحن", "Anker", "6251", null, "25", true);
    ProductRequest request = request("شاحن", chargers, "Anker", "6251", null, "24.5");
    update(id, request).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
    // A second click
    update(id, request).andExpect(status().isOk());
    assertThat(logs(id))
        .containsExactly("UPDATE {\"defaultPrice\": \"25.000\"} {\"defaultPrice\": \"24.500\"}");
  }

  /** #145: both opened the same product. */
  @Test
  void ofTwoEditsAtOnceTheSecondErasesNothing() throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    String seen = seen(id);
    assertThat(
            together(
                products::lockTable,
                List.of(
                    () -> code(update(id, request("شاحن", chargers, null, null, null, "6"), seen)),
                    () ->
                        code(
                            update(
                                id, request("شاحن", chargers, "Anker", null, null, "5"), seen)))))
        .containsExactlyInAnyOrder(200, 409);
    assertThat(row(id))
        .isIn(
            "شاحن|" + chargers + "|null|null|null|6.000|true",
            "شاحن|" + chargers + "|Anker|null|null|5.000|true");
    assertThat(logs(id)).hasSize(1);
  }

  @Test
  void aRefusedEditShowsThePresentValuesAndIsThenSavedOnPurpose() throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    String seen = seen(id);
    update(id, request("شاحن", chargers, "Anker", null, null, "6"), seen)
        .andExpect(status().isOk());
    ProductRequest mine = request("شاحن", chargers, null, null, null, "7");

    String refusal =
        update(id, mine, seen)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PRODUCT_CHANGED"))
            .andExpect(jsonPath("$.data.current.brand").value("Anker"))
            .andExpect(jsonPath("$.data.current.defaultPrice").value("6.000"))
            .andExpect(jsonPath("$.data.current.categoryId").value(chargers))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(row(id)).isEqualTo("شاحن|" + chargers + "|Anker|null|null|6.000|true");

    update(id, mine, JsonPath.read(refusal, "$.data.current.updatedAt")).andExpect(status().isOk());
    assertThat(row(id)).isEqualTo("شاحن|" + chargers + "|null|null|null|7.000|true");
  }

  /** The answer to the first was lost. */
  @Test
  void theSameEditAgainSucceeds() throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    String seen = seen(id);
    for (String price : List.of("6", "6.000")) {
      update(id, request("شاحن", chargers, null, null, null, price), seen)
          .andExpect(status().isOk());
    }
    assertThat(logs(id)).hasSize(1);
  }

  /** It changes no field that the request sends. ProductImageIT has the same for a photo. */
  @Test
  void theStatusIsNotAnEdit() throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    String seen = seen(id);
    changeStatus(id, false).andExpect(status().isNoContent());
    update(id, request("شاحن", chargers, null, null, null, "6"), seen).andExpect(status().isOk());
    assertThat(row(id)).endsWith("|6.000|false");
  }

  @Test
  void anEditWithoutWhatTheUserSawIsMalformed() throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    update(id, request("شاحن", chargers, null, null, null, "6"), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    assertThat(row(id)).contains("|5.000|");
  }

  /** The column is empty outside the card categories (database.md), and the log keeps the value. */
  @Test
  void outsideACardCategoryThereIsNoFaceValue() throws Exception {
    long id = insert(cards, "بطاقة", null, null, "5", "7", true);
    update(id, request("بطاقة", chargers, null, null, "5", "7")).andExpect(status().isOk());
    assertThat(row(id)).isEqualTo("بطاقة|" + chargers + "|null|null|null|7.000|true");
    assertThat(logs(id))
        .containsExactly(
            "UPDATE {\"faceValue\": \"5.000\", \"categoryName\": \"ألعاب\"}"
                + " {\"faceValue\": null, \"categoryName\": \"شواحن\"}");
  }

  // ---- the category at the same moment

  /** The change of the category is not committed yet when the request arrives. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aCategoryDeletedJustNowIsRefusedInItsField(boolean move) throws Exception {
    long id = insert(cards, "بطاقة", null, null, "5", "7", true);
    ProductRequest request = request("سلعة", chargers, null, null, null, "7");
    assertThat(
            together(
                () -> jdbc.update("DELETE FROM categories WHERE id = ?", chargers),
                List.of(() -> code(move ? update(id, request) : create(request)))))
        .containsExactly(422);
    refused(
        move ? update(id, request) : create(request),
        Map.of("categoryId", "التصنيف غير موجود. اختر تصنيفًا آخر"));
    assertThat(row(id)).startsWith("بطاقة|" + cards);
    assertThat(count("سلعة")).isZero();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aCategoryThatJustBecameACardCategoryAsksForTheFaceValue(boolean move) throws Exception {
    long other = insertCategory("سماعات", false);
    long id = insert(other, "سماعة", null, null, null, "7", true);
    ProductRequest request = request("سلعة", chargers, null, null, null, "7");
    assertThat(
            together(
                () -> jdbc.update("UPDATE categories SET is_card = true WHERE id = ?", chargers),
                List.of(() -> code(move ? update(id, request) : create(request)))))
        .containsExactly(422);
    assertThat(count("سلعة")).isZero();
  }

  /** The other order: the product is first, so the category waits and then is not empty. */
  @Test
  void aCategoryIsNotDeletedWhileAProductEntersIt() throws Exception {
    long id = insert(cards, "بطاقة", null, null, "5", "7", true);
    // Stops the product after its category is locked, until this work is committed
    List<Integer> answers =
        together(
            () -> jdbc.queryForList("SELECT 1 FROM products WHERE id = ? FOR UPDATE", id),
            List.of(
                () -> code(update(id, request("بطاقة", chargers, null, null, null, "7"))),
                () -> {
                  // Only when the first one holds its locks
                  waitUntilBlocked(1);
                  return code(removeCategory(chargers));
                }));
    assertThat(answers).containsExactly(200, 422);
    assertThat(row(id)).contains("|" + chargers + "|");
  }

  /** Every change at once, many times. A deadlock would answer with a 500. */
  @Test
  void productsAndCategoriesNeverBlockEachOther() throws Exception {
    long first = insert(chargers, "سلعة 1", null, null, null, "5", true);
    long second = insert(cards, "سلعة 2", null, null, "5", "5", true);
    List<Callable<Integer>> work = new ArrayList<>();
    for (int i = 0; i < 25; i++) {
      long to = i % 2 == 0 ? cards : chargers;
      long back = i % 2 == 0 ? chargers : cards;
      String name = "سلعة جديدة " + i;
      boolean active = i % 2 == 0;
      work.add(() -> code(update(first, request("سلعة 1", to, null, null, "5", "6"))));
      work.add(() -> code(update(second, request("سلعة 2", back, null, null, "5", "6"))));
      work.add(() -> code(changeStatus(first, active)));
      work.add(() -> code(create(request(name, to, null, null, "5", "6"))));
      work.add(() -> code(removeCategory(back)));
      work.add(() -> code(renameCategory(to, active)));
    }
    try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
      for (Future<Integer> answer : threads.invokeAll(work, 60, TimeUnit.SECONDS)) {
        assertThat(answer.get()).isIn(200, 201, 204, 404, 409, 422);
      }
    }
  }

  /** Each writes the whole row, so the later one must read what the earlier one wrote. */
  @Test
  void aPriceAndAStatusChangedAtOnceAreBothKept() throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    assertThat(
            together(
                products::lockTable,
                List.of(
                    () -> code(update(id, request("شاحن", chargers, null, null, null, "6"))),
                    () -> code(changeStatus(id, false)))))
        .containsExactly(200, 204);
    assertThat(row(id)).isEqualTo("شاحن|" + chargers + "|null|null|null|6.000|false");
    assertThat(logs(id)).hasSize(2);
  }

  // ---- status

  @Test
  void aProductIsStoppedAndActivatedAgainAndLoggedOnce() throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    for (boolean active : List.of(false, false, true, true)) {
      changeStatus(id, active).andExpect(status().isNoContent()).andExpect(content().string(""));
      assertThat(row(id)).endsWith("|" + active);
    }
    assertThat(logs(id))
        .containsExactly(
            "DEACTIVATE {\"active\": true} {\"active\": false}",
            "ACTIVATE {\"active\": false} {\"active\": true}");
  }

  @Test
  void aStatusMustBeSent() throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    send(post("/api/products/{id}/status", id), "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    assertThat(row(id)).endsWith("|true");
  }

  /** UC-03 */
  @Test
  void aProductCannotBeDeleted() throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    mvc.perform(delete("/api/products/{id}", id).with(authentication(token())).with(csrf()))
        .andExpect(status().isMethodNotAllowed());
    assertThat(count("شاحن")).isEqualTo(1);
  }

  @Test
  void anUnknownProductIsNotFound() throws Exception {
    ProductRequest request = request("شاحن", chargers, null, null, null, "5");
    for (ResultActions answer : List.of(update(-1, request), changeStatus(-1, false))) {
      answer
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }
  }

  /** NFR-07: PostgreSQL itself refuses the log. */
  @ParameterizedTest
  @ValueSource(strings = {"CREATE", "UPDATE", "DEACTIVATE"})
  void withoutItsLogNothingChanges(String action) throws Exception {
    long id = insert(chargers, "شاحن", null, null, null, "5", true);
    jdbc.execute(
        "ALTER TABLE audit_logs ADD CONSTRAINT no_logs CHECK (action <> '%s') NOT VALID"
            .formatted(action));
    try {
      assertThat(
              catchThrowable(() -> {
                switch (action) {
                  case "CREATE" -> create(request("آخر", chargers, null, null, null, "6"));
                  case "UPDATE" -> update(id, request("شاحن", chargers, null, null, null, "6"));
                  default -> changeStatus(id, false);
                }
              }))
          .isNotNull();
    } finally {
      jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT no_logs");
    }
    assertThat(row(id)).isEqualTo("شاحن|" + chargers + "|null|null|null|5.000|true");
    assertThat(count("آخر")).isZero();
  }

  // ---- helpers

  private long insertCategory(String name, boolean card) {
    return jdbc.queryForObject(
        "INSERT INTO categories (name, is_card) VALUES (?, ?) RETURNING id",
        Long.class,
        name,
        card);
  }

  private long insert(
      long categoryId,
      String name,
      String brand,
      String barcode,
      String faceValue,
      String price,
      boolean active) {
    return jdbc.queryForObject(
        """
        INSERT INTO products (category_id, name, brand, barcode, face_value, default_price,
          is_active)
        VALUES (?, ?, ?, ?, ?::numeric, ?::numeric, ?) RETURNING id
        """,
        Long.class,
        categoryId,
        name,
        brand,
        barcode,
        faceValue,
        price,
        active);
  }

  /** What the database holds, amounts included. */
  private String row(long id) {
    return jdbc.queryForObject(
        """
        SELECT concat_ws('|', name, category_id, coalesce(brand, 'null'),
          coalesce(barcode, 'null'), coalesce(face_value::text, 'null'), default_price::text,
          is_active::text)
        FROM products WHERE id = ?
        """,
        String.class,
        id);
  }

  private long idOf(String name) {
    return jdbc.queryForObject("SELECT id FROM products WHERE name = ?", Long.class, name);
  }

  private long count(String name) {
    return jdbc.queryForObject("SELECT count(*) FROM products WHERE name = ?", Long.class, name);
  }

  private static ProductRequest request(
      String name,
      long categoryId,
      String brand,
      String barcode,
      String faceValue,
      String defaultPrice) {
    return new ProductRequest(name, categoryId, brand, barcode, faceValue, defaultPrice, null);
  }

  private ResultActions search(String... parameters) throws Exception {
    MockHttpServletRequestBuilder request = get("/api/products");
    for (int i = 0; i < parameters.length; i += 2) {
      request.param(parameters[i], parameters[i + 1]);
    }
    return mvc.perform(request.with(authentication(token()))).andExpect(status().isOk());
  }

  private static ResultMatcher namesAre(String... names) {
    return jsonPath("$.items[*].name", contains(names));
  }

  private static void refused(ResultActions answer, Map<String, String> errors) throws Exception {
    answer
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors", is(errors)));
  }

  private static void taken(ResultActions answer, String code, String field, String message)
      throws Exception {
    answer
        .andExpect(status().isConflict())
        .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value(code))
        .andExpect(jsonPath("$.errors", is(Map.of(field, message))));
  }

  /** The requests start while this work is not committed, and go on when it is. */
  private List<Integer> together(Runnable work, List<Callable<Integer>> requests) throws Exception {
    List<Future<Integer>> answers = new ArrayList<>();
    try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
      tx.executeWithoutResult(status -> {
        work.run();
        requests.forEach(request -> answers.add(threads.submit(request)));
        waitUntilBlocked(requests.size());
      });
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> answer : answers) {
        statuses.add(answer.get(20, TimeUnit.SECONDS));
      }
      return statuses;
    }
  }

  private void waitUntilBlocked(int requests) {
    Instant limit = Instant.now().plus(Duration.ofSeconds(20));
    while (jdbc.queryForObject(
            "SELECT count(DISTINCT pid) FROM pg_locks WHERE NOT granted", Integer.class)
        < requests) {
      assertThat(Instant.now()).as("not all the requests waited").isBefore(limit);
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private ResultActions create(ProductRequest request) throws Exception {
    return send(post("/api/products"), json(request));
  }

  /** From the values as they are now. */
  private ResultActions update(long id, ProductRequest request) throws Exception {
    return update(id, request, seen(id));
  }

  private ResultActions update(long id, ProductRequest request, String seen) throws Exception {
    Map<String, Object> edit =
        new HashMap<>(JsonPath.<Map<String, Object>>read(json(request), "$"));
    edit.put("updatedAt", seen);
    return send(put("/api/products/{id}", id), json(edit));
  }

  /** The moment that the list gives to the form. */
  private String seen(long id) throws Exception {
    String name =
        jdbc.queryForList("SELECT name FROM products WHERE id = ?", String.class, id).stream()
            .findFirst()
            .orElse("-");
    String list = search("q", name).andReturn().getResponse().getContentAsString();
    List<String> found = JsonPath.read(list, "$.items[?(@.id == %d)].updatedAt".formatted(id));
    return found.isEmpty() ? Instant.EPOCH.toString() : found.getFirst();
  }

  private ResultActions changeStatus(long id, boolean active) throws Exception {
    return send(post("/api/products/{id}/status", id), "{\"active\": %s}".formatted(active));
  }

  private ResultActions renameCategory(long id, boolean card) throws Exception {
    Instant seen = categories.findById(id).orElseThrow().getUpdatedAt();
    return send(
        put("/api/categories/{id}", id), json(new CategoryRequest("تصنيف " + id, card, seen)));
  }

  private ResultActions removeCategory(long id) throws Exception {
    return mvc.perform(
        delete("/api/categories/{id}", id).with(authentication(token())).with(csrf()));
  }

  private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
    return mvc.perform(
        request
            .with(authentication(token()))
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private UsernamePasswordAuthenticationToken token() {
    return UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of());
  }

  private static String json(Object request) {
    return new JsonMapper().writeValueAsString(request);
  }

  private static int code(ResultActions answer) {
    return answer.andReturn().getResponse().getStatus();
  }

  /** What was written about this product by the user of this test. */
  private List<String> logs(long id) {
    return jdbc.query(
        """
        SELECT action, old_values::text, new_values::text FROM audit_logs
        WHERE entity_type = 'PRODUCT' AND entity_id = ? AND user_id = ? ORDER BY id
        """,
        (row, n) -> row.getString(1) + " " + row.getString(2) + " " + row.getString(3),
        id,
        actor.id());
  }
}
