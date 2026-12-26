package com.aljazeera.debts.pdf;

import com.aljazeera.debts.pdf.ShapedRun.Glyph;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.BiFunction;
import java.util.stream.Stream;

/**
 * Draws on one page. Distances are in points from the top left corner, and text stands on its
 * {@code y}.
 */
public final class PageCanvas {

  public static final float WIDTH = 595.28f;
  public static final float HEIGHT = 841.89f;

  private final StringBuilder content = new StringBuilder();

  /** The name of a mark of a font as a shape that is saved once in the document. */
  private final BiFunction<EmbeddedFont, Integer, String> shapes;

  /** Where the text of each column waits until the table ends. Empty outside a table. */
  private List<StringBuilder> columns = List.of();

  PageCanvas(BiFunction<EmbeddedFont, Integer, String> shapes) {
    this.shapes = shapes;
  }

  // ---- shapes

  public void line(float x1, float y1, float x2, float y2, float thickness, Color color) {
    color.write(content, " RG ");
    number(content, thickness).append(" w ");
    point(content, x1, y1).append("m ");
    point(content, x2, y2).append("l S\n");
  }

  void image(String name, float x, float y, float width, float height) {
    content.append("q ");
    number(content, width).append(" 0 0 ");
    number(content, height).append(' ');
    point(content, x, y + height).append("cm /").append(name).append(" Do Q\n");
  }

  // ---- text

  /**
   * From here to {@link #endColumns}, the text of a table is written one column after the other and
   * not row by row. A reader such as the one in Chrome otherwise joins a whole row into one
   * sentence, and then a full name is not found when a Latin word is beside it.
   */
  public void startColumns(int count) {
    columns = Stream.generate(StringBuilder::new).limit(count).toList();
  }

  public void endColumns() {
    columns.forEach(content::append);
    columns = List.of();
  }

  /**
   * @param x the left end of the line
   */
  public void text(TextLine line, float x, float y, float size, Color color) {
    text(content, line, x, y, size, color);
  }

  /** Inside a table. */
  public void text(int column, TextLine line, float x, float y, float size, Color color) {
    text(columns.get(column), line, x, y, size, color);
  }

  private void text(StringBuilder out, TextLine line, float x, float y, float size, Color color) {
    color.write(out, " rg ");
    letters(out, line, x, y, size);
    float scale = size / Typeface.EM;
    float start = x;
    for (ShapedRun run : line.runs()) {
      for (Glyph mark : run.marks()) {
        shape(out, line.font(), mark, start + mark.x() * scale, y - mark.y() * scale, scale);
      }
      start += run.width() * scale;
    }
  }

  /**
   * The letters of the heading font hang over each other, and a reader would take the words apart.
   * So the heading is only drawn, and the same words in another font lie on it, unseen.
   *
   * @param readable the same text in a font that is easy to read back
   */
  public void heading(TextLine line, TextLine readable, float x, float y, float size, Color color) {
    text(line, x, y, size, color);
    if (readable.width() > 0) {
      content.append("q 3 Tr ");
      letters(content, readable, x, y, size * line.width() / readable.width());
      content.append("Q\n");
    }
  }

  private static void letters(StringBuilder out, TextLine line, float x, float y, float size) {
    if (line.runs().stream().allMatch(run -> run.letters().isEmpty())) {
      return;
    }
    float scale = size / Typeface.EM;
    float start = x;
    out.append("BT /").append(line.font().name.getName()).append(' ');
    number(out, size).append(" Tf\n");
    for (ShapedRun run : line.runs()) {
      boolean open = false;
      float pen = 0;
      float height = 0;
      for (Glyph glyph : run.letters()) {
        if (!open || glyph.y() != height) {
          out.append(open ? "]TJ 1 0 0 1 " : "1 0 0 1 ");
          point(out, start + glyph.x() * scale, y - glyph.y() * scale).append("Tm [");
          open = true;
          pen = glyph.x();
          height = glyph.y();
        }
        // Where the font moves a letter closer to the one before it
        int move = Math.round(pen - glyph.x());
        if (move != 0) {
          out.append(move);
        }
        out.append('<').append(EmbeddedFont.hex(glyph.code())).append('>');
        pen += glyph.advance() - move;
      }
      out.append(open ? "]TJ\n" : "");
      start += run.width() * scale;
    }
    out.append("ET\n");
  }

  private void shape(
      StringBuilder out, EmbeddedFont font, Glyph glyph, float x, float y, float scale) {
    String name = shapes.apply(font, glyph.code());
    if (name.isEmpty()) {
      return;
    }
    out.append("q ");
    number(out, scale).append(" 0 0 ");
    number(out, scale).append(' ');
    point(out, x, y).append("cm /").append(name).append(" Do Q\n");
  }

  // ---- writing

  byte[] content() {
    return content.toString().getBytes(StandardCharsets.US_ASCII);
  }

  private static StringBuilder point(StringBuilder out, float x, float y) {
    return number(number(out, x).append(' '), HEIGHT - y).append(' ');
  }

  /** With at most five decimals, as PDF has no exponents. */
  static StringBuilder number(StringBuilder out, float value) {
    long scaled = Math.round(value * 100_000.0);
    if (scaled < 0) {
      out.append('-');
      scaled = -scaled;
    }
    out.append(scaled / 100_000);
    long decimals = scaled % 100_000;
    if (decimals > 0) {
      int start = out.append('.').length();
      out.append(100_000 + decimals).deleteCharAt(start);
      while (out.charAt(out.length() - 1) == '0') {
        out.setLength(out.length() - 1);
      }
    }
    return out;
  }
}
