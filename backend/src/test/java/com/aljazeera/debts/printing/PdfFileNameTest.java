package com.aljazeera.debts.printing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PdfFileNameTest {

  private static final LocalDate DAY = LocalDate.of(2026, 12, 25);

  @ParameterizedTest
  @CsvSource({
    "تقرير الزبائن, تقرير-الزبائن-2026-12-25.pdf",
    "فاتورة 1042, فاتورة-1042-2026-12-25.pdf",
    "إيصال R-2094, إيصال-R-2094-2026-12-25.pdf",
    "تفاصيل مُحَمَّد, تفاصيل-مُحَمَّد-2026-12-25.pdf",
    "تفاصيل Ahmad S., تفاصيل-Ahmad-S-2026-12-25.pdf",
    "تفاصيل ../../a\\b:c*d?e|f<g>h, تفاصيل-a-b-c-d-e-f-g-h-2026-12-25.pdf",
    "تفاصيل ٣ 😀 - 😀, تفاصيل-٣-2026-12-25.pdf",
  })
  void safeOnEverySystem(String name, String expected) {
    assertThat(PdfFileName.of(name, DAY)).isEqualTo(expected);
  }

  /** Linux takes 255 bytes. */
  @Test
  void aLongNameIsCut() {
    String name = PdfFileName.of("تفاصيل " + "م".repeat(150), DAY);
    assertThat(name).endsWith("م-2026-12-25.pdf");
    assertThat(name.getBytes(StandardCharsets.UTF_8)).hasSizeLessThan(255);
    // 𞤀 is a letter that takes two places in Java
    String twoPlaces = PdfFileName.of("a" + "𞤀".repeat(150), DAY);
    assertThat(StandardCharsets.UTF_8.newEncoder().canEncode(twoPlaces)).isTrue();
  }
}
