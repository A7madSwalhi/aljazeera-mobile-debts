package com.aljazeera.debts.products;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.common.AbstractRepositoryIT;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ProductRepositoryIT extends AbstractRepositoryIT {

  @Autowired private ProductRepository products;
  @Autowired private CategoryRepository categories;

  @Test
  void aSavedCardKeepsBothAmountsExact() {
    Category category = categories.save(new Category("بطاقات تجريبية", true, NOW));
    Product card =
        new Product(
            category,
            "بطاقة 0.001",
            "Zain",
            "6251",
            new BigDecimal("0.001"),
            new BigDecimal("999999999.999"),
            NOW);
    Long id = products.save(card).getId();
    flushAndClear();

    Product product = products.findById(id).orElseThrow();

    assertThat(product.getId()).isEqualTo(id);
    assertThat(product.getCategory().getId()).isEqualTo(category.getId());
    assertThat(product.getCategory().getName()).isEqualTo("بطاقات تجريبية");
    assertThat(product.getCategory().isCard()).isTrue();
    assertThat(product.getName()).isEqualTo("بطاقة 0.001");
    assertThat(product.getBrand()).isEqualTo("Zain");
    assertThat(product.getBarcode()).isEqualTo("6251");
    assertThat(product.getFaceValue()).isEqualTo("0.001");
    assertThat(product.getDefaultPrice()).isEqualTo("999999999.999");
    assertThat(product.getImagePath()).isNull();
    assertThat(product.isActive()).isTrue();
    assertThat(product.getCreatedAt()).isEqualTo(NOW);
  }

  @Test
  void theSeedIsReadable() {
    assertThat(categories.findAll()).hasSize(4);
    assertThat(products.findAll())
        .hasSize(250)
        .allSatisfy(p -> assertThat(p.getDefaultPrice()).isPositive());
  }
}
