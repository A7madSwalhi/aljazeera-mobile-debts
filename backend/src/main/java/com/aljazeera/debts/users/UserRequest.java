package com.aljazeera.debts.users;

import java.time.Instant;
import java.util.List;

/**
 * An account as typed by an ADMIN.
 *
 * @param password temporary. When editing, null or empty keeps the current one
 * @param permissions such as CUSTOMERS:view. Only for CUSTOM, and ignored for the other roles
 * @param updatedAt for an edit, from the values that the ADMIN saw. A new user has none
 */
record UserRequest(
    String fullName,
    String username,
    String password,
    Role role,
    List<String> permissions,
    Instant updatedAt) {

  /** Spring logs request bodies at the DEBUG level, so the password stays out. */
  @Override
  public String toString() {
    return "UserRequest[username=" + username + "]";
  }
}
