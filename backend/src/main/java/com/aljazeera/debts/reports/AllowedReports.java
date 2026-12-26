package com.aljazeera.debts.reports;

import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.reports.Report.AgeingLine;
import com.aljazeera.debts.reports.Report.AgeingTotals;
import com.aljazeera.debts.reports.Report.CollectionTotals;
import com.aljazeera.debts.reports.Report.CustomerLine;
import com.aljazeera.debts.reports.Report.CustomerTotals;
import com.aljazeera.debts.reports.Report.InvoiceLine;
import com.aljazeera.debts.reports.Report.InvoiceTotals;
import com.aljazeera.debts.reports.Report.InvoiceWithDetails;
import com.aljazeera.debts.reports.Report.PaymentLine;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

/**
 * The reports as this reader may see them, the same for the page and for the PDF. A section that is
 * closed to a CUSTOM user stays closed here, as in the audit log: each report also needs the
 * permission to view what it lists.
 */
@Component
class AllowedReports {

  private final ReportSearch reports;

  AllowedReports(ReportSearch reports) {
    this.reports = reports;
  }

  Report<CustomerTotals, CustomerLine> customers(
      CurrentUser reader, ReportRequest request, Pageable page) {
    reader.require(Permission.CUSTOMERS_VIEW);
    return reports.customers(request, page, reader.can(Permission.PAYMENTS_VIEW));
  }

  Report<InvoiceTotals, InvoiceLine> invoices(
      CurrentUser reader, ReportRequest request, Pageable page) {
    reader.require(Permission.INVOICES_VIEW);
    requireCustomers(request, reader);
    return reports.invoices(request, page);
  }

  Report<CollectionTotals, PaymentLine> collection(
      CurrentUser reader, ReportRequest request, Pageable page) {
    reader.require(Permission.PAYMENTS_VIEW);
    requireCustomers(request, reader);
    return reports.collection(request, page);
  }

  Report<AgeingTotals, AgeingLine> ageing(
      CurrentUser reader, ReportRequest request, Pageable page) {
    reader.require(Permission.CUSTOMERS_VIEW);
    return reports.ageing(request, page);
  }

  Report<InvoiceTotals, InvoiceWithDetails> customerDetails(
      CurrentUser reader, ReportRequest request, Pageable page) {
    reader.require(Permission.CUSTOMERS_VIEW);
    reader.require(Permission.INVOICES_VIEW);
    return reports.customerDetails(request, page, reader.can(Permission.PAYMENTS_VIEW));
  }

  /** The filter answers with the phone of the customer, whatever the report finds. */
  private static void requireCustomers(ReportRequest request, CurrentUser reader) {
    if (request.customerId() != null) {
      reader.require(Permission.CUSTOMERS_VIEW);
    }
  }
}
