package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class OpeningBalanceRulesTest {

  private static final LocalDate TODAY = LocalDate.parse("2026-12-26");

  @ParameterizedTest
  @ValueSource(strings = {"0.001", "40", "٤٠٫٥", " 40.500 ", "999999999.999"})
  void anAmountMoreThanZeroIsAccepted(String amount) {
    assertThat(OpeningBalanceRules.checkAmount(amount)).isEmpty();
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "0", "0.000", "-5", "1.0001", "1000000000", "1e3", "40 د.أ"})
  void anyOtherAmountIsRefused(String amount) {
    assertThat(OpeningBalanceRules.checkAmount(amount))
        .contains("أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "null",
      value = {
        "null, اختر تاريخ الدين",
        "2026-12-27, تاريخ الدين لا يمكن أن يكون في المستقبل",
        "+999999-01-01, تاريخ الدين لا يمكن أن يكون في المستقبل",
        "2026-12-26, null",
        "1900-01-01, null",
        "1899-12-31, 'اكتب سنة التاريخ بأربعة أرقام، مثل 2026'",
        "0026-12-01, 'اكتب سنة التاريخ بأربعة أرقام، مثل 2026'",
      })
  void theDateIsTodayOrEarlier(LocalDate date, String error) {
    assertThat(OpeningBalanceRules.checkDate(date, TODAY).orElse(null)).isEqualTo(error);
  }

  @Test
  void theDebtOfAStoppedCustomerIsFromBeforeToday() {
    assertThat(OpeningBalanceRules.checkDateOfInactive(TODAY.minusDays(1), TODAY)).isEmpty();
    assertThat(OpeningBalanceRules.checkDateOfInactive(TODAY, TODAY))
        .contains("هذا الزبون موقوف. اختر تاريخًا قبل اليوم، أو فعّله أولًا");
  }

  @Test
  void theNotesFitInTheirColumn() {
    assertThat(OpeningBalanceRules.checkNotes("")).isEmpty();
    assertThat(OpeningBalanceRules.checkNotes("ص".repeat(500))).isEmpty();
    assertThat(OpeningBalanceRules.checkNotes("ص".repeat(501)))
        .contains("الملاحظة 500 حرف على الأكثر");
  }
}
