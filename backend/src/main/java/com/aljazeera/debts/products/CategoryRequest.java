package com.aljazeera.debts.products;

/**
 * A category as typed by the user.
 *
 * @param card its products are recharge cards, which need a face value (BR-24)
 */
record CategoryRequest(String name, boolean card) {}
