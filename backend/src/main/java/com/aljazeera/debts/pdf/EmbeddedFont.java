package com.aljazeera.debts.pdf;

import com.aljazeera.debts.pdf.ShapedRun.Glyph;
import java.awt.Font;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.Point2D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.fontbox.ttf.HeaderTable;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TTFSubsetter;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDStream;

/**
 * One font inside one document. Java shapes the text (HarfBuzz), which joins the Arabic letters.
 *
 * <p>The glyphs alone cannot be read back: Noto Naskh Arabic draws ب as a letter without a dot and
 * a dot, and so does ن. So each pair of a glyph and the letters it stands for gets a code of its
 * own, and the PDF says which letters are behind each code. Copying and searching use these.
 */
final class EmbeddedFont {

  private static final FontRenderContext EXACT = new FontRenderContext(null, true, true);
  private static final String BRACKETS = "()[]{}<>«»";
  private static final int CODES_IN_A_BLOCK = 100;

  final COSName name;
  private final Typeface typeface;
  private final TrueTypeFont font;
  private final Map<Letter, Integer> codes = new LinkedHashMap<>();
  private final COSDictionary dictionary = new COSDictionary();

  private record Letter(int glyph, String text) {}

  EmbeddedFont(Typeface typeface) throws IOException {
    this.typeface = typeface;
    name = COSName.getPDFName("F" + (typeface.ordinal() + 1));
    font = new TTFParser().parse(new RandomAccessReadBuffer(typeface.file));
  }

  // ---- shaping

  /** The drawn width, for a font size of {@link Typeface#EM}. */
  float widthOf(String text, boolean rightToLeft) {
    return end(shape(text, rightToLeft));
  }

  /** In the heading font every glyph is a mark: see {@link PageCanvas#heading}. */
  ShapedRun run(String text, boolean rightToLeft) {
    GlyphVector glyphs = shape(text, rightToLeft);
    List<Glyph> letters = new ArrayList<>();
    List<Glyph> marks = new ArrayList<>();
    TreeMap<Integer, List<Integer>> clusters = clusters(text, glyphs);
    clusters.forEach((start, members) -> {
      Integer next = clusters.higherKey(start);
      String cluster = text.substring(start, next == null ? text.length() : next);
      int base =
          typeface == Typeface.HEADING
              ? -1
              : members.stream()
                  .max(Comparator.comparingDouble(i -> glyphs.getGlyphMetrics(i).getAdvanceX()))
                  .orElseThrow();
      for (int i : members) {
        int glyph = glyphs.getGlyphCode(i);
        int code = i == base ? codeOf(glyph, readable(cluster, rightToLeft)) : glyph;
        Point2D at = glyphs.getGlyphPosition(i);
        (i == base ? letters : marks)
            .add(new Glyph(code, (float) at.getX(), (float) -at.getY(), advance(glyph)));
      }
    });
    letters.sort(Comparator.comparingDouble(Glyph::x));
    return new ShapedRun(letters, marks, end(glyphs));
  }

  private GlyphVector shape(String text, boolean rightToLeft) {
    return typeface.font.layoutGlyphVector(
        EXACT,
        text.toCharArray(),
        0,
        text.length(),
        rightToLeft ? Font.LAYOUT_RIGHT_TO_LEFT : Font.LAYOUT_LEFT_TO_RIGHT);
  }

  private static float end(GlyphVector glyphs) {
    return (float) glyphs.getGlyphPosition(glyphs.getNumGlyphs()).getX();
  }

  /** The glyphs of each letter, by where it starts in the text. Tashkeel belongs to its letter. */
  private static TreeMap<Integer, List<Integer>> clusters(String text, GlyphVector glyphs) {
    TreeMap<Integer, List<Integer>> clusters = new TreeMap<>();
    for (int i = 0; i < glyphs.getNumGlyphs(); i++) {
      // Java leaves these where a ligature took the place of a letter
      if (glyphs.getGlyphCode(i) >= 0xFFFE) {
        continue;
      }
      int start = glyphs.getGlyphCharIndex(i);
      while (start > 0 && Character.getType(text.charAt(start)) == Character.NON_SPACING_MARK) {
        start--;
      }
      clusters.computeIfAbsent(start, key -> new ArrayList<>()).add(i);
    }
    return clusters;
  }

  /**
   * A reader of PDF takes the text as drawn, from left to right, and turns the Arabic around. So
   * the letters of one glyph have to be the other way around too, and a bracket as it looks.
   */
  private static String readable(String cluster, boolean rightToLeft) {
    if (!rightToLeft) {
      return cluster;
    }
    int bracket = cluster.length() == 1 ? BRACKETS.indexOf(cluster) : -1;
    return bracket >= 0
        ? String.valueOf(BRACKETS.charAt(bracket ^ 1))
        : new StringBuilder(cluster).reverse().toString();
  }

  private int codeOf(int glyph, String text) {
    return codes.computeIfAbsent(new Letter(glyph, text), letter -> codes.size() + 1);
  }

  private float advance(int glyph) {
    try {
      return font.getAdvanceWidth(glyph) * Typeface.EM / font.getUnitsPerEm();
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    }
  }

  /** The outline of a glyph at {@link Typeface#EM}, with y down as in Java. */
  Shape outline(int glyph) {
    return typeface.font.createGlyphVector(EXACT, new int[] {glyph}).getGlyphOutline(0);
  }

  // ---- embedding

  boolean isUsed() {
    return !codes.isEmpty();
  }

  /** Filled by {@link #embed} at the end, when all the letters of the document are known. */
  COSDictionary dictionary() {
    return dictionary;
  }

  /** Writes the used glyphs only. */
  void embed(PDDocument document) throws IOException {
    TTFSubsetter subsetter = new TTFSubsetter(font);
    subsetter.addGlyphIds(codes.keySet().stream().map(Letter::glyph).collect(Collectors.toSet()));
    // Six letters by the standard, and another name for each font
    String prefix = "AAAAA" + (char) ('A' + typeface.ordinal()) + "+";
    subsetter.setPrefix(prefix);
    ByteArrayOutputStream file = new ByteArrayOutputStream();
    subsetter.writeToStream(file);
    Map<Integer, Integer> glyphInFile = new HashMap<>();
    subsetter.getGIDMap().forEach((inFile, glyph) -> glyphInFile.put(glyph, inFile));

    COSArray widths = new COSArray();
    byte[] glyphs = new byte[(codes.size() + 1) * 2];
    codes.forEach((letter, code) -> {
      widths.add(new COSFloat(advance(letter.glyph())));
      int glyph = glyphInFile.get(letter.glyph());
      glyphs[code * 2] = (byte) (glyph >> 8);
      glyphs[code * 2 + 1] = (byte) glyph;
    });
    COSArray widthsFromOne = new COSArray();
    widthsFromOne.add(COSInteger.ONE);
    widthsFromOne.add(widths);

    COSName fontName = COSName.getPDFName(prefix + font.getName());
    COSDictionary collection = new COSDictionary();
    collection.setString(COSName.REGISTRY, "Adobe");
    collection.setString(COSName.ORDERING, "Identity");
    collection.setInt(COSName.SUPPLEMENT, 0);

    COSDictionary glyphFont = new COSDictionary();
    glyphFont.setItem(COSName.TYPE, COSName.FONT);
    glyphFont.setItem(COSName.SUBTYPE, COSName.CID_FONT_TYPE2);
    glyphFont.setItem(COSName.BASE_FONT, fontName);
    glyphFont.setItem(COSName.CIDSYSTEMINFO, collection);
    glyphFont.setItem(COSName.FONT_DESC, descriptor(fontName, compressed(document, file)));
    glyphFont.setItem(COSName.W, widthsFromOne);
    glyphFont.setItem(COSName.CID_TO_GID_MAP, compressed(document, glyphs));
    COSArray descendants = new COSArray();
    descendants.add(glyphFont);

    dictionary.setItem(COSName.TYPE, COSName.FONT);
    dictionary.setItem(COSName.SUBTYPE, COSName.TYPE0);
    dictionary.setItem(COSName.BASE_FONT, fontName);
    dictionary.setItem(COSName.ENCODING, COSName.IDENTITY_H);
    dictionary.setItem(COSName.DESCENDANT_FONTS, descendants);
    dictionary.setItem(
        COSName.TO_UNICODE,
        compressed(document, lettersOfCodes().getBytes(StandardCharsets.US_ASCII)));
    font.close();
  }

  private COSDictionary descriptor(COSName fontName, PDStream file) throws IOException {
    float scale = Typeface.EM / font.getUnitsPerEm();
    HeaderTable header = font.getHeader();
    COSArray box = new COSArray();
    for (int side :
        new int[] {header.getXMin(), header.getYMin(), header.getXMax(), header.getYMax()}) {
      box.add(new COSFloat(side * scale));
    }
    float ascent = font.getHorizontalHeader().getAscender() * scale;
    COSDictionary descriptor = new COSDictionary();
    descriptor.setItem(COSName.TYPE, COSName.FONT_DESC);
    descriptor.setItem(COSName.FONT_NAME, fontName);
    // Symbolic: the codes are ours
    descriptor.setInt(COSName.FLAGS, 4);
    descriptor.setItem(COSName.FONT_BBOX, box);
    descriptor.setInt(COSName.ITALIC_ANGLE, 0);
    descriptor.setFloat(COSName.ASCENT, ascent);
    descriptor.setFloat(COSName.DESCENT, font.getHorizontalHeader().getDescender() * scale);
    descriptor.setFloat(COSName.CAP_HEIGHT, ascent);
    descriptor.setInt(COSName.STEM_V, typeface == Typeface.REGULAR ? 80 : 140);
    descriptor.setItem(COSName.FONT_FILE2, file);
    return descriptor;
  }

  /** The table that a reader uses to copy and to search (ToUnicode). */
  private String lettersOfCodes() {
    List<Map.Entry<Letter, Integer>> all = List.copyOf(codes.entrySet());
    StringBuilder map =
        new StringBuilder(
            """
            /CIDInit /ProcSet findresource begin
            12 dict begin
            begincmap
            /CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def
            /CMapName /Adobe-Identity-UCS def
            /CMapType 2 def
            1 begincodespacerange
            <0000> <FFFF>
            endcodespacerange
            """);
    for (int start = 0; start < all.size(); start += CODES_IN_A_BLOCK) {
      List<Map.Entry<Letter, Integer>> block =
          all.subList(start, Math.min(all.size(), start + CODES_IN_A_BLOCK));
      map.append(block.size()).append(" beginbfchar\n");
      for (Map.Entry<Letter, Integer> entry : block) {
        map.append('<').append(hex(entry.getValue())).append("> <");
        entry.getKey().text().chars().forEach(letter -> map.append(hex(letter)));
        map.append(">\n");
      }
      map.append("endbfchar\n");
    }
    return map.append(
            """
            endcmap
            CMapName currentdict /CMap defineresource pop
            end
            end
            """)
        .toString();
  }

  static String hex(int value) {
    return IntStream.of(12, 8, 4, 0)
        .mapToObj(shift -> String.valueOf(Character.forDigit(value >> shift & 0xF, 16)))
        .collect(Collectors.joining());
  }

  private static PDStream compressed(PDDocument document, ByteArrayOutputStream content)
      throws IOException {
    return compressed(document, content.toByteArray());
  }

  private static PDStream compressed(PDDocument document, byte[] content) throws IOException {
    return new PDStream(document, new ByteArrayInputStream(content), COSName.FLATE_DECODE);
  }
}
