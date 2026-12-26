package com.aljazeera.debts.audit;

import java.time.Instant;
import java.util.Map;

/**
 * One line of the log for its page.
 *
 * @param user who did it. Null without a signed-in user, such as a login with an unknown name
 * @param action text and not {@link AuditAction}, so that a line of a newer version still shows
 * @param entityId null only when there is no row
 * @param oldValues the changed fields before it, or null
 * @param newValues the changed fields after it, or null
 */
record AuditLogView(
    Long id,
    Instant createdAt,
    LogUser user,
    String action,
    String entityType,
    Long entityId,
    Subject subject,
    Map<String, Object> oldValues,
    Map<String, Object> newValues) {

  /** All that the log and its filter tell about a user. */
  record LogUser(Long id, String fullName) {}

  /**
   * What the line is about, as it is called now: a line of a price does not hold the name of its
   * product. Everything is null when it has no name, such as the settings.
   *
   * @param number of an invoice or a receipt
   * @param name of the customer for an invoice or a payment
   * @param username of a user only
   * @param invoiceType of an invoice only: SALE or OPENING_BALANCE
   */
  record Subject(Long number, String name, String username, String invoiceType) {}
}
