package com.aljazeera.debts.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentDistribution.Open;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PaymentRulesTest {

  private static final LocalDate TODAY = LocalDate.parse("2026-12-26");

  @ParameterizedTest
  @ValueSource(strings = {"0.001", "150", "١٥٠٫٥", " 5 ", "999999999.999"})
  void anAmountOfMoreThanZeroIsAccepted(String typed) {
    assertThat(PaymentRules.checkAmount(typed)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "0", "0.000", "-1", "1.0001", "1,000", "x", "1000000000"})
  void anythingElseIsNot(String typed) {
    assertThat(PaymentRules.checkAmount(typed))
        .contains("أدخل مبلغًا أكبر من صفر، بثلاث منازل عشرية كحد أقصى");
  }

  /** TC-05, TC-06 */
  @Test
  void theRemainingAmountIsTheMost() {
    BigDecimal remaining = new BigDecimal("150.0");
    assertThat(PaymentRules.checkRemaining(new BigDecimal("150"), remaining, false)).isEmpty();
    assertThat(PaymentRules.checkRemaining(new BigDecimal("150.001"), remaining, false))
        .contains("المبلغ أكبر من المتبقي على الزبون، وهو 150.000 د.أ");
  }

  /** TC-28 */
  @Test
  void whatRemainsOnTheChosenInvoicesIsTheMost() {
    BigDecimal remaining = new BigDecimal("110");
    assertThat(PaymentRules.checkRemaining(new BigDecimal("110"), remaining, true)).isEmpty();
    assertThat(PaymentRules.checkRemaining(new BigDecimal("120"), remaining, true))
        .contains("المبلغ أكبر من المتبقي على الفواتير المختارة، وهو 110.000 د.أ");
  }

  @Test
  void aChoiceIsOfDifferentInvoices() {
    assertThat(PaymentRules.checkChoice(List.of(1L, 2L))).isEmpty();
    assertThat(PaymentRules.checkChoice(List.of())).contains("اختر فاتورة واحدة على الأقل");
    assertThat(PaymentRules.checkChoice(List.of(1L, 2L, 1L)))
        .contains("اختيرت الفاتورة نفسها أكثر من مرة");
  }

  @Test
  void theDayIsNotInTheFuture() {
    assertThat(PaymentRules.checkDate(TODAY, TODAY)).isEmpty();
    assertThat(PaymentRules.checkDate(TODAY.plusDays(1), TODAY))
        .contains("تاريخ الدفعة لا يمكن أن يكون في المستقبل");
  }

  /** TC-24 */
  @Test
  void theDayIsNotBeforeTheInvoice() {
    assertThat(PaymentRules.checkInvoiceDate(TODAY, invoice(InvoiceType.SALE))).isEmpty();
    assertThat(PaymentRules.checkInvoiceDate(TODAY.minusDays(1), invoice(InvoiceType.SALE)))
        .contains("تاريخ الدفعة قبل تاريخ الفاتورة 1042، وهو 26/12/2026");
    assertThat(
            PaymentRules.checkInvoiceDate(TODAY.minusDays(1), invoice(InvoiceType.OPENING_BALANCE)))
        .contains("تاريخ الدفعة قبل تاريخ الدين القديم 1042، وهو 26/12/2026");
  }

  /** The words of the design. */
  @Test
  void whatRemainsWithoutTheWrongPaymentIsTheMost() {
    BigDecimal remaining = new BigDecimal("200");
    BigDecimal more = new BigDecimal("200.001");
    assertThat(PaymentRules.checkRemainingAfterVoid(remaining, remaining, false)).isEmpty();
    assertThat(PaymentRules.checkRemainingAfterVoid(more, remaining, false))
        .contains("المبلغ أكبر من المتبقي بعد إلغاء الدفعة، وهو 200.000 د.أ");
    assertThat(PaymentRules.checkRemainingAfterVoid(more, remaining, true))
        .contains("المبلغ أكبر من المتبقي على فواتير هذه الدفعة بعد إلغائها، وهو 200.000 د.أ");
  }

  private static Open invoice(InvoiceType type) {
    return new Open(1L, 1042L, type, TODAY, BigDecimal.ONE);
  }
}
