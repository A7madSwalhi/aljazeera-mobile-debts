package com.aljazeera.debts.backup;

import java.time.Instant;

/**
 * The connection of this installation to a Google account, and how the last upload ended (S-46). It
 * is a file and not a row: a row would be in every backup, with the keys that must stay here.
 *
 * @param installation marks our files in Drive. Another installation in the same account has
 *     another one, and neither touches the files of the other
 * @param key encrypts the copies. The password itself is not kept
 * @param uploadedAt null before the first good upload
 * @param uploadedBackupAt when the backup in that upload was made
 * @param failedAt null when the last upload was good
 */
record GoogleConnection(
    String installation,
    String clientId,
    String clientSecret,
    String refreshToken,
    String account,
    Instant connectedAt,
    EncryptedBackup.Key key,
    Instant uploadedAt,
    Instant uploadedBackupAt,
    Instant failedAt,
    GoogleProblem failure) {

  /** A new permission for the same installation, whose copies keep their password. */
  GoogleConnection renewed(
      String clientId, String clientSecret, String refreshToken, String account, Instant now) {
    return new GoogleConnection(
        installation,
        clientId,
        clientSecret,
        refreshToken,
        account,
        now,
        key,
        uploadedAt,
        // Perhaps another account. The upload looks what is there
        null,
        null,
        null);
  }

  GoogleConnection uploaded(Instant backupAt, Instant now) {
    return new GoogleConnection(
        installation,
        clientId,
        clientSecret,
        refreshToken,
        account,
        connectedAt,
        key,
        now,
        backupAt,
        null,
        null);
  }

  GoogleConnection failed(GoogleProblem problem, Instant now) {
    return new GoogleConnection(
        installation,
        clientId,
        clientSecret,
        refreshToken,
        account,
        connectedAt,
        key,
        uploadedAt,
        uploadedBackupAt,
        now,
        problem);
  }

  /** Without the keys, wherever it is printed. */
  @Override
  public String toString() {
    return "GoogleConnection[" + installation + "]";
  }
}
