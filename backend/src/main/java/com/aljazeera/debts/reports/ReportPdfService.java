package com.aljazeera.debts.reports;

import static com.aljazeera.debts.pdf.TextLine.isolated;
import static com.aljazeera.debts.pdf.TextLine.leftToRight;

import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.common.ApiException;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.customers.Customer;
import com.aljazeera.debts.customers.CustomerRepository;
import com.aljazeera.debts.reports.Report.InvoiceTotals;
import com.aljazeera.debts.reports.Report.InvoiceWithDetails;
import com.aljazeera.debts.reports.ReportPdfWriter.Letterhead;
import com.aljazeera.debts.settings.Settings;
import com.aljazeera.debts.settings.SettingsRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Makes the PDF of a report (FR-20) from the same query as its page. The file is only in memory and
 * in the answer.
 */
@Service
class ReportPdfService {

  /**
   * More does not help anyone on paper, and the memory of the file grows with it. Measured in
   * docs/03-system-design/pdf.md.
   */
  static final int MAX_ROWS = 5000;

  /** The report also says how many rows it has, so a longer one is known without reading it. */
  private static final Pageable EVERYTHING = PageRequest.of(0, MAX_ROWS);

  private static final DateTimeFormatter MOMENT =
      DateTimeFormatter.ofPattern("dd/MM/uuuu الساعة HH:mm");

  /** A long one needs most of the memory that is free, so the others wait for it. */
  private final Semaphore turn = new Semaphore(1, true);

  private final AllowedReports reports;
  private final SettingsRepository settings;
  private final CustomerRepository customers;
  private final Clock clock;
  private final Duration patience;

  record PdfReport(String fileName, byte[] content) {}

  @Autowired
  ReportPdfService(
      AllowedReports reports,
      SettingsRepository settings,
      CustomerRepository customers,
      Clock clock) {
    this(reports, settings, customers, clock, Duration.ofSeconds(20));
  }

  /** For the tests. */
  ReportPdfService(
      AllowedReports reports,
      SettingsRepository settings,
      CustomerRepository customers,
      Clock clock,
      Duration patience) {
    this.reports = reports;
    this.settings = settings;
    this.customers = customers;
    this.clock = clock;
    this.patience = patience;
  }

  PdfReport customers(CurrentUser reader, ReportRequest request) {
    return make(
        reader, () -> reports.customers(reader, request, EVERYTHING), ReportSheets::customers);
  }

  PdfReport invoices(CurrentUser reader, ReportRequest request) {
    return make(
        reader, () -> reports.invoices(reader, request, EVERYTHING), ReportSheets::invoices);
  }

  PdfReport collection(CurrentUser reader, ReportRequest request) {
    return make(
        reader, () -> reports.collection(reader, request, EVERYTHING), ReportSheets::collection);
  }

  PdfReport ageing(CurrentUser reader, ReportRequest request) {
    return make(
        reader,
        () -> reports.ageing(reader, request, EVERYTHING),
        report -> ReportSheets.ageing(report, LocalDate.now(clock)));
  }

  PdfReport customerDetails(CurrentUser reader, ReportRequest request) {
    return make(
        reader,
        () -> reports.customerDetails(reader, request, EVERYTHING),
        report -> ReportSheets.customerDetails(report, addressOf(report)));
  }

  private <T, L> PdfReport make(
      CurrentUser reader,
      Supplier<Report<T, L>> read,
      Function<Report<T, L>, ReportSheet> toSheet) {
    waitForTurn();
    try {
      Report<T, L> report = read.get();
      if (report.total() == 0) {
        throw new ApiException(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "REPORT_EMPTY",
            "لا توجد نتائج بهذه الفلاتر، فلا يوجد ملف للتنزيل.");
      }
      refuseMoreThan(MAX_ROWS, report.total());
      ReportSheet sheet = toSheet.apply(report);
      // The details have more rows than invoices
      refuseMoreThan(MAX_ROWS, sheet.rowCount());
      LocalDateTime now = LocalDateTime.now(clock);
      return new PdfReport(
          ReportFileName.of(sheet.fileName(), now.toLocalDate()),
          ReportPdfWriter.write(sheet, letterhead(reader, now)));
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    } finally {
      turn.release();
    }
  }

  private void waitForTurn() {
    try {
      if (turn.tryAcquire(patience.toMillis(), TimeUnit.MILLISECONDS)) {
        return;
      }
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
    }
    throw new ApiException(
        HttpStatus.SERVICE_UNAVAILABLE,
        "PDF_BUSY",
        "النظام يجهّز ملفًا آخر الآن. انتظر قليلًا ثم حاول مرة أخرى.");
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

  private Letterhead letterhead(CurrentUser reader, LocalDateTime now) {
    Settings shop = settings.findAll().getFirst();
    List<String> details = new ArrayList<>();
    details.add(TypedText.clean(shop.getShopName()));
    String phone = TypedText.clean(shop.getShopPhone());
    if (!phone.isEmpty()) {
      details.add("هاتف المحل: " + leftToRight(phone));
    }
    String address = TypedText.clean(shop.getShopAddress());
    if (!address.isEmpty()) {
      details.add("العنوان: " + isolated(address));
    }
    return new Letterhead(
        details,
        "أصدره: " + isolated(TypedText.clean(reader.fullName())) + "، " + MOMENT.format(now));
  }

  /** Not in the report itself, because the page does not show it. */
  private String addressOf(Report<InvoiceTotals, InvoiceWithDetails> report) {
    return customers.findById(report.customer().id()).map(Customer::getAddress).orElse(null);
  }
}
