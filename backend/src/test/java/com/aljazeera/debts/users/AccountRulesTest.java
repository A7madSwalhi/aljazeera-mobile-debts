package com.aljazeera.debts.users;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AccountRulesTest {

  @ParameterizedTest
  @ValueSource(strings = {"abc", "owner", "a.b_c-9", "123", "abcdefghijabcdefghijabcdefghij"})
  void validUsernames(String username) {
    assertThat(AccountRules.checkUsername(username)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "ab",
        "abcdefghijabcdefghijabcdefghijk",
        "Owner",
        "my owner",
        "owner\n",
        "صاحب",
        "٠٧٩٠",
        "a@b.c"
      })
  void refusedUsernames(String username) {
    assertThat(AccountRules.checkUsername(username))
        .contains("اسم المستخدم من 3 إلى 30 حرفًا إنجليزيًا أو رقمًا");
  }

  @Test
  void aUsernameIsTrimmedAndLowercaseInAnyServerLanguage() {
    Locale before = Locale.getDefault();
    try {
      // Turkish turns I into a letter that is not ASCII
      Locale.setDefault(Locale.forLanguageTag("tr"));
      assertThat(AccountRules.normalizeUsername("  ADMIN.Li ")).isEqualTo("admin.li");
    } finally {
      Locale.setDefault(before);
    }
    assertThat(AccountRules.normalizeUsername(null)).isEmpty();
  }

  @Test
  void aNameIsRequiredAndFitsItsColumn() {
    assertThat(AccountRules.normalizeFullName("  صاحب المحل ")).isEqualTo("صاحب المحل");
    assertThat(AccountRules.checkFullName(AccountRules.normalizeFullName("   ")))
        .contains("اكتب الاسم");
    assertThat(AccountRules.checkFullName(AccountRules.normalizeFullName(null))).isPresent();
    assertThat(AccountRules.checkFullName("س".repeat(100))).isEmpty();
    assertThat(AccountRules.checkFullName("س".repeat(101))).contains("الاسم 100 حرف على الأكثر");
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"123456789", "😀😀😀😀😀😀😀😀😀"})
  void aPasswordShorterThanTenCharactersIsRefused(String password) {
    assertThat(AccountRules.checkPassword(password)).contains("كلمة السر 10 أحرف على الأقل");
  }

  @Test
  void aPasswordIsMeasuredInBytesAtItsUpperLimit() {
    assertThat(AccountRules.checkPassword("a".repeat(10))).isEmpty();
    assertThat(AccountRules.checkPassword("a".repeat(72))).isEmpty();
    assertThat(AccountRules.checkPassword("a".repeat(73))).isPresent();
    assertThat(AccountRules.checkPassword("س".repeat(36))).isEmpty();
    assertThat(AccountRules.checkPassword("س".repeat(37)))
        .contains("كلمة السر طويلة. أقصاها 72 حرفًا إنجليزيًا أو 36 حرفًا عربيًا");
  }
}
