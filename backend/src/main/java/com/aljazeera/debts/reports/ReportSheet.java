package com.aljazeera.debts.reports;

import java.util.List;

/**
 * A report as it is printed, all in words. {@link ReportSheets} fills it and {@link
 * ReportPdfWriter} draws it.
 *
 * @param fileName without the day and the extension
 * @param period beside the title
 * @param subtitle under the title
 */
record ReportSheet(
    String fileName,
    String title,
    String period,
    String subtitle,
    List<Total> totals,
    List<Section> sections,
    String note) {

  record Total(String label, String value) {}

  /**
   * @param heading above the tables, and again on each page that they continue on. Null for none
   */
  record Section(Heading heading, List<Table> tables) {

    int rowCount() {
      return tables.stream().mapToInt(table -> table.rows().size()).sum();
    }
  }

  record Heading(String name, String day, List<Total> amounts) {}

  /**
   * @param sums the last line of the table, or empty
   * @param note instead of a table without rows
   */
  record Table(List<Column> columns, List<List<String>> rows, List<String> sums, String note) {}

  /**
   * @param width in millimetres, all together 180
   */
  record Column(String name, float width, Style style) {}

  enum Style {
    /** Breaks into lines. */
    TEXT,
    BOLD_TEXT,
    /** Stays in one line. A longer one becomes smaller. */
    NUMBER
  }

  int rowCount() {
    return sections.stream().mapToInt(Section::rowCount).sum();
  }
}
