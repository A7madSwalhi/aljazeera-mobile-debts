package com.aljazeera.debts.pdf;

/** The colors of design/pdf/report-samples.pdf. */
public enum Color {
  GREEN(0x17402F),
  INK(0x22261F),
  LINE(0xBDB59C),
  DARK_LINE(0x9A9178);

  private final int rgb;

  Color(int rgb) {
    this.rgb = rgb;
  }

  void write(StringBuilder out, String operator) {
    for (int shift = 16; shift >= 0; shift -= 8) {
      PageCanvas.number(out, (rgb >> shift & 0xFF) / 255f).append(shift > 0 ? " " : operator);
    }
  }
}
