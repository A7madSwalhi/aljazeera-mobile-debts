package com.aljazeera.debts.products;

/**
 * A product as typed by the user.
 *
 * @param brand optional
 * @param barcode optional
 * @param faceValue the credit of a recharge card, as text. Ignored outside a card category (BR-24)
 * @param defaultPrice the selling price, as text
 */
record ProductRequest(
    String name,
    Long categoryId,
    String brand,
    String barcode,
    String faceValue,
    String defaultPrice) {}
