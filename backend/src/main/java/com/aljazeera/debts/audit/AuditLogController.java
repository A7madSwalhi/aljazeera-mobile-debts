package com.aljazeera.debts.audit;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.PageView;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The log of all operations (FR-17). Read only: nothing here changes it (BR-12). */
@RestController
@RequestMapping("/api/audit-logs")
class AuditLogController {

  private final AuditLogSearch logs;

  AuditLogController(AuditLogSearch logs) {
    this.logs = logs;
  }

  @GetMapping
  @Access(Permission.AUDIT_LOGS_VIEW)
  PageView<AuditLogView> search(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(required = false) Long userId,
      @RequestParam(required = false) AuditAction action,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    // ISO also has years such as +999999999, which PostgreSQL does not
    if (day != null && (day.getYear() < 1 || day.getYear() > 9999)) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "اليوم غير صحيح.");
    }
    return logs.search(
        new AuditLogSearch.Filter(
            q,
            userId,
            action,
            day,
            visibleTo(reader),
            reader.can(Permission.ADMIN) ? null : reader.id()),
        PageView.request(page, size));
  }

  /** For the filter, because GET /api/users is for an ADMIN only and tells much more. */
  @GetMapping("/users")
  @Access(Permission.AUDIT_LOGS_VIEW)
  List<AuditLogView.LogUser> users() {
    return logs.findUsers();
  }

  /**
   * A section that was closed to a CUSTOM user stays closed here, or the log would show its names
   * and amounts. A VIEWER sees everything except the Google account of the owner.
   */
  private static Set<AuditEntityType> visibleTo(CurrentUser reader) {
    Set<AuditEntityType> types = EnumSet.allOf(AuditEntityType.class);
    types.removeIf(type -> !reader.can(sectionOf(type)));
    return types;
  }

  private static Permission sectionOf(AuditEntityType type) {
    return switch (type) {
      case CUSTOMER -> Permission.CUSTOMERS_VIEW;
      case CATEGORY, PRODUCT, BRAND -> Permission.PRODUCTS_VIEW;
      case INVOICE, INVOICE_DRAFT -> Permission.INVOICES_VIEW;
      case PAYMENT -> Permission.PAYMENTS_VIEW;
      // No choice of the owner closes these, and the design shows them to a VIEWER
      case USER, SETTINGS, BACKUP -> Permission.AUDIT_LOGS_VIEW;
      // Its lines name the Google account of the owner
      case GOOGLE_DRIVE -> Permission.ADMIN;
    };
  }
}
