package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.BaseRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;

/** The only documents that are deleted: a draft was never a debt, and the log keeps it. */
interface InvoiceDraftRepository extends BaseRepository<InvoiceDraft, Long> {

  @EntityGraph(attributePaths = "createdBy")
  Page<InvoiceDraft> findAllByOrderByUpdatedAtDescIdDesc(Pageable page);

  @EntityGraph(attributePaths = "createdBy")
  Page<InvoiceDraft> findByCreatedByIdOrderByUpdatedAtDescIdDesc(Long userId, Pageable page);

  /** Whoever deletes, completes or changes a draft waits for the others, and sees what they did. */
  @Query(value = "SELECT * FROM invoice_drafts WHERE id = :id FOR UPDATE", nativeQuery = true)
  Optional<InvoiceDraft> findByIdForUpdate(Long id);

  @Query(
      value = "SELECT * FROM invoice_drafts WHERE request_key = :requestKey FOR UPDATE",
      nativeQuery = true)
  Optional<InvoiceDraft> findByRequestKeyForUpdate(UUID requestKey);

  void delete(InvoiceDraft draft);
}
