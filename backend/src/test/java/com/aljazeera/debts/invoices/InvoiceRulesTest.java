package com.aljazeera.debts.invoices;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class InvoiceRulesTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);

  @ParameterizedTest
  @CsvSource({"1, 1", "' 12 ', 12", "٢٠, 20", "007, 7", "2147483647, 2147483647"})
  void aQuantityIsAWholeNumberThatFitsTheColumn(String typed, int quantity) {
    assertThat(InvoiceRules.parseQuantity(typed)).contains(quantity);
    assertThat(InvoiceRules.checkQuantity(typed)).isEmpty();
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {"", "0", "-1", "+1", "1.0", "1.5", "1,000", "1 2", "1e3", "2147483648", "x"})
  void anyOtherQuantityIsRefusedAndNotCut(String typed) {
    assertThat(InvoiceRules.checkQuantity(typed)).contains("أدخل كمية صحيحة أكبر من صفر");
  }

  @Test
  void aQuantityWithTooManyDigitsIsRefused() {
    assertThat(InvoiceRules.checkQuantity("99999999999999999999")).isPresent();
  }

  @Test
  void aPriceIsMoreThanZeroWithThreeDecimals() {
    assertThat(InvoiceRules.checkUnitPrice("0.001")).isEmpty();
    assertThat(InvoiceRules.checkUnitPrice("٦٫٥٥")).isEmpty();
    for (String wrong : new String[] {null, "", "0", "0.000", "-1", "1.0001", "1000000000"}) {
      assertThat(InvoiceRules.checkUnitPrice(wrong))
          .contains("أدخل سعرًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
    }
  }

  @Test
  void theTotalFitsTheColumn() {
    assertThat(InvoiceRules.checkTotal(new BigDecimal("999999999.999"))).isEmpty();
    assertThat(InvoiceRules.checkTotal(new BigDecimal("1000000000"))).isPresent();
  }

  /** BR-08, at both edges. */
  @Test
  void theFirstPaymentIsMoreThanZeroAndLessThanTheTotal() {
    BigDecimal total = new BigDecimal("260");
    assertThat(InvoiceRules.checkFirstPayment("0.001")).isEmpty();
    assertThat(InvoiceRules.checkFirstPayment("0.000")).isPresent();
    assertThat(InvoiceRules.checkFirstPayment(new BigDecimal("259.999"), total)).isEmpty();
    assertThat(InvoiceRules.checkFirstPayment(new BigDecimal("260.000"), total)).isPresent();
  }

  @Test
  void theDueDateIsOptionalAndNotBeforeTheInvoice() {
    assertThat(InvoiceRules.checkDueDate(null, TODAY)).isEmpty();
    assertThat(InvoiceRules.checkDueDate(TODAY, TODAY)).isEmpty();
    assertThat(InvoiceRules.checkDueDate(TODAY.minusDays(1), TODAY)).isPresent();
  }

  /** BR-15 */
  @Test
  void theInvoiceIsOfTodayOrOfAPastDay() {
    assertThat(InvoiceRules.checkInvoiceDate(TODAY, TODAY)).isEmpty();
    assertThat(InvoiceRules.checkInvoiceDate(TODAY.minusYears(5), TODAY)).isEmpty();
    assertThat(InvoiceRules.checkInvoiceDate(LocalDate.of(1900, 1, 1), TODAY)).isEmpty();
    assertThat(InvoiceRules.checkInvoiceDate(TODAY.plusDays(1), TODAY))
        .contains("تاريخ الفاتورة لا يمكن أن يكون في المستقبل");
    assertThat(InvoiceRules.checkInvoiceDate(LocalDate.of(26, 12, 25), TODAY))
        .contains("اكتب سنة التاريخ بأربعة أرقام، مثل 2026");
  }
}
