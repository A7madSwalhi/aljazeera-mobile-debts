package com.aljazeera.debts.reports;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.reports.ReportPdfService.PdfReport;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Every report as a file to print, with the filters and the permissions of its page (FR-20). */
@RestController
@RequestMapping("/api/reports")
class ReportPdfController {

  private final ReportPdfService pdfs;

  ReportPdfController(ReportPdfService pdfs) {
    this.pdfs = pdfs;
  }

  @GetMapping("/customers.pdf")
  @Access(Permission.REPORTS_VIEW)
  ResponseEntity<byte[]> customers(
      ReportRequest request, @AuthenticationPrincipal CurrentUser reader) {
    return download(pdfs.customers(reader, request));
  }

  @GetMapping("/invoices.pdf")
  @Access(Permission.REPORTS_VIEW)
  ResponseEntity<byte[]> invoices(
      ReportRequest request, @AuthenticationPrincipal CurrentUser reader) {
    return download(pdfs.invoices(reader, request));
  }

  @GetMapping("/collection.pdf")
  @Access(Permission.REPORTS_VIEW)
  ResponseEntity<byte[]> collection(
      ReportRequest request, @AuthenticationPrincipal CurrentUser reader) {
    return download(pdfs.collection(reader, request));
  }

  @GetMapping("/ageing.pdf")
  @Access(Permission.REPORTS_VIEW)
  ResponseEntity<byte[]> ageing(
      ReportRequest request, @AuthenticationPrincipal CurrentUser reader) {
    return download(pdfs.ageing(reader, request));
  }

  @GetMapping("/customer-details.pdf")
  @Access(Permission.REPORTS_VIEW)
  ResponseEntity<byte[]> customerDetails(
      ReportRequest request, @AuthenticationPrincipal CurrentUser reader) {
    return download(pdfs.customerDetails(reader, request));
  }

  private static ResponseEntity<byte[]> download(PdfReport report) {
    ContentDisposition disposition =
        ContentDisposition.attachment().filename(report.fileName(), StandardCharsets.UTF_8).build();
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .contentType(MediaType.APPLICATION_PDF)
        .body(report.content());
  }
}
