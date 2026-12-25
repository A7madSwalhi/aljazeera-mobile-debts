package com.aljazeera.debts.auth;

/** Both passwords, as typed. */
record PasswordChangeRequest(String currentPassword, String newPassword) {

  /** Spring logs request bodies at the DEBUG level, so the passwords stay out. */
  @Override
  public String toString() {
    return "PasswordChangeRequest[]";
  }
}
