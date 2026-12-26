package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.BaseRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;

public interface InvoiceRepository extends BaseRepository<Invoice, Long> {

  Optional<Invoice> findByRequestKey(UUID requestKey);

  /** The invoice that corrected this one. */
  Optional<Invoice> findByReplacesId(Long invoiceId);

  /**
   * Until the transaction ends, everyone else who asks for the same key waits. A key that is not
   * saved yet has no row to lock, and the customer may differ, so this is a lock on the text. Look
   * for the invoice only after it.
   */
  @Query(
      value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:requestKey, 0))",
      nativeQuery = true)
  int lockRequestKey(String requestKey);
}
