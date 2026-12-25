package com.aljazeera.debts.products;

import com.aljazeera.debts.common.TypedText;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

/**
 * Which products a search finds.
 *
 * @param q words as typed, each a part of the name, brand or barcode. Empty means all the products
 * @param categoryId null for every category
 * @param brand exactly, or empty for every brand
 * @param active null for both
 */
record ProductFilter(String q, Long categoryId, String brand, Boolean active)
    implements Specification<Product> {

  /** Each word is a condition of its own, and nobody types more than these. */
  private static final int MAX_WORDS = 20;

  @Override
  public Predicate toPredicate(
      Root<Product> product, CriteriaQuery<?> query, CriteriaBuilder builder) {
    List<Predicate> conditions = new ArrayList<>();
    String words = TypedText.toLatinDigits(TypedText.clean(q)).toLowerCase(Locale.ROOT);
    if (!words.isEmpty()) {
      Expression<String> text = searchedText(product, builder);
      for (String word : words.split(" ", MAX_WORDS)) {
        // Not LIKE, so that % and _ mean themselves
        conditions.add(builder.greaterThan(builder.locate(text, word), 0));
      }
    }
    if (categoryId != null) {
      conditions.add(builder.equal(product.get("category").get("id"), categoryId));
    }
    if (!brand.isEmpty()) {
      conditions.add(builder.equal(product.get("brand"), brand));
    }
    if (active != null) {
      conditions.add(builder.equal(product.get("active"), active));
    }
    return builder.and(conditions.toArray(Predicate[]::new));
  }

  /** In lower case and with the digits 0-9. No word has a space, so none matches across fields. */
  private static Expression<String> searchedText(Root<Product> product, CriteriaBuilder builder) {
    Expression<String> text = product.get("name");
    for (String optional : List.of("brand", "barcode")) {
      Expression<String> value = builder.coalesce(product.<String>get(optional), "");
      text = builder.concat(builder.concat(text, " "), value);
    }
    return builder.lower(
        builder.function(
            "translate",
            String.class,
            text,
            builder.literal("٠١٢٣٤٥٦٧٨٩"),
            builder.literal("0123456789")));
  }
}
