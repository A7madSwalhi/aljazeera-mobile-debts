package com.aljazeera.debts.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TypedTextTest {

  @Test
  void oneSpaceStaysBetweenTheWords() {
    assertThat(TypedText.clean(" \u00a0محمد \t\n العلي\u0000 ")).isEqualTo("محمد العلي");
    assertThat(TypedText.clean("\u202aسارة\u202c")).isEqualTo("سارة");
    assertThat(TypedText.clean("  ")).isEmpty();
    assertThat(TypedText.clean(null)).isEmpty();
  }

  @Test
  void arabicDigitsBecomeLatinAndTheRestStays() {
    assertThat(TypedText.toLatinDigits("محل ٠١٢٣٤٥٦٧٨٩ و12")).isEqualTo("محل 0123456789 و12");
  }

  @Test
  void aSearchTakesTheSpellingsOfALetterForOne() {
    assertThat(TypedText.toSearchText(" أحمد  إبراهيم آل Sam ٥ "))
        .isEqualTo("احمد ابراهيم ال sam 5");
    assertThat(TypedText.toSearchText("سميرة")).isEqualTo("سميره");
    assertThat(TypedText.toSearchText(null)).isEmpty();
    assertThat(TypedText.SEARCH_FROM).hasSameSizeAs(TypedText.SEARCH_TO);
  }

  @Test
  void aNumberHasNoSpacesOrDirectionMarks() {
    assertThat(TypedText.toNumberText("\u202a٠٧٩ 000\u00a0٠١٠١\u202c")).isEqualTo("0790000101");
    assertThat(TypedText.toNumberText(null)).isEmpty();
  }
}
