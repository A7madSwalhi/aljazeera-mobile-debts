package com.aljazeera.debts.common;

/**
 * A warning that the user may accept. The name is part of the API: it comes back in {@code
 * confirmed} when the user goes on.
 */
public enum Warning {
  /** Another customer has the same phone. */
  DUPLICATE_PHONE,
  /** A product is sold for more or less than its current price (BR-18). */
  PRICE_DIFFERS,
  /** The customer paid the same amount a few minutes ago (BR-11). */
  SIMILAR_PAYMENT
}
