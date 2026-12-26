package com.aljazeera.debts.products;

import java.math.BigDecimal;

/**
 * A product to sell in an invoice. No more fields here: the user may be one who may not see the
 * products.
 *
 * @param active false only for a barcode, to say that this product is stopped
 */
record ProductChoice(Long id, String name, BigDecimal defaultPrice, boolean active) {

  static ProductChoice of(Product product) {
    return new ProductChoice(
        product.getId(), product.getName(), product.getDefaultPrice(), product.isActive());
  }
}
