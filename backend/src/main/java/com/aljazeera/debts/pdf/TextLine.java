package com.aljazeera.debts.pdf;

import java.text.Bidi;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One line of text, ready to be drawn.
 *
 * @param runs from left to right
 * @param width for a font size of {@link Typeface#EM}
 */
public record TextLine(EmbeddedFont font, String text, List<ShapedRun> runs, float width) {

  /** Around text whose direction is its own, such as a name in a sentence. */
  private static final String ISOLATE = "\u2068";

  private static final String LEFT_TO_RIGHT = "\u2066";
  private static final String RIGHT_TO_LEFT = "\u2067";
  private static final String END_OF_ISOLATE = "\u2069";
  private static final Pattern ISOLATES = Pattern.compile("[\u2066-\u2069]");

  /** A name or another text of the user inside ours, so that it does not turn the rest around. */
  public static String isolated(String text) {
    return ISOLATE + text + END_OF_ISOLATE;
  }

  /** A phone, whose + and digits keep their order in Arabic text. */
  public static String leftToRight(String text) {
    return LEFT_TO_RIGHT + text + END_OF_ISOLATE;
  }

  public float width(float size) {
    return width * size / Typeface.EM;
  }

  /** The largest size, up to the given one, at which the line is not wider than this. */
  public float sizeFor(float size, float maxWidth) {
    return width(size) <= maxWidth ? size : maxWidth * Typeface.EM / width;
  }

  /** The whole text in one line. Its first letter decides its direction. */
  static TextLine of(EmbeddedFont font, String text) {
    return of(font, text, isRightToLeft(text));
  }

  /** Breaks at the spaces, and inside a word only when it is wider than a line. */
  static List<TextLine> wrap(EmbeddedFont font, String text, float size, float maxWidth) {
    boolean rightToLeft = isRightToLeft(text);
    TextLine whole = of(font, text, rightToLeft);
    if (whole.width(size) <= maxWidth) {
      return List.of(whole);
    }
    float limit = maxWidth * Typeface.EM / size;
    List<TextLine> lines = new ArrayList<>();
    StringBuilder line = new StringBuilder();
    for (String word : pieces(font, text, limit)) {
      String longer = line.isEmpty() ? word : line + word;
      if (!line.isEmpty() && of(font, longer.strip(), rightToLeft).width > limit) {
        lines.add(of(font, line.toString().strip(), rightToLeft));
        line = new StringBuilder(openAtTheEndOf(line)).append(word);
      } else {
        line.append(word);
      }
    }
    lines.add(of(font, line.toString().strip(), rightToLeft));
    return lines;
  }

  private static TextLine of(EmbeddedFont font, String text, boolean rightToLeft) {
    if (visible(text).isEmpty()) {
      return new TextLine(font, "", List.of(), 0);
    }
    Bidi bidi =
        new Bidi(text, rightToLeft ? Bidi.DIRECTION_RIGHT_TO_LEFT : Bidi.DIRECTION_LEFT_TO_RIGHT);
    int count = bidi.getRunCount();
    byte[] levels = new byte[count];
    Integer[] order = new Integer[count];
    for (int i = 0; i < count; i++) {
      levels[i] = (byte) bidi.getRunLevel(i);
      order[i] = i;
    }
    Bidi.reorderVisually(levels, 0, order, 0, count);
    List<ShapedRun> runs =
        Stream.of(order)
            .filter(i -> !visible(textOf(bidi, text, i)).isEmpty())
            .map(i -> font.run(visible(textOf(bidi, text, i)), bidi.getRunLevel(i) % 2 == 1))
            .toList();
    return new TextLine(
        font, text, runs, runs.stream().map(ShapedRun::width).reduce(0f, Float::sum));
  }

  private static String textOf(Bidi bidi, String text, int run) {
    return text.substring(bidi.getRunStart(run), bidi.getRunLimit(run));
  }

  /** The words, each with the space after it. A word that is wider than a line comes in parts. */
  private static List<String> pieces(EmbeddedFont font, String text, float limit) {
    List<String> pieces = new ArrayList<>();
    for (String word : text.split("(?<= )")) {
      while (font.widthOf(visible(word.strip()), isRightToLeft(word)) > limit) {
        int end = endOfWhatFits(font, word, limit);
        pieces.add(word.substring(0, end));
        word = word.substring(end);
      }
      pieces.add(word);
    }
    return pieces;
  }

  /** At least one letter, and never between a letter and its tashkeel. */
  private static int endOfWhatFits(EmbeddedFont font, String word, float limit) {
    int fits = nextLetter(word, 0);
    for (int end = nextLetter(word, fits); end < word.length(); end = nextLetter(word, end)) {
      if (font.widthOf(visible(word.substring(0, end)), isRightToLeft(word)) > limit) {
        break;
      }
      fits = end;
    }
    return fits;
  }

  private static int nextLetter(String word, int from) {
    int end = from;
    do {
      end += Character.charCount(word.codePointAt(end));
    } while (end < word.length()
        && Character.getType(word.codePointAt(end)) == Character.NON_SPACING_MARK);
    return end;
  }

  private static boolean isRightToLeft(String text) {
    return !new Bidi(text, Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT).baseIsLeftToRight();
  }

  /**
   * What the next line has to open again, with the direction that the part had until here. An
   * isolate is never inside another one here.
   */
  private static String openAtTheEndOf(StringBuilder line) {
    int start = -1;
    for (String isolate : List.of(ISOLATE, LEFT_TO_RIGHT, RIGHT_TO_LEFT)) {
      start = Math.max(start, line.lastIndexOf(isolate));
    }
    if (start <= line.lastIndexOf(END_OF_ISOLATE)) {
      return "";
    }
    String opened = line.substring(start, start + 1);
    if (!opened.equals(ISOLATE)) {
      return opened;
    }
    return isRightToLeft(line.substring(start + 1)) ? RIGHT_TO_LEFT : LEFT_TO_RIGHT;
  }

  private static String visible(String text) {
    return ISOLATES.matcher(text).replaceAll("");
  }
}
