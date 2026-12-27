package com.aljazeera.debts.printing;

import java.util.List;

/**
 * A report, an invoice or a receipt as it is printed, all in words. {@link SheetWriter} draws it.
 *
 * @param fileName without the day and the extension
 * @param number of an invoice or a receipt, after the title. Empty for a report
 * @param period beside the title, or the day of an invoice or a receipt
 * @param subtitle under the title
 */
public record Sheet(
    String fileName,
    String title,
    String number,
    String period,
    String subtitle,
    List<Total> totals,
    List<Section> sections,
    String note) {

  public record Total(String label, String value) {}

  /**
   * @param heading above the tables, and again on each page that they continue on. Null for none
   */
  public record Section(Heading heading, List<Table> tables) {

    int rowCount() {
      return tables.stream().mapToInt(table -> table.rows().size()).sum();
    }
  }

  public record Heading(String name, String day, List<Total> amounts) {}

  /**
   * @param sums the last line of the table, or empty
   * @param note instead of a table without rows
   */
  public record Table(
      List<Column> columns, List<List<String>> rows, List<String> sums, String note) {}

  /**
   * @param width in millimetres, all together 180
   */
  public record Column(String name, float width, Style style) {}

  public enum Style {
    /** Breaks into lines. */
    TEXT,
    BOLD_TEXT,
    /** Stays in one line. A longer one becomes smaller. */
    NUMBER
  }

  public int rowCount() {
    return sections.stream().mapToInt(Section::rowCount).sum();
  }
}
