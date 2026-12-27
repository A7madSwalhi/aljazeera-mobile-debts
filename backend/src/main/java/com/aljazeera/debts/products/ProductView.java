package com.aljazeera.debts.products;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A line of the products list.
 *
 * @param faceValue the credit of a recharge card, null for any other product
 * @param image null without a photo. It changes with the photo, so the browser never shows an old
 *     one
 * @param updatedAt sent back with an edit, to notice one that was saved since
 */
record ProductView(
    Long id,
    String name,
    Long categoryId,
    String categoryName,
    String brand,
    String barcode,
    BigDecimal faceValue,
    BigDecimal defaultPrice,
    boolean active,
    String image,
    Instant updatedAt) {

  /** Its category must be loaded, or each line takes a query. */
  static ProductView of(Product product) {
    return new ProductView(
        product.getId(),
        product.getName(),
        product.getCategory().getId(),
        product.getCategory().getName(),
        product.getBrand(),
        product.getBarcode(),
        product.getFaceValue(),
        product.getDefaultPrice(),
        product.isActive(),
        product.getImagePath(),
        product.getUpdatedAt());
  }
}
