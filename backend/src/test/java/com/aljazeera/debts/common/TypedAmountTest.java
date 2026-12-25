package com.aljazeera.debts.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class TypedAmountTest {

  @ParameterizedTest
  @CsvSource({
    "0, 0",
    "0.001, 0.001",
    "8.52, 8.52",
    "999999999.999, 999999999.999",
    "' 150.5 ', 150.5",
    "١٥٠٫٥, 150.5",
    "٣.٢٥, 3.25"
  })
  void anAmountKeepsItsExactValue(String typed, BigDecimal amount) {
    assertThat(TypedAmount.parse(typed)).contains(amount);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        " ",
        "-1",
        "+1",
        "1.",
        ".5",
        "1.0001",
        "1,000",
        "1 000",
        "1e3",
        "1000000000",
        "abc",
        "NaN",
        "1.5د"
      })
  void anythingElseIsRefusedAndNotRounded(String typed) {
    assertThat(TypedAmount.parse(typed)).isEmpty();
  }

  @Test
  void aPositiveAmountIsMoreThanZero() {
    assertThat(TypedAmount.parsePositive("0.000")).isEmpty();
    assertThat(TypedAmount.parsePositive("0.001")).contains(new BigDecimal("0.001"));
  }
}
