package com.aljazeera.debts.reports;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.reports.Report.AgeingLine;
import com.aljazeera.debts.reports.Report.AgeingTotals;
import com.aljazeera.debts.reports.Report.CollectionTotals;
import com.aljazeera.debts.reports.Report.CustomerLine;
import com.aljazeera.debts.reports.Report.CustomerTotals;
import com.aljazeera.debts.reports.Report.InvoiceLine;
import com.aljazeera.debts.reports.Report.InvoiceTotals;
import com.aljazeera.debts.reports.Report.InvoiceWithDetails;
import com.aljazeera.debts.reports.Report.PaymentLine;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The reports (UC-10). A section that is closed to a CUSTOM user stays closed here, as in the audit
 * log: each report also needs the permission to view what it lists.
 */
@RestController
@RequestMapping("/api/reports")
class ReportController {

  private final ReportSearch reports;

  ReportController(ReportSearch reports) {
    this.reports = reports;
  }

  @GetMapping("/customers")
  @Access(Permission.REPORTS_VIEW)
  Report<CustomerTotals, CustomerLine> customers(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    reader.require(Permission.CUSTOMERS_VIEW);
    return reports.customers(
        request, PageView.request(page, size), reader.can(Permission.PAYMENTS_VIEW));
  }

  @GetMapping("/invoices")
  @Access(Permission.REPORTS_VIEW)
  Report<InvoiceTotals, InvoiceLine> invoices(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    reader.require(Permission.INVOICES_VIEW);
    requireCustomers(request, reader);
    return reports.invoices(request, PageView.request(page, size));
  }

  @GetMapping("/collection")
  @Access(Permission.REPORTS_VIEW)
  Report<CollectionTotals, PaymentLine> collection(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    reader.require(Permission.PAYMENTS_VIEW);
    requireCustomers(request, reader);
    return reports.collection(request, PageView.request(page, size));
  }

  @GetMapping("/ageing")
  @Access(Permission.REPORTS_VIEW)
  Report<AgeingTotals, AgeingLine> ageing(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    reader.require(Permission.CUSTOMERS_VIEW);
    return reports.ageing(request, PageView.request(page, size));
  }

  @GetMapping("/customer-details")
  @Access(Permission.REPORTS_VIEW)
  Report<InvoiceTotals, InvoiceWithDetails> customerDetails(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    reader.require(Permission.CUSTOMERS_VIEW);
    reader.require(Permission.INVOICES_VIEW);
    return reports.customerDetails(
        request, PageView.request(page, size), reader.can(Permission.PAYMENTS_VIEW));
  }

  /** The filter answers with the phone of the customer, whatever the report finds. */
  private static void requireCustomers(ReportRequest request, CurrentUser reader) {
    if (request.customerId() != null) {
      reader.require(Permission.CUSTOMERS_VIEW);
    }
  }
}
