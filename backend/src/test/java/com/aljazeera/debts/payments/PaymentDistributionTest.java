package com.aljazeera.debts.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.invoices.InvoiceType;
import com.aljazeera.debts.payments.PaymentDistribution.Open;
import com.aljazeera.debts.payments.PaymentDistribution.Part;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PaymentDistributionTest {

  /** TC-07, and every edge between the two invoices. */
  @ParameterizedTest
  @CsvSource({
    "0.001,   1=0.001",
    "39.999,  1=39.999",
    "40,      1=40",
    "40.001,  1=40.000 2=0.001",
    "70.000,  1=40.000 2=30.000",
    "139.999, 1=40.000 2=99.999",
    "140.000, 1=40.000 2=100.000"
  })
  void theOldestInvoiceIsPaidFirst(String amount, String expected) {
    assertThat(pay(amount, open(2, "2026-12-01", "100.000"), open(1, "2026-11-15", "40.000")))
        .isEqualTo(expected);
  }

  @Test
  void onTheSameDayTheSmallerNumberIsFirst() {
    assertThat(
            pay(
                "25",
                open(1010, "2026-12-01", "10"),
                open(1009, "2026-12-01", "10"),
                open(999, "2026-12-01", "10")))
        .isEqualTo("999=10 1009=10 1010=5");
  }

  /** BR-25: its number is newer than the numbers of the sales. */
  @Test
  void anOldDebtTakesItsPlaceByItsDate() {
    Open oldDebt =
        new Open(
            9L,
            9L,
            InvoiceType.OPENING_BALANCE,
            LocalDate.parse("2026-11-20"),
            new BigDecimal("30"));
    assertThat(pay("60", open(1, "2026-11-15", "20"), open(2, "2026-12-01", "20"), oldDebt))
        .isEqualTo("1=20 9=30 2=10");
  }

  @Test
  void aPaidInvoiceGetsNoPart() {
    assertThat(pay("10", open(1, "2026-11-15", "0.000"), open(2, "2026-12-01", "10.000")))
        .isEqualTo("2=10");
  }

  /** BR-03, BR-04, with amounts that a double cannot hold. */
  @Test
  void thePartsAlwaysAddUpToTheAmount() {
    Random random = new Random(26);
    for (int round = 0; round < 500; round++) {
      List<Open> invoices = new ArrayList<>();
      for (int i = 1; i <= 1 + random.nextInt(8); i++) {
        invoices.add(
            open(
                i,
                "2026-12-0" + (1 + random.nextInt(9)),
                BigDecimal.valueOf(1 + random.nextInt(99_999), 3).toString()));
      }
      Collections.shuffle(invoices, random);
      BigDecimal total = PaymentDistribution.total(invoices);
      BigDecimal amount =
          BigDecimal.valueOf(1 + random.nextInt(total.unscaledValue().intValueExact()), 3);

      List<Part> parts = PaymentDistribution.oldestFirst(amount, invoices);

      assertThat(parts.stream().map(Part::amount).reduce(BigDecimal.ZERO, BigDecimal::add))
          .isEqualTo(amount);
      assertThat(parts)
          .allSatisfy(part ->
              assertThat(part.amount())
                  .isPositive()
                  .isLessThanOrEqualTo(part.invoice().remaining()));
      // All but the last are paid in full, or an older one was skipped
      assertThat(parts.subList(0, parts.size() - 1))
          .allSatisfy(part -> assertThat(part.amount()).isEqualTo(part.invoice().remaining()));
    }
  }

  /** TC-05. The caller refuses it before, with a message. */
  @ParameterizedTest
  @ValueSource(strings = {"150.001", "0", "-1"})
  void anAmountThatDoesNotFitIsNotDistributed(String amount) {
    List<Open> invoices = List.of(open(1, "2026-11-15", "150.000"));
    assertThatThrownBy(() -> PaymentDistribution.oldestFirst(new BigDecimal(amount), invoices))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void withoutInvoicesNothingRemains() {
    assertThat(PaymentDistribution.total(List.of())).isZero();
  }

  private static Open open(long no, String date, String remaining) {
    return new Open(no, no, InvoiceType.SALE, LocalDate.parse(date), new BigDecimal(remaining));
  }

  /** As number=amount, in the order of the answer. */
  private static String pay(String amount, Open... invoices) {
    return String.join(
        " ",
        PaymentDistribution.oldestFirst(new BigDecimal(amount), List.of(invoices)).stream()
            .map(part -> part.invoice().invoiceNo() + "=" + part.amount().toPlainString())
            .toList());
  }
}
