package com.aljazeera.debts.invoices;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.common.Period;
import com.aljazeera.debts.invoices.InvoiceService.Saved;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The sales on credit (FR-04). An invoice is voided, never edited or deleted (BR-05). */
@RestController
@RequestMapping("/api/invoices")
class InvoiceController {

  private final InvoiceService invoices;
  private final InvoiceDetailsService details;
  private final InvoiceSearch search;
  private final InvoicePdfService pdfs;

  InvoiceController(
      InvoiceService invoices,
      InvoiceDetailsService details,
      InvoiceSearch search,
      InvoicePdfService pdfs) {
    this.invoices = invoices;
    this.details = details;
    this.search = search;
    this.pdfs = pdfs;
  }

  /** With the name of the customer, as the page of an invoice, and never the phone. */
  @GetMapping
  @Access(Permission.INVOICES_VIEW)
  PageView<InvoiceLine> search(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "ALL") Period period,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required = false) InvoiceStatus status,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    return search.search(
        new InvoiceSearch.Filter(
            q, period, from, to, status, reader.can(Permission.CUSTOMERS_VIEW)),
        PageView.request(page, size));
  }

  /** Without what the user may not see: the payments, and the categories of the products. */
  @GetMapping("/{id}")
  @Access(Permission.INVOICES_VIEW)
  InvoiceDetails read(@PathVariable Long id, @AuthenticationPrincipal CurrentUser user) {
    return details.read(id, user);
  }

  /** To print for the customer. A voided invoice has none. */
  @GetMapping("/{id}/pdf")
  @Access(Permission.INVOICES_VIEW)
  ResponseEntity<byte[]> pdf(@PathVariable Long id, @AuthenticationPrincipal CurrentUser reader) {
    return pdfs.print(id, reader).toResponse();
  }

  /** 201 for a new invoice, and 200 when the same request had saved it before (NFR-08). */
  @PostMapping
  @Access(Permission.INVOICES_CREATE)
  ResponseEntity<InvoiceSummary> create(
      @RequestBody InvoiceRequest request, @AuthenticationPrincipal CurrentUser actor) {
    if (request.firstPayment() != null) {
      actor.require(Permission.PAYMENTS_CREATE);
    }
    Saved saved = invoices.create(actor, request);
    return ResponseEntity.status(saved.isNew() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(InvoiceSummary.of(saved.invoice(), saved.firstPayment()));
  }
}
