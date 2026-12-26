package com.aljazeera.debts.printing;

import com.aljazeera.debts.payments.PaymentMethod;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;

/** Values as they are on the pages, for the paper. */
public final class PrintedWords {

  public static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/uuuu");

  private PrintedWords() {}

  /** Always with three decimals. */
  public static String money(BigDecimal amount) {
    return amount.setScale(3, RoundingMode.UNNECESSARY).toPlainString();
  }

  public static String receipt(Long receiptNo) {
    return "R-" + receiptNo;
  }

  public static String method(PaymentMethod method) {
    return switch (method) {
      case CASH -> "نقدًا";
      case CLIQ -> "كليك";
      case OTHER -> "أخرى";
    };
  }
}
