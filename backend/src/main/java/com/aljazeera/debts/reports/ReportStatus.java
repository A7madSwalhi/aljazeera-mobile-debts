package com.aljazeera.debts.reports;

/** Of an invoice, or of the invoices of a customer in the period. */
enum ReportStatus {
  /** Something remains. */
  OPEN("remaining > 0", "عليها متبقٍ"),
  /** Something remains, on a customer who is late by BR-21. */
  LATE("remaining > 0 AND late", "متأخرة"),
  /** Sold below the original price (BR-20). */
  DISCOUNTED("discount > 0", "فيها خصم");

  final String condition;
  final String words;

  ReportStatus(String condition, String words) {
    this.condition = condition;
    this.words = words;
  }
}
