package com.aljazeera.debts.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.boot.jackson.JacksonComponent;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

/** Every amount in an answer is text with three decimals, such as "150.000". Never rounded. */
@JacksonComponent
class MoneySerializer extends ValueSerializer<BigDecimal> {

  @Override
  public void serialize(BigDecimal amount, JsonGenerator json, SerializationContext context) {
    json.writeString(amount.setScale(3, RoundingMode.UNNECESSARY).toPlainString());
  }
}
