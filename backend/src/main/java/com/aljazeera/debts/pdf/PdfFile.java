package com.aljazeera.debts.pdf;

import java.awt.geom.PathIterator;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/** An A4 file while it is made. All of it stays in memory, so nothing is left on the disk. */
public final class PdfFile implements AutoCloseable {

  /** design/brand/logo-color.svg, 900 pixels wide. */
  private static final String LOGO = "/pdf/logo.png";

  /** Room in a shape for what a glyph draws outside its own box. */
  private static final float SHAPE_ROOM = 4 * Typeface.EM;

  private final PDDocument document = new PDDocument();
  private final PDResources resources = new PDResources();
  private final Map<Typeface, EmbeddedFont> fonts = new EnumMap<>(Typeface.class);
  private final Map<String, String> shapes = new HashMap<>();
  private final List<PDPage> pages = new ArrayList<>();
  private PageCanvas canvas;
  private boolean hasLogo;

  public PdfFile(String title) throws IOException {
    for (Typeface typeface : Typeface.values()) {
      fonts.put(typeface, new EmbeddedFont(typeface));
    }
    document.getDocumentInformation().setTitle(title);
    document.getDocumentCatalog().setLanguage("ar");
  }

  // ---- text

  public TextLine line(Typeface typeface, String text) {
    return TextLine.of(fonts.get(typeface), text);
  }

  public List<TextLine> wrap(Typeface typeface, String text, float size, float maxWidth) {
    return TextLine.wrap(fonts.get(typeface), text, size, maxWidth);
  }

  // ---- pages

  /** The page before it can no longer change, except for {@link #onEachPage}. */
  public PageCanvas newPage() throws IOException {
    finishPage();
    PDPage page = new PDPage(new PDRectangle(PageCanvas.WIDTH, PageCanvas.HEIGHT));
    page.setResources(resources);
    document.addPage(page);
    pages.add(page);
    canvas = new PageCanvas(this::shape);
    return canvas;
  }

  /** Compressed at once, because a long report has hundreds of pages. */
  private void finishPage() throws IOException {
    if (canvas != null) {
      append(pages.getLast(), canvas);
      canvas = null;
    }
  }

  public int pageCount() {
    return pages.size();
  }

  /**
   * At the end, when the number of pages is known.
   *
   * @param drawing gets the number of the page, from 1, and draws on it
   */
  public void onEachPage(BiConsumer<Integer, PageCanvas> drawing) throws IOException {
    finishPage();
    for (int i = 0; i < pages.size(); i++) {
      PageCanvas added = new PageCanvas(this::shape);
      drawing.accept(i + 1, added);
      append(pages.get(i), added);
    }
  }

  private void append(PDPage page, PageCanvas added) throws IOException {
    COSDictionary dictionary = page.getCOSObject();
    COSArray contents =
        dictionary.getDictionaryObject(COSName.CONTENTS) instanceof COSArray existing
            ? existing
            : new COSArray();
    contents.add(
        new PDStream(document, new ByteArrayInputStream(added.content()), COSName.FLATE_DECODE));
    dictionary.setItem(COSName.CONTENTS, contents);
  }

  // ---- images and shapes

  /** At this place on the last page. */
  public void logo(float x, float y, float width, float height) throws IOException {
    COSName name = COSName.getPDFName("Logo");
    if (!hasLogo) {
      try (InputStream in = PdfFile.class.getResourceAsStream(LOGO)) {
        resources.put(name, PDImageXObject.createFromByteArray(document, in.readAllBytes(), LOGO));
      }
      hasLogo = true;
    }
    canvas.image(name.getName(), x, y, width, height);
  }

  /** Empty for a glyph that draws nothing, such as a space. */
  private String shape(EmbeddedFont font, int glyph) {
    return shapes.computeIfAbsent(
        font.name.getName() + "G" + glyph,
        name -> {
          StringBuilder path = new StringBuilder();
          write(font.outline(glyph).getPathIterator(null), path);
          if (path.isEmpty()) {
            return "";
          }
          try {
            byte[] content = path.append("f").toString().getBytes(StandardCharsets.US_ASCII);
            PDFormXObject form =
                new PDFormXObject(
                    new PDStream(
                        document, new ByteArrayInputStream(content), COSName.FLATE_DECODE));
            form.setBBox(new PDRectangle(-SHAPE_ROOM, -SHAPE_ROOM, 2 * SHAPE_ROOM, 2 * SHAPE_ROOM));
            form.setResources(new PDResources());
            resources.put(COSName.getPDFName(name), form);
          } catch (IOException exception) {
            throw new UncheckedIOException(exception);
          }
          return name;
        });
  }

  /** PDF has no curves with one control point, so those get two. */
  private static void write(PathIterator outline, StringBuilder path) {
    float[] at = new float[6];
    float x = 0;
    float y = 0;
    for (; !outline.isDone(); outline.next()) {
      switch (outline.currentSegment(at)) {
        case PathIterator.SEG_MOVETO -> {
          points(path, at[0], at[1]).append("m ");
          x = at[0];
          y = at[1];
        }
        case PathIterator.SEG_LINETO -> {
          points(path, at[0], at[1]).append("l ");
          x = at[0];
          y = at[1];
        }
        case PathIterator.SEG_QUADTO -> {
          points(
                  path,
                  (x + 2 * at[0]) / 3,
                  (y + 2 * at[1]) / 3,
                  (at[2] + 2 * at[0]) / 3,
                  (at[3] + 2 * at[1]) / 3,
                  at[2],
                  at[3])
              .append("c ");
          x = at[2];
          y = at[3];
        }
        case PathIterator.SEG_CLOSE -> path.append("h ");
        default -> throw new IllegalStateException("TrueType has no other curves");
      }
    }
  }

  private static StringBuilder points(StringBuilder path, float... at) {
    for (int i = 0; i < at.length; i++) {
      PageCanvas.number(path, i % 2 == 0 ? at[i] : -at[i]).append(' ');
    }
    return path;
  }

  // ---- the file

  public byte[] save() throws IOException {
    finishPage();
    COSDictionary used = new COSDictionary();
    for (EmbeddedFont font : fonts.values()) {
      if (font.isUsed()) {
        font.embed(document);
        used.setItem(font.name, font.dictionary());
      }
    }
    resources.getCOSObject().setItem(COSName.FONT, used);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    document.save(out);
    return out.toByteArray();
  }

  @Override
  public void close() throws IOException {
    document.close();
  }
}
