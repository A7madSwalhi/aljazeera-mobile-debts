package com.aljazeera.debts.invoices;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.common.PageView;
import com.aljazeera.debts.invoices.InvoiceDraftService.Saved;
import com.aljazeera.debts.invoices.InvoiceDraftView.DraftLine;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The invoices that are not finished (FR-23). For whoever may add an invoice, and the service shows
 * everyone only their own: an ADMIN sees all.
 */
@RestController
@RequestMapping("/api/invoices/drafts")
class InvoiceDraftController {

  record DraftId(Long id) {}

  private final InvoiceDraftService drafts;

  InvoiceDraftController(InvoiceDraftService drafts) {
    this.drafts = drafts;
  }

  @GetMapping
  @Access(Permission.INVOICES_CREATE)
  PageView<DraftLine> list(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @AuthenticationPrincipal CurrentUser reader) {
    return drafts.list(reader, PageView.request(page, size));
  }

  @GetMapping("/{id}")
  @Access(Permission.INVOICES_CREATE)
  InvoiceDraftView read(@PathVariable Long id, @AuthenticationPrincipal CurrentUser reader) {
    return drafts.read(reader, id);
  }

  /** 201 for a new draft, and 200 when the same form had saved one before. */
  @PostMapping
  @Access(Permission.INVOICES_CREATE)
  ResponseEntity<DraftId> save(
      @RequestBody InvoiceDraftRequest request, @AuthenticationPrincipal CurrentUser actor) {
    Saved saved = drafts.save(actor, request);
    return ResponseEntity.status(saved.isNew() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(new DraftId(saved.id()));
  }

  @DeleteMapping("/{id}")
  @Access(Permission.INVOICES_CREATE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(@PathVariable Long id, @AuthenticationPrincipal CurrentUser actor) {
    drafts.delete(actor, id);
  }
}
