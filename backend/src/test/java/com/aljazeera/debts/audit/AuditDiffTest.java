package com.aljazeera.debts.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aljazeera.debts.users.Role;
import com.aljazeera.debts.users.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class AuditDiffTest {

  /** The shape of a BCrypt hash, not a real one. */
  private static final String HASH = "$2a$12$" + "x".repeat(53);

  @Test
  void onlyTheChangedFieldsAreKept() {
    AuditDiff diff =
        AuditDiff.between(
            AuditValues.of("fullName", "محمد").with("phone", "0790000101").with("address", "إربد"),
            AuditValues.of("fullName", "محمد").with("phone", "0790000102").with("address", null));

    assertThat(diff.oldValues()).isEqualTo(Map.of("phone", "0790000101", "address", "إربد"));
    assertThat(diff.newValues()).isEqualTo(map("phone", "0790000102", "address", null));
  }

  @Test
  void aCreationHasNoOldValuesAndSkipsEmptyFields() {
    AuditDiff diff =
        AuditDiff.between(
            AuditValues.none(), AuditValues.of("fullName", "محمد").with("notes", null));

    assertThat(diff.oldValues()).isNull();
    assertThat(diff.newValues()).isEqualTo(Map.of("fullName", "محمد"));
  }

  @Test
  void aDeletionHasNoNewValues() {
    AuditDiff diff = AuditDiff.between(AuditValues.of("name", "شواحن"), AuditValues.none());

    assertThat(diff.oldValues()).isEqualTo(Map.of("name", "شواحن"));
    assertThat(diff.newValues()).isNull();
  }

  @Test
  void aFieldSetByAStateChangeHasANullOldValue() {
    AuditDiff diff =
        AuditDiff.between(
            AuditValues.of("voided", false), AuditValues.of("voided", true).with("reason", "خطأ"));

    assertThat(diff.oldValues()).isEqualTo(map("voided", false, "reason", null));
    assertThat(diff.newValues()).isEqualTo(Map.of("voided", true, "reason", "خطأ"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"5", "5.0", "5.000", "5.0000", "0.5E+1"})
  void anAmountIsTextWithThreeDecimalsAndEqualInAnyScale(String amount) {
    BigDecimal value = new BigDecimal(amount);

    assertThat(AuditDiff.between(AuditValues.none(), AuditValues.of("amount", value)).newValues())
        .isEqualTo(Map.of("amount", "5.000"));
    assertThat(
            AuditDiff.between(
                    AuditValues.of("amount", value).with("items", List.of(Map.of("price", value))),
                    AuditValues.of("amount", new BigDecimal("5.000"))
                        .with("items", List.of(Map.of("price", new BigDecimal("5.000")))))
                .changed())
        .isFalse();
  }

  @Test
  void anAmountThatDoesNotFitThreeDecimalsIsRefused() {
    AuditValues after = AuditValues.of("amount", new BigDecimal("5.0001"));

    assertThatThrownBy(() -> AuditDiff.between(AuditValues.none(), after))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void theOtherTypesAreStoredInOneForm() {
    UUID key = UUID.fromString("00000000-0000-0000-0000-000000000001");

    AuditDiff diff =
        AuditDiff.between(
            AuditValues.none(),
            AuditValues.of("role", Role.ADMIN)
                .with("requestKey", key)
                .with("quantity", 2)
                .with("settingsId", (short) 1)
                .with("invoiceNo", 1001L)
                .with("active", true)
                .with("dueDate", LocalDate.of(2026, 12, 25))
                .with("backupTime", LocalTime.of(23, 0))
                .with("lockedUntil", Instant.parse("2026-12-25T09:30:00Z")));

    assertThat(diff.newValues())
        .isEqualTo(
            Map.of(
                "role",
                "ADMIN",
                "requestKey",
                key.toString(),
                "quantity",
                2L,
                "settingsId",
                1L,
                "invoiceNo",
                1001L,
                "active",
                true,
                "dueDate",
                "2026-12-25",
                "backupTime",
                "23:00",
                "lockedUntil",
                "2026-12-25T09:30:00Z"));
  }

  @Test
  void aNestedMapKeepsItsChangedFieldsOnly() {
    AuditDiff diff =
        AuditDiff.between(
            AuditValues.of(
                "permissions",
                Map.of(
                    "INVOICES", AuditValues.of("view", true).with("create", false),
                    "REPORTS", Map.of("view", true))),
            AuditValues.of(
                "permissions",
                Map.of(
                    "INVOICES", AuditValues.of("view", true).with("create", true),
                    "REPORTS", Map.of("view", true))));

    assertThat(diff.oldValues())
        .isEqualTo(Map.of("permissions", Map.of("INVOICES", Map.of("create", false))));
    assertThat(diff.newValues())
        .isEqualTo(Map.of("permissions", Map.of("INVOICES", Map.of("create", true))));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "password",
        "newPassword",
        "PASSWORD",
        "password_hash",
        "passwordHash",
        "passcode",
        "pwd",
        "csrfToken",
        "access-token",
        "sessionId",
        "SESSION_ID",
        "JSESSIONID",
        "cookie",
        "clientSecret",
        "credentials"
      })
  void aSecretIsRemovedByItsNameAtAnyDepth(String name) {
    AuditValues before = AuditValues.of("name", "old").with(name, "s3cret-old");
    AuditValues after =
        AuditValues.of("name", "new")
            .with(name, "s3cret-new")
            .with("nested", Map.of(name, "s3cret-1", "kept", 1))
            .with("list", List.of(Map.of("deep", Map.of(name, List.of("s3cret-2")))));

    AuditDiff diff = AuditDiff.between(before, after);

    assertThat(diff.toString()).doesNotContain("s3cret").doesNotContain(name);
    assertThat(diff.newValues()).containsEntry("nested", Map.of("kept", 1L));
  }

  @Test
  void aPasswordHashIsRemovedUnderAnyNameAtAnyDepth() {
    AuditDiff diff =
        AuditDiff.between(
            AuditValues.of("name", "old").with("note", "was " + HASH),
            AuditValues.of("name", "new")
                .with("note", "{bcrypt}" + HASH)
                .with(HASH, "key")
                .with("nested", Map.of("value", HASH))
                .with("list", Arrays.asList(HASH, null, List.of(HASH), "kept")));

    assertThat(diff.toString()).doesNotContain("$2a$");
    assertThat(diff.oldValues()).containsEntry("name", "old");
    assertThat(diff.newValues()).containsEntry("list", Arrays.asList(null, List.of(), "kept"));
  }

  @Test
  void aBooleanAboutAPasswordIsKept() {
    AuditDiff diff =
        AuditDiff.between(
            AuditValues.of("mustChangePassword", false),
            AuditValues.of("mustChangePassword", true));

    assertThat(diff.newValues()).isEqualTo(Map.of("mustChangePassword", true));
  }

  @Test
  void aChangeOfASecretAloneIsStillAChange() {
    AuditDiff diff =
        AuditDiff.between(AuditValues.of("passwordHash", "a"), AuditValues.of("passwordHash", "b"));

    assertThat(diff.changed()).isTrue();
    assertThat(diff.oldValues()).isNull();
    assertThat(diff.newValues()).isNull();
  }

  @ParameterizedTest
  @MethodSource
  void otherTypesAreRefusedWithoutPrintingThem(Object value) {
    AuditValues after = AuditValues.of("field", value);

    assertThatThrownBy(() -> AuditDiff.between(AuditValues.none(), after))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContainingAny("s3cret", "1.5");
  }

  static Stream<Object> otherTypesAreRefusedWithoutPrintingThem() {
    return Stream.of(
        1.5d,
        1.5f,
        "s3cret".toCharArray(),
        new StringBuilder("s3cret"),
        new User("owner", "s3cret", "صاحب المحل", Role.ADMIN, Instant.EPOCH));
  }

  private static Map<String, Object> map(String k1, Object v1, String k2, Object v2) {
    Map<String, Object> map = new HashMap<>();
    map.put(k1, v1);
    map.put(k2, v2);
    return map;
  }
}
