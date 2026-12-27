package com.aljazeera.debts.products;

import java.time.Instant;

/**
 * A category as typed by the user.
 *
 * @param card its products are recharge cards, which need a face value (BR-24)
 * @param updatedAt for an edit, from the values that the user saw. A new category has none
 */
record CategoryRequest(String name, boolean card, Instant updatedAt) {}
