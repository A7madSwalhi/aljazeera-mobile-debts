package com.aljazeera.debts.products;

import java.time.Instant;

/**
 * A product as typed by the user.
 *
 * @param brand optional
 * @param barcode optional
 * @param faceValue the credit of a recharge card, as text. Ignored outside a card category (BR-24)
 * @param defaultPrice the selling price, as text
 * @param updatedAt for an edit, from the values that the user saw. A new product has none
 */
record ProductRequest(
    String name,
    Long categoryId,
    String brand,
    String barcode,
    String faceValue,
    String defaultPrice,
    Instant updatedAt) {}
