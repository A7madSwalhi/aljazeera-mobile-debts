package com.aljazeera.debts.auth;

import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.stereotype.Component;

/** The open sessions of a user, on every device. */
@Component
public class UserSessions {

  private final FindByIndexNameSessionRepository<?> sessions;

  UserSessions(FindByIndexNameSessionRepository<?> sessions) {
    this.sessions = sessions;
  }

  /**
   * Ends all of them. Call it as the last step of the transaction that changes the user, with the
   * row of the user locked: a new login then waits for the commit, and if ending them fails, the
   * change is undone.
   *
   * @param username the one they signed in with, so the old one if it is being changed
   */
  public void endAll(String username) {
    sessions.findByPrincipalName(username).keySet().forEach(sessions::deleteById);
  }
}
