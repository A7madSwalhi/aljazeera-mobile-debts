package com.aljazeera.debts.reports;

/** What the filter "more than" measures in the reports of the customers and the invoices. */
enum AmountBasis {
  REMAINING("remaining", "المتبقي"),
  TOTAL("total", "المجموع");

  final String column;
  final String words;

  AmountBasis(String column, String words) {
    this.column = column;
    this.words = words;
  }
}
