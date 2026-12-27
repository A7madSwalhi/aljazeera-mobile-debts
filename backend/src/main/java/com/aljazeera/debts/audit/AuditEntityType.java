package com.aljazeera.debts.audit;

/** What was changed. The name is stored as is, so it must fit varchar(30) and never be renamed. */
public enum AuditEntityType {
  CUSTOMER,
  CATEGORY,
  PRODUCT,
  /** The names that find the products of a brand. Its row is in brand_names. */
  BRAND,
  /** Also an opening balance: its type field is OPENING_BALANCE. */
  INVOICE,
  /** An invoice that is not finished. Only its user and an ADMIN read these lines (BR-26). */
  INVOICE_DRAFT,
  PAYMENT,
  /** Also logins and passwords. */
  USER,
  SETTINGS,
  BACKUP,
  /** The connection of the backups to a Google account. It has no row, and so no number. */
  GOOGLE_DRIVE
}
