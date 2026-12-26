package com.aljazeera.debts.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

class MoneySerializerTest {

  private final JsonMapper json =
      JsonMapper.builder()
          .addModule(new SimpleModule().addSerializer(BigDecimal.class, new MoneySerializer()))
          .build();

  @ParameterizedTest
  @CsvSource({
    "150, 150.000",
    "0, 0.000",
    "85.5, 85.500",
    "0.001, 0.001",
    "1E+3, 1000.000",
    "999999999.999, 999999999.999"
  })
  void anAmountIsTextWithThreeDecimals(BigDecimal amount, String text) {
    assertThat(json.writeValueAsString(List.of(amount))).isEqualTo("[\"" + text + "\"]");
  }

  @Test
  void aFourthDecimalIsNeverRoundedAway() {
    assertThatThrownBy(() -> json.writeValueAsString(new BigDecimal("0.0001")))
        .isInstanceOf(ArithmeticException.class);
  }
}
