package com.aljazeera.debts.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import com.aljazeera.debts.pdf.ShapedRun.Glyph;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Where the letters stand. What they say is tested by reading the reports back. */
class TextLineTest {

  private PdfFile file;

  @BeforeEach
  void aFile() throws Exception {
    file = new PdfFile("");
  }

  @AfterEach
  void close() throws Exception {
    file.close();
  }

  @Test
  void aPhoneKeepsItsOrderInsideArabic() {
    String phone = "+962 7 9000 0100";
    TextLine alone = line(TextLine.leftToRight(phone));
    TextLine inside = line("الهاتف " + TextLine.leftToRight(phone));
    // Arabic starts on the right, so the phone is on the left, all in one part
    assertThat(inside.runs()).hasSize(2);
    assertThat(codes(inside.runs().getFirst())).isEqualTo(codes(alone.runs().getFirst()));
    assertThat(line("الهاتف " + phone).runs()).hasSizeGreaterThan(2);
  }

  @Test
  void aNameDoesNotTurnTheRestAround() {
    TextLine line = line("أصدره: " + TextLine.isolated("Ahmad S.") + "، 25/12/2026");
    TextLine day = line("25/12/2026");
    assertThat(codes(line.runs().getFirst())).isEqualTo(codes(day.runs().getFirst()));
  }

  /** The dot of ب is a shape, and its letter is the one that is read. */
  @Test
  void dotsAndTashkeelAreShapes() {
    assertThat(line("ب").runs().getFirst().letters()).hasSize(1);
    assertThat(line("ب").runs().getFirst().marks()).hasSize(1);
    assertThat(line("بّ").runs().getFirst().letters()).hasSize(1);
    assertThat(line("بّ").runs().getFirst().marks()).hasSizeGreaterThan(1);
  }

  @Test
  void breaksAtTheSpaces() {
    List<TextLine> lines = file.wrap(Typeface.REGULAR, "واحد اثنان ثلاثة أربعة", 10, 60);
    assertThat(lines).hasSizeGreaterThan(1).allMatch(line -> line.width(10) <= 60);
    assertThat(String.join(" ", lines.stream().map(TextLine::text).toList()))
        .isEqualTo("واحد اثنان ثلاثة أربعة");
  }

  @Test
  void breaksInsideAWordOnlyWhenItMust() {
    String word = "مَُ".repeat(40);
    List<TextLine> lines = file.wrap(Typeface.REGULAR, "ا " + word, 10, 60);
    assertThat(lines).hasSizeGreaterThan(3).allMatch(line -> line.width(10) <= 60);
    // Tashkeel is never at the start of a line without its letter
    assertThat(lines.subList(1, lines.size())).allMatch(line -> line.text().startsWith("م"));
    assertThat(String.join("", lines.stream().map(TextLine::text).toList()).replace(" ", ""))
        .isEqualTo("ا" + word);
  }

  /** A name that is broken in the middle is still apart from the text around it, as it began. */
  @Test
  void anIsolateGoesOnInTheNextLine() {
    String text = "س " + TextLine.isolated("Ahmad Saleh Company") + "، 1";
    List<TextLine> lines = file.wrap(Typeface.REGULAR, text, 10, 60);
    assertThat(lines).hasSizeGreaterThan(1);
    assertThat(lines.get(1).text()).startsWith("\u2066");
  }

  @Test
  void nothing() {
    for (String text : List.of("", TextLine.isolated(""))) {
      assertThat(line(text).runs()).isEmpty();
      assertThat(file.wrap(Typeface.BOLD, text, 10, 1)).hasSize(1);
    }
    assertThat(line("").sizeFor(10, 5)).isEqualTo(10);
  }

  @Test
  void aNumberBecomesSmaller() {
    TextLine number = line("1234567890.000");
    float size = number.sizeFor(20, 50);
    assertThat(size).isLessThan(20);
    assertThat(number.width(size)).isBetween(49.9f, 50.1f);
  }

  private TextLine line(String text) {
    return file.line(Typeface.REGULAR, text);
  }

  private static List<Integer> codes(ShapedRun run) {
    return run.letters().stream().map(Glyph::code).toList();
  }
}
