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

/** The reports (UC-10). {@link AllowedReports} checks what else each one needs. */
@RestController
@RequestMapping("/api/reports")
class ReportController {

  private final AllowedReports reports;

  ReportController(AllowedReports reports) {
    this.reports = reports;
  }

  @GetMapping("/customers")
  @Access(Permission.REPORTS_VIEW)
  Report<CustomerTotals, CustomerLine> customers(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    return reports.customers(reader, request, PageView.request(page, size));
  }

  @GetMapping("/invoices")
  @Access(Permission.REPORTS_VIEW)
  Report<InvoiceTotals, InvoiceLine> invoices(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    return reports.invoices(reader, request, PageView.request(page, size));
  }

  @GetMapping("/collection")
  @Access(Permission.REPORTS_VIEW)
  Report<CollectionTotals, PaymentLine> collection(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    return reports.collection(reader, request, PageView.request(page, size));
  }

  @GetMapping("/ageing")
  @Access(Permission.REPORTS_VIEW)
  Report<AgeingTotals, AgeingLine> ageing(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    return reports.ageing(reader, request, PageView.request(page, size));
  }

  @GetMapping("/customer-details")
  @Access(Permission.REPORTS_VIEW)
  Report<InvoiceTotals, InvoiceWithDetails> customerDetails(
      ReportRequest request,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    return reports.customerDetails(reader, request, PageView.request(page, size));
  }
}
