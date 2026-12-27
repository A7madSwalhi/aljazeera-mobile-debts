package com.aljazeera.debts.audit;

/**
 * What was done. The list follows the audit coverage table in docs/03-system-design/database.md.
 * The name is stored as is, so it must fit varchar(30) and never be renamed.
 */
public enum AuditAction {
  CREATE,
  /** Any edit, including a price, an image, a role or permissions. */
  UPDATE,
  DEACTIVATE,
  ACTIVATE,
  /** Only an empty category, a draft or an old backup can be deleted. */
  DELETE,
  VOID,
  /** Voids a document and records its replacement in the same transaction. */
  CORRECT,
  LOGIN,
  LOGIN_FAILED,
  /** The account was locked after repeated failed logins. */
  LOCK,
  PASSWORD_CHANGE,
  /** A backup was restored. */
  RESTORE,
  /** Google Drive was connected, or its permission was renewed. */
  CONNECT,
  DISCONNECT
}
