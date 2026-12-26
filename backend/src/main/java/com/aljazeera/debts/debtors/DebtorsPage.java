package com.aljazeera.debts.debtors;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The home page (UC-07): the totals of the shop, and one page of the debtors as in {@link
 * com.aljazeera.debts.common.PageView}.
 *
 * @param totals of all the debtors, whatever the search
 */
record DebtorsPage(Totals totals, List<Debtor> items, int page, int size, long total) {

  /**
   * @param debt what all the customers owe
   * @param lateDebt what the late ones owe
   * @param collectedToday the payments of today, or null for a reader who may not see payments
   * @param debtors how many customers owe
   */
  record Totals(BigDecimal debt, BigDecimal lateDebt, BigDecimal collectedToday, long debtors) {}

  /**
   * @param lastPayment null for a customer who never paid, and for a reader who may not see
   *     payments
   * @param late by BR-21
   */
  record Debtor(
      Long id,
      String fullName,
      String phone,
      LocalDate lastPayment,
      boolean late,
      BigDecimal remaining) {}
}
