package com.aljazeera.debts.auth;

/** The name and password, as typed. */
record LoginRequest(String username, String password) {

  /** Spring logs request bodies at the DEBUG level. A password may be typed as the name too. */
  @Override
  public String toString() {
    return "LoginRequest[]";
  }
}
