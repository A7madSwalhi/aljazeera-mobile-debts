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

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "90           | 90",
        "90.000       | 90",
        "٩٠           | 90",
        "٩٠٫٥         | 90.5",
        "1,250.5      | 1250.5",
        "١٬٢٥٠٫٥      | 1250.5",
        "١،٢٥٠        | 1250",
        "12,345,678.9 | 12345678.9",
        "' 1 250 '    | 1250",
        "0.250        | 0.25"
      })
  void aSearchedAmountMayHaveItsThousandsApart(String typed, BigDecimal amount) {
    assertThat(TypedAmount.parseSearched(typed))
        .get()
        .satisfies(found -> assertThat(found).isEqualByComparingTo(amount));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        "0",
        "0.000",
        "0790",
        "00.5",
        "1,25",
        "1,2500",
        "12,34,567",
        ",250",
        "0,250",
        "1,250,",
        "1.250,5",
        "1,250.0001",
        "1,234,567,890",
        "90 د.أ",
        "-90",
        "محمد"
      })
  void otherwiseASearchHasNoAmount(String typed) {
    assertThat(TypedAmount.parseSearched(typed)).isEmpty();
  }
}
