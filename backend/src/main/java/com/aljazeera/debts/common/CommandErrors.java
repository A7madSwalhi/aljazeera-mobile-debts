package com.aljazeera.debts.common;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;

/** What a command on the computer of the shop says about an unexpected error. */
public final class CommandErrors {

  private CommandErrors() {}

  /** SQLSTATE class 08 is a connection that failed. The other type is the timeout of the pool. */
  public static boolean isConnectionProblem(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLTransientConnectionException
          || cause instanceof SQLException sql
              && sql.getSQLState() != null
              && sql.getSQLState().startsWith("08")) {
        return true;
      }
    }
    return false;
  }

  /** Only its type: a message may contain values. */
  public static String rootCause(Throwable error) {
    Throwable cause = error;
    while (cause.getCause() != null) {
      cause = cause.getCause();
    }
    return cause.getClass().getName();
  }
}
