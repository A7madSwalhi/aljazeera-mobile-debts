package com.aljazeera.debts.invoices;

import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Read only: the view is computed from invoices and payments. */
public interface InvoiceBalanceRepository extends Repository<InvoiceBalance, Long> {

  Optional<InvoiceBalance> findByInvoiceId(Long invoiceId);

  /** What the customer owes now. Zero if there are no invoices. */
  @Query(
      "select coalesce(sum(b.remaining), 0) from InvoiceBalance b where b.customerId = :customerId")
  BigDecimal customerBalance(Long customerId);
}
