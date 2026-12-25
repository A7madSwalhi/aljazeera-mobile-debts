package com.aljazeera.debts.auth;

import com.aljazeera.debts.users.PermissionResource;

/**
 * Who may do an operation (docs/02-requirements/permissions.md). An endpoint declares one of these
 * with {@link Access}. A CUSTOM user has the ones with a resource, each by its own choice.
 */
public enum Permission {
  /** Without a login. The address must be listed in {@link SecurityConfiguration} too. */
  PUBLIC,
  /** Every signed-in user, whatever the role. */
  ANY_USER,
  /** Users, settings, backups, opening balances, and invoices or payments of a past date. */
  ADMIN,

  CUSTOMERS_VIEW(PermissionResource.CUSTOMERS, "view"),
  CUSTOMERS_CREATE(PermissionResource.CUSTOMERS, "create"),
  CUSTOMERS_EDIT(PermissionResource.CUSTOMERS, "edit"),
  PRODUCTS_VIEW(PermissionResource.PRODUCTS, "view"),
  PRODUCTS_CREATE(PermissionResource.PRODUCTS, "create"),
  PRODUCTS_EDIT(PermissionResource.PRODUCTS, "edit"),
  INVOICES_VIEW(PermissionResource.INVOICES, "view"),
  INVOICES_CREATE(PermissionResource.INVOICES, "create"),
  /** To void and to correct (BR-14). */
  INVOICES_EDIT(PermissionResource.INVOICES, "edit"),
  PAYMENTS_VIEW(PermissionResource.PAYMENTS, "view"),
  PAYMENTS_CREATE(PermissionResource.PAYMENTS, "create"),
  /** To void and to correct (BR-14). */
  PAYMENTS_EDIT(PermissionResource.PAYMENTS, "edit"),
  REPORTS_VIEW(PermissionResource.REPORTS, "view"),
  AUDIT_LOGS_VIEW(PermissionResource.AUDIT_LOGS, "view");

  private final String action;
  private final String key;

  Permission() {
    this.action = null;
    this.key = null;
  }

  Permission(PermissionResource resource, String action) {
    this.action = action;
    this.key = resource + ":" + action;
  }

  /** As in {@link CurrentUser#permissions()}, such as CUSTOMERS:view. */
  String key() {
    return key;
  }

  boolean isView() {
    return "view".equals(action);
  }
}
