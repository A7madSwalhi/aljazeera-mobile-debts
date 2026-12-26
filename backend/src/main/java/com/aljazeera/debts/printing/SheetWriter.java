package com.aljazeera.debts.printing;

import static com.aljazeera.debts.pdf.PageCanvas.WIDTH;

import com.aljazeera.debts.pdf.Color;
import com.aljazeera.debts.pdf.PageCanvas;
import com.aljazeera.debts.pdf.PdfFile;
import com.aljazeera.debts.pdf.TextLine;
import com.aljazeera.debts.pdf.Typeface;
import com.aljazeera.debts.printing.Sheet.Column;
import com.aljazeera.debts.printing.Sheet.Heading;
import com.aljazeera.debts.printing.Sheet.Section;
import com.aljazeera.debts.printing.Sheet.Table;
import com.aljazeera.debts.printing.Sheet.Total;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Draws one sheet on A4 pages, with the sizes of design/pdf/report-samples.pdf. A table that
 * continues on another page starts there with its header, and no row is divided between two pages.
 */
final class SheetWriter {

  /**
   * @param details lines under the logo: the name of the shop first, then what it has of the phone
   *     and the address
   * @param issued who made the file and when
   */
  record Letterhead(List<String> details, String issued) {}

  private static final float MM = 72 / 25.4f;
  private static final float LEFT = 14.9f * MM;
  private static final float RIGHT = WIDTH - LEFT;
  private static final float TOP = 15 * MM;

  /** Where the rows end. Under it there is always room for the note, above the footer. */
  private static final float BOTTOM = 271 * MM;

  private static final float LAST_NOTE = 276 * MM;

  private static final float FOOTER = 278.7f * MM;
  private static final float INSET = 2.9f * MM;
  private static final float THIN = 0.75f;
  private static final float THICK = 1.5f;

  /**
   * The sizes of a table.
   *
   * @param row the height of a row with one line of text
   * @param line what each other line adds
   */
  private record Look(float row, float line, float text, float header, float sums) {}

  private static final Look REPORT = new Look(10.3f * MM, 5.4f * MM, 10.5f, 9.75f, 11.25f);
  private static final Look DETAILS = new Look(7.1f * MM, 5 * MM, 9.75f, 9, 9.75f);

  private static final String CONTINUED = " (تابع)";

  private static final float NUMBER = 20;
  private static final float DETAILS_HEADING = 10.5f;
  private static final float HEADING_HEIGHT = 9.4f * MM;
  private static final float AFTER_HEADING = 1.8f * MM;
  private static final float AFTER_TABLE = 1.9f * MM;
  private static final float AFTER_SECTION = 4.4f * MM;
  private static final float NOTE_HEIGHT = 5.5f * MM;

  private final PdfFile file;
  private final Letterhead letterhead;
  private PageCanvas page;

  /** How far the page is filled. */
  private float y;

  private SheetWriter(PdfFile file, Letterhead letterhead) {
    this.file = file;
    this.letterhead = letterhead;
  }

  static byte[] write(Sheet sheet, Letterhead letterhead) throws IOException {
    try (PdfFile file = new PdfFile((sheet.title() + " " + sheet.number()).strip())) {
      SheetWriter writer = new SheetWriter(file, letterhead);
      writer.newPage();
      writer.letterhead();
      writer.title(sheet);
      writer.totals(sheet.totals());
      for (Section section : sheet.sections()) {
        writer.y += section == sheet.sections().getFirst() ? 0 : AFTER_SECTION;
        writer.section(section);
      }
      writer.note(sheet.note());
      writer.footers(sheet);
      return file.save();
    }
  }

  private void newPage() throws IOException {
    page = file.newPage();
    y = TOP;
  }

  // ---- the top of the first page

  private void letterhead() throws IOException {
    float height = 18.6f * MM;
    float width = height * 843 / 400;
    file.logo(RIGHT - width, 13.7f * MM, width, height);
    float baseline = 18.6f * MM;
    boolean isName = true;
    for (String text : letterhead.details()) {
      Typeface typeface = isName ? Typeface.BOLD : Typeface.REGULAR;
      for (TextLine line : file.wrap(typeface, text, 9.75f, 100 * MM)) {
        page.text(line, LEFT, baseline, 9.75f, Color.INK);
        baseline += 5.3f * MM;
      }
      isName = false;
    }
    // A long address moves the rest down
    y = Math.max(37.9f * MM, baseline - 1.5f * MM);
    page.line(LEFT, y, RIGHT, y, THICK, Color.GREEN);
  }

  private void title(Sheet sheet) {
    TextLine period = file.line(Typeface.REGULAR, sheet.period());
    page.text(period, LEFT, y + 16.6f * MM, 11.25f, Color.INK);

    // The name of a customer may have letters that the heading font does not have
    boolean isHeading = Typeface.HEADING.has(sheet.title());
    Typeface typeface = isHeading ? Typeface.HEADING : Typeface.BOLD;
    float size = isHeading ? 24 : 18;
    // The digits of the heading font are not used, as on the pages
    TextLine number = file.line(Typeface.BOLD, sheet.number());
    float besideIt = number.width() == 0 ? 0 : number.width(NUMBER) + 2 * MM;
    float room = RIGHT - LEFT - period.width(11.25f) - besideIt - 8 * MM;
    y += 4.3f * MM;
    List<TextLine> lines = file.wrap(typeface, sheet.title(), size, room);
    for (TextLine line : lines) {
      y += 10.8f * MM;
      float x = RIGHT - line.width(size);
      // First what is on the left, or a reader joins the two into one word
      if (line == lines.getLast()) {
        page.text(number, x - besideIt, y, NUMBER, Color.GREEN);
      }
      if (isHeading) {
        page.heading(line, file.line(Typeface.REGULAR, line.text()), x, y, size, Color.GREEN);
      } else {
        page.text(line, x, y, size, Color.GREEN);
      }
    }

    y += 5.2f * MM;
    for (TextLine line : file.wrap(Typeface.REGULAR, sheet.subtitle(), 10.5f, RIGHT - LEFT)) {
      y += 5.6f * MM;
      page.text(line, RIGHT - line.width(10.5f), y, 10.5f, Color.INK);
    }
    y += 6.8f * MM;
  }

  private void totals(List<Total> totals) {
    float bottom = y + 19.6f * MM;
    float width = (RIGHT - LEFT) / totals.size();
    float right = RIGHT;
    for (Total total : totals) {
      float room = width - 2 * 4 * MM;
      right(Typeface.REGULAR, total.label(), 9.75f, right - 4 * MM, y + 6.2f * MM, room);
      right(Typeface.BOLD, total.value(), 15, right - 4 * MM, y + 13.6f * MM, room);
      right -= width;
      if (right > LEFT + 1) {
        page.line(right, y, right, bottom, THIN, Color.LINE);
      }
    }
    frame(y, bottom, Color.GREEN);
    y = bottom + 5 * MM;
  }

  /** In one line, smaller when it has no room. */
  private void right(
      Typeface typeface, String text, float size, float right, float baseline, float room) {
    TextLine line = file.line(typeface, text);
    float fitting = line.sizeFor(size, room);
    page.text(line, right - line.width(fitting), baseline, fitting, Color.INK);
  }

  private void frame(float top, float bottom, Color color) {
    page.line(LEFT, top, RIGHT, top, THIN, color);
    page.line(LEFT, bottom, RIGHT, bottom, THIN, color);
    page.line(LEFT, top, LEFT, bottom, THIN, color);
    page.line(RIGHT, top, RIGHT, bottom, THIN, color);
  }

  // ---- the tables

  /** A row with its lines already broken. */
  private record Row(List<List<TextLine>> cells, int lines) {

    float height(Look look) {
      return look.row() + (lines - 1) * look.line();
    }
  }

  private void section(Section section) throws IOException {
    Heading heading = section.heading();
    Look look = heading == null ? REPORT : DETAILS;
    if (heading != null) {
      // Never alone at the end of a page
      if (y + HEADING_HEIGHT + AFTER_HEADING + 2 * look.row() > BOTTOM) {
        newPage();
      }
      heading(heading, "");
    }
    boolean isFirst = true;
    for (Table table : section.tables()) {
      y += isFirst ? 0 : AFTER_TABLE;
      isFirst = false;
      if (table.rows().isEmpty()) {
        emptyTable(table, heading);
      } else {
        table(table, heading, look);
      }
    }
  }

  /**
   * @param continued says so on another page
   */
  private void heading(Heading heading, String continued) {
    float bottom = y + HEADING_HEIGHT;
    frame(y, bottom, Color.GREEN);
    List<List<TextLine>> parts = new ArrayList<>();
    parts.add(List.of(file.line(Typeface.BOLD, heading.name() + continued)));
    parts.add(List.of(file.line(Typeface.REGULAR, heading.day())));
    for (Total amount : heading.amounts()) {
      parts.add(
          List.of(
              file.line(Typeface.REGULAR, amount.label() + " "),
              file.line(Typeface.BOLD, amount.value())));
    }
    float room = RIGHT - LEFT - 2 * INSET;
    float spaces = 4 * MM * (parts.size() - 1);
    float natural = 0;
    for (TextLine line : parts.stream().flatMap(List::stream).toList()) {
      natural += line.width(DETAILS_HEADING);
    }
    float shrink = Math.min(1, (room - spaces) / natural);
    float size = DETAILS_HEADING * shrink;
    float gap = (room - natural * shrink) / (parts.size() - 1);
    float right = RIGHT - INSET;
    for (List<TextLine> part : parts) {
      for (TextLine line : part) {
        right -= line.width(size);
        Color color = part == parts.getFirst() ? Color.GREEN : Color.INK;
        page.text(line, right, y + 5.8f * MM, size, color);
      }
      right -= gap;
    }
    y = bottom + AFTER_HEADING;
  }

  private void emptyTable(Table table, Heading heading) throws IOException {
    if (y + NOTE_HEIGHT > BOTTOM) {
      newPage();
      heading(heading, CONTINUED);
    }
    right(Typeface.REGULAR, table.note(), 9.75f, RIGHT - INSET, y + 3.8f * MM, RIGHT - LEFT);
    y += NOTE_HEIGHT;
  }

  private void table(Table table, Heading heading, Look look) throws IOException {
    float sumsHeight = table.sums().isEmpty() ? 0 : sumsHeight(look);
    float pageRoom =
        BOTTOM
            - TOP
            - look.row()
            - (heading == null ? 0 : HEADING_HEIGHT + AFTER_HEADING)
            - sumsHeight;
    int linesOfPage = 1 + (int) ((pageRoom - look.row()) / look.line());
    boolean isStarted = false;
    for (List<String> texts : table.rows()) {
      // The sums never stand alone on a page
      float after = texts == table.rows().getLast() ? sumsHeight : 0;
      for (Row row : rowsOf(table.columns(), texts, look, linesOfPage)) {
        float height = row.height(look) + after;
        if (!isStarted) {
          if (y + look.row() + height > BOTTOM) {
            continueOnNewPage(heading);
          }
          header(table, look);
          isStarted = true;
        } else if (y + height > BOTTOM) {
          page.endColumns();
          continueOnNewPage(heading);
          header(table, look);
        }
        row(table.columns(), row, look.text(), look, Color.LINE);
      }
    }
    if (!table.sums().isEmpty()) {
      sums(table, look);
    }
    page.endColumns();
  }

  private void continueOnNewPage(Heading heading) throws IOException {
    newPage();
    if (heading != null) {
      heading(heading, CONTINUED);
    }
  }

  /** One row, or more only when its text is longer than a whole page. */
  private List<Row> rowsOf(List<Column> columns, List<String> texts, Look look, int linesOfPage) {
    List<List<TextLine>> cells =
        IntStream.range(0, columns.size())
            .mapToObj(i -> cell(columns.get(i), texts.get(i), look.text()))
            .toList();
    int lines = cells.stream().mapToInt(List::size).max().orElseThrow();
    return IntStream.iterate(0, start -> start < lines, start -> start + linesOfPage)
        .mapToObj(start ->
            new Row(
                cells.stream()
                    .map(cell ->
                        cell.subList(
                            Math.min(cell.size(), start),
                            Math.min(cell.size(), start + linesOfPage)))
                    .toList(),
                Math.min(lines - start, linesOfPage)))
        .toList();
  }

  private List<TextLine> cell(Column column, String text, float size) {
    return switch (column.style()) {
      case TEXT -> file.wrap(Typeface.REGULAR, text, size, room(column));
      case BOLD_TEXT -> file.wrap(Typeface.BOLD, text, size, room(column));
      case NUMBER -> List.of(file.line(Typeface.REGULAR, text));
    };
  }

  private static float room(Column column) {
    return column.width() * MM - 2 * INSET;
  }

  /** With the green line under it. */
  private void header(Table table, Look look) {
    page.startColumns(table.columns().size());
    page.line(LEFT, y, RIGHT, y, THIN, Color.DARK_LINE);
    cells(table.columns(), namesOf(table), look.header(), look, Color.GREEN, Color.DARK_LINE);
    y += look.row();
    boolean isReport = look == REPORT;
    page.line(LEFT, y, RIGHT, y, isReport ? THICK : THIN, isReport ? Color.GREEN : Color.DARK_LINE);
  }

  private Row namesOf(Table table) {
    return new Row(
        table.columns().stream()
            .map(column -> List.of(file.line(Typeface.BOLD, column.name())))
            .toList(),
        1);
  }

  private static float sumsHeight(Look look) {
    return look.row() + 1.9f * MM;
  }

  private void sums(Table table, Look look) {
    float height = sumsHeight(look);
    page.line(LEFT, y, RIGHT, y, THICK, Color.GREEN);
    Row row =
        new Row(
            table.sums().stream().map(text -> List.of(file.line(Typeface.BOLD, text))).toList(), 1);
    y += 0.95f * MM;
    cells(table.columns(), row, look.sums(), look, Color.INK, null);
    y -= 0.95f * MM;
    verticals(table.columns(), height, Color.DARK_LINE);
    y += height;
    page.line(LEFT, y, RIGHT, y, THIN, Color.DARK_LINE);
  }

  private void row(List<Column> columns, Row row, float size, Look look, Color line) {
    cells(columns, row, size, look, Color.INK, line);
    y += row.height(look);
    page.line(LEFT, y, RIGHT, y, THIN, line);
  }

  /**
   * @param verticals the color of the lines between the cells, or null to leave them
   */
  private void cells(
      List<Column> columns, Row row, float size, Look look, Color color, Color verticals) {
    float right = RIGHT;
    for (int i = 0; i < columns.size(); i++) {
      float baseline = y + look.row() / 2 + 0.8f * MM;
      for (TextLine line : row.cells().get(i)) {
        float fitting = line.sizeFor(size, room(columns.get(i)));
        page.text(i, line, right - INSET - line.width(fitting), baseline, fitting, color);
        baseline += look.line();
      }
      right -= columns.get(i).width() * MM;
    }
    if (verticals != null) {
      verticals(columns, row.height(look), verticals);
    }
  }

  private void verticals(List<Column> columns, float height, Color color) {
    float x = RIGHT;
    page.line(x, y, x, y + height, THIN, color);
    for (Column column : columns.subList(0, columns.size() - 1)) {
      x -= column.width() * MM;
      page.line(x, y, x, y + height, THIN, color);
    }
    page.line(LEFT, y, LEFT, y + height, THIN, color);
  }

  // ---- the end

  private void note(String note) {
    float baseline = Math.min(y + 8.5f * MM, LAST_NOTE);
    right(Typeface.REGULAR, note, 9.75f, RIGHT, baseline, RIGHT - LEFT);
  }

  private void footers(Sheet sheet) throws IOException {
    int count = file.pageCount();
    // The pages of an invoice may come apart
    String whose = sheet.number().isEmpty() ? "" : sheet.title() + " " + sheet.number() + "، ";
    file.onEachPage((number, footer) -> {
      footer.line(LEFT, FOOTER, RIGHT, FOOTER, THIN, Color.LINE);
      float baseline = FOOTER + 6 * MM;
      TextLine pages = file.line(Typeface.REGULAR, whose + "صفحة " + number + " من " + count);
      footer.text(pages, LEFT, baseline, 9, Color.INK);
      TextLine issued = file.line(Typeface.REGULAR, letterhead.issued());
      float size = issued.sizeFor(9, RIGHT - LEFT - pages.width(9) - 8 * MM);
      footer.text(issued, RIGHT - issued.width(size), baseline, size, Color.INK);
    });
  }
}
