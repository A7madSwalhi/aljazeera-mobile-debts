package com.aljazeera.debts.backup;

import java.io.IOException;

/** A backup that cannot be made or used. The message is Arabic and is shown to the ADMIN. */
class BackupException extends IOException {

  BackupException(String message) {
    super(message);
  }

  BackupException(String message, Throwable cause) {
    super(message, cause);
  }
}
