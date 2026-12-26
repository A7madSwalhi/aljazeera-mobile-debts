package com.aljazeera.debts.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class SettingsRulesTest {

  @Test
  void theNameIsRequiredAndFitsItsColumn() {
    assertThat(SettingsRules.checkShopName("")).contains("اكتب اسم المحل");
    assertThat(SettingsRules.checkShopName("م".repeat(100))).isEmpty();
    assertThat(SettingsRules.checkShopName("م".repeat(101))).contains("الاسم 100 حرف على الأكثر");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "0790000103", "065000101", "0650001010"})
  void aMobileALandlineOrNoPhoneIsAccepted(String phone) {
    assertThat(SettingsRules.checkShopPhone(phone)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"06500010", "06500010100", "965000101", "+96265000101", "06-5000101", "0650001o1"})
  void anyOtherPhoneIsRefused(String phone) {
    assertThat(SettingsRules.checkShopPhone(phone)).contains("أدخل رقم هاتف صحيح");
  }

  @Test
  void theAddressIsOptionalAndFitsItsColumn() {
    assertThat(SettingsRules.checkShopAddress("")).isEmpty();
    assertThat(SettingsRules.checkShopAddress("ع".repeat(200))).isEmpty();
    assertThat(SettingsRules.checkShopAddress("ع".repeat(201)))
        .contains("العنوان 200 حرف على الأكثر");
  }

  @ParameterizedTest
  @CsvSource({"1, 1", "' 45 ', 45", "٤٥, 45", "045, 45", "2147483647, 2147483647"})
  void aWholeNumberOfDaysIsAccepted(String typed, int days) {
    assertThat(SettingsRules.checkLateDays(typed)).isEmpty();
    assertThat(SettingsRules.parseCount(typed)).contains(days);
    assertThat(SettingsRules.checkBackupKeep(typed)).isEmpty();
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", " ", "0", "-1", "+5", "1.5", "2147483648", "99999999999", "شهر"})
  void anythingElseIsRefused(String typed) {
    assertThat(SettingsRules.checkLateDays(typed)).contains("أدخل عدد أيام صحيحًا أكبر من صفر");
    assertThat(SettingsRules.checkBackupKeep(typed)).contains("أدخل عدد نسخ صحيحًا أكبر من صفر");
  }

  @ParameterizedTest
  @CsvSource({"00:00, 00:00", "' 09:05 ', 09:05", "23:59, 23:59"})
  void aTimeWithHoursAndMinutesIsAccepted(String typed, LocalTime time) {
    assertThat(SettingsRules.checkBackupTime(typed)).isEmpty();
    assertThat(SettingsRules.parseBackupTime(typed)).contains(time);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "24:00", "23:60", "9:05", "23:00:30", "11 PM", "-1:00"})
  void anotherTimeIsRefused(String typed) {
    assertThat(SettingsRules.checkBackupTime(typed)).contains("اختر وقت النسخة اليومية");
  }
}
