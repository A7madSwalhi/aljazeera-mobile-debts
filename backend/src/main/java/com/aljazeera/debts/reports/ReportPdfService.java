package com.aljazeera.debts.reports;

import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.printing.Sheet;
import com.aljazeera.debts.printing.SheetPrinter;
import com.aljazeera.debts.printing.SheetPrinter.PrintedFile;
import com.aljazeera.debts.reports.Report.InvoiceTotals;
import com.aljazeera.debts.reports.Report.InvoiceWithDetails;
import java.time.Clock;
import java.time.LocalDate;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Makes the PDF of a report (FR-20) from the same query as its page. */
@Service
class ReportPdfService {

  /**
   * More does not help anyone on paper, and the memory of the file grows with it. Measured in
   * docs/03-system-design/pdf.md.
   */
  static final int MAX_ROWS = 5000;

  /** The report also says how many rows it has, so a longer one is known without reading it. */
  private static final Pageable EVERYTHING = PageRequest.of(0, MAX_ROWS);

  private final AllowedReports reports;
  private final CustomerRepository customers;
  private final SheetPrinter printer;
  private final Clock clock;

  ReportPdfService(
      AllowedReports reports, CustomerRepository customers, SheetPrinter printer, Clock clock) {
    this.reports = reports;
    this.customers = customers;
    this.printer = printer;
    this.clock = clock;
  }

  PrintedFile customers(CurrentUser reader, ReportRequest request) {
    return make(
        reader, () -> reports.customers(reader, request, EVERYTHING), ReportSheets::customers);
  }

  PrintedFile invoices(CurrentUser reader, ReportRequest request) {
    return make(
        reader, () -> reports.invoices(reader, request, EVERYTHING), ReportSheets::invoices);
  }

  PrintedFile collection(CurrentUser reader, ReportRequest request) {
    return make(
        reader, () -> reports.collection(reader, request, EVERYTHING), ReportSheets::collection);
  }

  PrintedFile ageing(CurrentUser reader, ReportRequest request) {
    return make(
        reader,
        () -> reports.ageing(reader, request, EVERYTHING),
        report -> ReportSheets.ageing(report, LocalDate.now(clock)));
  }

  PrintedFile customerDetails(CurrentUser reader, ReportRequest request) {
    return make(
        reader,
        () -> reports.customerDetails(reader, request, EVERYTHING),
        report -> ReportSheets.customerDetails(report, addressOf(report)));
  }

  private <T, L> PrintedFile make(
      CurrentUser reader, Supplier<Report<T, L>> read, Function<Report<T, L>, Sheet> toSheet) {
    return printer.print(
        reader,
        () -> {
          Report<T, L> report = read.get();
          if (report.total() == 0) {
            throw new ApiException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "REPORT_EMPTY",
                "لا توجد نتائج بهذه الفلاتر، فلا يوجد ملف للتنزيل.");
          }
          refuseMoreThan(MAX_ROWS, report.total());
          Sheet sheet = toSheet.apply(report);
          // The details have more rows than invoices
          refuseMoreThan(MAX_ROWS, sheet.rowCount());
          return sheet;
        });
  }

  private static void refuseMoreThan(int limit, long rows) {
    if (rows > limit) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "REPORT_TOO_LONG",
          "في هذا التقرير %d سطر، والملف الواحد يتسع لـ %d. اختر فترة أقصر أو أضف فلترًا."
              .formatted(rows, limit));
    }
  }

  /** Not in the report itself, because the page does not show it. */
  private String addressOf(Report<InvoiceTotals, InvoiceWithDetails> report) {
    return customers.findById(report.customer().id()).map(Customer::getAddress).orElse(null);
  }
}
