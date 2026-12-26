package com.aljazeera.debts.reports;

/**
 * Which days a report is about. The server decides what today is, so a saved link moves with it.
 */
enum ReportPeriod {
  ALL,
  TODAY,
  MONTH,
  YEAR,
  /** From one day to another, with both of them. */
  BETWEEN
}
