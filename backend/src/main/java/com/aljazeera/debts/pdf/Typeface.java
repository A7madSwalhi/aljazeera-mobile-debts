package com.aljazeera.debts.pdf;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.font.TextAttribute;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;

/** The fonts of the design, from the application itself. Made by scripts/make-pdf-fonts.py. */
public enum Typeface {
  REGULAR("noto-naskh-arabic-400.ttf"),
  BOLD("noto-naskh-arabic-700.ttf"),
  HEADING("aref-ruqaa-700.ttf");

  /** Everything is measured at this size, so that a size of 10 is 10 / EM of it. */
  static final float EM = 1000;

  final byte[] file;
  final Font font;

  Typeface(String name) {
    try (InputStream in = Typeface.class.getResourceAsStream("/pdf/fonts/" + name)) {
      file = in.readAllBytes();
      // Java leaves both off, and the dots of the heading depend on its ligatures
      font =
          Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(file))
              .deriveFont(EM)
              .deriveFont(
                  Map.of(
                      TextAttribute.KERNING, TextAttribute.KERNING_ON,
                      TextAttribute.LIGATURES, TextAttribute.LIGATURES_ON));
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    } catch (FontFormatException exception) {
      throw new IllegalStateException(exception);
    }
  }

  /** Whether the font has all the letters. */
  public boolean has(String text) {
    return font.canDisplayUpTo(text) < 0;
  }
}
