package com.aljazeera.debts.customers;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CustomerRulesTest {

  @ParameterizedTest
  @ValueSource(strings = {"0770000105", "0780000102", "0799999999"})
  void aMobileNumberIsAccepted(String phone) {
    assertThat(CustomerRules.checkPhone(phone)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "079000010",
        "07900001011",
        "0760000101",
        "065000101",
        "+962790000101",
        "079-0000101",
        "٠٧٩٠٠٠٠١٠١",
        "0790000101\n"
      })
  void anyOtherNumberIsRefused(String phone) {
    assertThat(CustomerRules.checkPhone(phone))
        .contains("أدخل رقم هاتف من 10 أرقام يبدأ بـ 077 أو 078 أو 079");
  }

  @Test
  void theNameIsRequiredAndFitsItsColumn() {
    assertThat(CustomerRules.checkFullName("")).contains("اكتب اسم الزبون");
    assertThat(CustomerRules.checkFullName("م".repeat(100))).isEmpty();
    assertThat(CustomerRules.checkFullName("م".repeat(101))).contains("الاسم 100 حرف على الأكثر");
  }

  @Test
  void theAddressIsOptionalAndFitsItsColumn() {
    assertThat(CustomerRules.checkAddress("")).isEmpty();
    assertThat(CustomerRules.checkAddress("ع".repeat(200))).isEmpty();
    assertThat(CustomerRules.checkAddress("ع".repeat(201))).contains("العنوان 200 حرف على الأكثر");
  }
}
