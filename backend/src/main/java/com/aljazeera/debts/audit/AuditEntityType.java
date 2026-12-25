package com.aljazeera.debts.audit;

/** What was changed. The name is stored as is, so it must fit varchar(30) and never be renamed. */
public enum AuditEntityType {
  CUSTOMER,
  CATEGORY,
  PRODUCT,
  /** Also an opening balance: its type field is OPENING_BALANCE. */
  INVOICE,
  PAYMENT,
  /** Also logins and passwords. */
  USER,
  SETTINGS,
  BACKUP
}
