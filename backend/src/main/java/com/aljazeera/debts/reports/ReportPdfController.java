package com.aljazeera.debts.reports;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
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
    return pdfs.customers(reader, request).toResponse();
  }

  @GetMapping("/invoices.pdf")
  @Access(Permission.REPORTS_VIEW)
  ResponseEntity<byte[]> invoices(
      ReportRequest request, @AuthenticationPrincipal CurrentUser reader) {
    return pdfs.invoices(reader, request).toResponse();
  }

  @GetMapping("/collection.pdf")
  @Access(Permission.REPORTS_VIEW)
  ResponseEntity<byte[]> collection(
      ReportRequest request, @AuthenticationPrincipal CurrentUser reader) {
    return pdfs.collection(reader, request).toResponse();
  }

  @GetMapping("/ageing.pdf")
  @Access(Permission.REPORTS_VIEW)
  ResponseEntity<byte[]> ageing(
      ReportRequest request, @AuthenticationPrincipal CurrentUser reader) {
    return pdfs.ageing(reader, request).toResponse();
  }

  @GetMapping("/customer-details.pdf")
  @Access(Permission.REPORTS_VIEW)
  ResponseEntity<byte[]> customerDetails(
      ReportRequest request, @AuthenticationPrincipal CurrentUser reader) {
    return pdfs.customerDetails(reader, request).toResponse();
  }
}
