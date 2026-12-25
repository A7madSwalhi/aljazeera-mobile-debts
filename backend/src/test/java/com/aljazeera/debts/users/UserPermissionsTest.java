package com.aljazeera.debts.users;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The table of docs/02-requirements/permissions.md. */
class UserPermissionsTest {

  /** BR-14 */
  @Test
  void creatingAndEditingIncludeViewing() {
    assertThat(UserPermissions.normalize(List.of("PAYMENTS:edit", "CUSTOMERS:create")))
        .containsExactly("CUSTOMERS:view", "CUSTOMERS:create", "PAYMENTS:view", "PAYMENTS:edit");
  }

  @Test
  void theOrderAndRepetitionDoNotMatter() {
    assertThat(
            UserPermissions.normalize(
                List.of("REPORTS:view", "PRODUCTS:view", "REPORTS:view", "PRODUCTS:view")))
        .containsExactly("PRODUCTS:view", "REPORTS:view");
    assertThat(UserPermissions.normalize(List.of())).isEmpty();
  }

  @Test
  void theFourSectionsAreEditedAndTheOthersOnlyViewed() {
    assertThat(
            UserPermissions.areAvailable(
                List.of(
                    "CUSTOMERS:view",
                    "CUSTOMERS:create",
                    "CUSTOMERS:edit",
                    "PRODUCTS:view",
                    "PRODUCTS:create",
                    "PRODUCTS:edit",
                    "INVOICES:view",
                    "INVOICES:create",
                    "INVOICES:edit",
                    "PAYMENTS:view",
                    "PAYMENTS:create",
                    "PAYMENTS:edit",
                    "REPORTS:view",
                    "AUDIT_LOGS:view")))
        .isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "REPORTS:create",
        "REPORTS:edit",
        "AUDIT_LOGS:create",
        "AUDIT_LOGS:edit",
        "CUSTOMERS:delete",
        "customers:view",
        "USERS:view",
        "ADMIN",
        ""
      })
  void nothingElseCanBeChosen(String name) {
    assertThat(UserPermissions.areAvailable(List.of("CUSTOMERS:view", name))).isFalse();
  }
}
