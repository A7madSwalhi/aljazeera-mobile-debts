package com.aljazeera.debts.backup;

import java.io.IOException;

/** A refusal of Google. The message holds nothing of its answer, which may name an account. */
class GoogleException extends IOException {

  private final GoogleProblem problem;
  private final int status;
  private final String reason;

  /**
   * @param status of the answer, or 0 without one
   * @param reason the fixed word of Google, such as storageQuotaExceeded
   */
  GoogleException(GoogleProblem problem, int status, String reason) {
    super(problem + " (" + status + " " + reason + ")");
    this.problem = problem;
    this.status = status;
    this.reason = reason;
  }

  GoogleProblem problem() {
    return problem;
  }

  int status() {
    return status;
  }

  String reason() {
    return reason;
  }
}
