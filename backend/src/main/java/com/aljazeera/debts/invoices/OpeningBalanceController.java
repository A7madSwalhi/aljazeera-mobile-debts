package com.aljazeera.debts.invoices;

import com.aljazeera.debts.auth.Access;
import com.aljazeera.debts.auth.CurrentUser;
import com.aljazeera.debts.auth.Permission;
import com.aljazeera.debts.invoices.OpeningBalanceService.Saved;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** An old debt of a customer who is saved already (FR-12). A new one brings it along. */
@RestController
class OpeningBalanceController {

  private final OpeningBalanceService openingBalances;

  OpeningBalanceController(OpeningBalanceService openingBalances) {
    this.openingBalances = openingBalances;
  }

  /** 201 for a new debt, and 200 when the same request had saved it before (NFR-08). */
  @PostMapping("/api/customers/{id}/opening-balances")
  @Access(Permission.ADMIN)
  ResponseEntity<Added> add(
      @PathVariable Long id,
      @RequestBody OpeningBalanceRequest request,
      @AuthenticationPrincipal CurrentUser actor) {
    Saved saved = openingBalances.add(actor.id(), id, request);
    return ResponseEntity.status(saved.isNew() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(
            new Added(
                saved.debt().getId(), saved.debt().getInvoiceNo(), saved.debt().getTotalAmount()));
  }

  record Added(Long id, Long invoiceNo, BigDecimal totalAmount) {}
}
