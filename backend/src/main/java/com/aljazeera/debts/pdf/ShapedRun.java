package com.aljazeera.debts.pdf;

import java.util.List;

/**
 * Text of one direction as it is drawn, from left to right. All distances are for a font size of
 * {@link Typeface#EM}, from the start of the run and up from the line.
 *
 * @param letters what the text of the PDF is made of
 * @param marks dots and tashkeel. They are drawn as shapes, because their letters are already in
 *     the text of the glyph that carries them
 */
record ShapedRun(List<Glyph> letters, List<Glyph> marks, float width) {

  /**
   * @param code in the content of the page for a letter, and the glyph of the font for a mark
   */
  record Glyph(int code, float x, float y, float advance) {}
}
