package com.aljazeera.debts.auth;

/** The account of the shop owner, as typed. */
record SetupRequest(String fullName, String username, String password) {

  /** Spring logs request bodies at the DEBUG level, so the password stays out. */
  @Override
  public String toString() {
    return "SetupRequest[username=" + username + "]";
  }
}
