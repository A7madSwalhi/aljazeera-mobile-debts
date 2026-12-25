package com.aljazeera.debts.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ends the sessions of a user. With SQL and not the repository of Spring Session, which deletes in
 * a transaction of its own: here the sessions end only if the change that ends them is saved.
 */
@Component
public class UserSessions {

  private final JdbcTemplate jdbc;

  UserSessions(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Ends every session of the user, inside the current transaction. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void endAll(String username) {
    // Their attributes go with them: ON DELETE CASCADE
    jdbc.update("DELETE FROM spring_session WHERE principal_name = ?", username);
  }
}
