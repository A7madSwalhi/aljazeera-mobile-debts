package com.aljazeera.debts.printing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;

/** Reads a PDF back as a program for reading PDF does, one list of lines for each page. */
public final class PdfText {

  /** This reader leaves the letters of one glyph as they are drawn. The others turn them around. */
  private static final Pattern MARKS_FIRST = Pattern.compile("(\\p{Mn}+)(\\p{L})");

  private PdfText() {}

  public static List<List<String>> pages(byte[] pdf) throws IOException {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      return IntStream.rangeClosed(1, document.getNumberOfPages())
          .mapToObj(page -> lines(document, page))
          .toList();
    }
  }

  /** All the pages as one text, with one space between the words. */
  public static String of(byte[] pdf) throws IOException {
    return String.join(" ", pages(pdf).stream().flatMap(List::stream).toList());
  }

  /** Links and other parts that react to a click. */
  public static int linkCount(byte[] pdf) throws IOException {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      int count = 0;
      for (PDPage page : document.getPages()) {
        count += page.getAnnotations().size();
      }
      return count;
    }
  }

  /** Leaves the file in target/pdf, to look at it. */
  public static byte[] keep(String name, byte[] pdf) throws IOException {
    Path folder = Files.createDirectories(Path.of("target/pdf"));
    Files.write(folder.resolve(name + ".pdf"), pdf);
    return pdf;
  }

  private static List<String> lines(PDDocument document, int page) {
    try {
      PDFTextStripper stripper = new PDFTextStripper();
      stripper.setStartPage(page);
      stripper.setEndPage(page);
      return stripper
          .getText(document)
          .lines()
          .map(line -> MARKS_FIRST.matcher(line).replaceAll(PdfText::letterFirst).strip())
          .filter(line -> !line.isEmpty())
          .toList();
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    }
  }

  private static String letterFirst(MatchResult found) {
    return found.group(2) + new StringBuilder(found.group(1)).reverse();
  }
}
