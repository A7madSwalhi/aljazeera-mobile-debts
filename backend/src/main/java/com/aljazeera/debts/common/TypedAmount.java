package com.aljazeera.debts.common;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/** An amount as people type it: ١٥٠٫٥ is 150.5. The frontend repeats the check on the text. */
public final class TypedAmount {

  /** What fits in numeric(12,3). */
  private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,9}(\\.[0-9]{1,3})?");

  /** Whole thousands apart: 1,250 or 12,500.75. Also with the Arabic commas. */
  private static final Pattern GROUPED =
      Pattern.compile("[1-9][0-9]{0,2}([,٬،][0-9]{3})+([.٫][0-9]{1,3})?");

  private TypedAmount() {}

  /** Empty if the text is not zero or more with at most three decimals. Nothing is rounded. */
  public static Optional<BigDecimal> parse(String text) {
    String latin = TypedText.toLatinDigits(TypedText.clean(text)).replace('٫', '.');
    return AMOUNT.matcher(latin).matches() ? Optional.of(new BigDecimal(latin)) : Optional.empty();
  }

  /**
   * An amount in a search, more than zero. It may be copied with commas between the thousands or
   * with spaces. Digits after a zero, such as 0790, are part of a phone and not an amount.
   */
  public static Optional<BigDecimal> parseSearched(String text) {
    String number = TypedText.toNumberText(text);
    if (GROUPED.matcher(number).matches()) {
      number = number.replaceAll("[,٬،]", "");
    }
    return number.matches("0[0-9].*") ? Optional.empty() : parsePositive(number);
  }

  /** The same for an amount that must be more than zero. */
  public static Optional<BigDecimal> parsePositive(String text) {
    return parse(text).filter(amount -> amount.signum() > 0);
  }
}
