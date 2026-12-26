package com.aljazeera.debts.common;

import java.util.Optional;

/**
 * Why an invoice or a payment was voided. It is never optional (BR-05). The page repeats this in
 * frontend/src/void-reason.ts.
 */
public final class VoidReason {

  /** What the column holds. */
  private static final int MAX_LENGTH = 300;

  private VoidReason() {}

  /**
   * @param clean from {@link TypedText#clean}
   * @return the Arabic message of the problem, or empty
   */
  public static Optional<String> check(String clean) {
    if (clean.isEmpty()) {
      return Optional.of("اكتب السبب");
    }
    return clean.length() <= MAX_LENGTH
        ? Optional.empty()
        : Optional.of("السبب 300 حرف على الأكثر");
  }
}
