package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.BaseRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends BaseRepository<Payment, Long> {

  Optional<Payment> findByRequestKey(UUID requestKey);

  /**
   * The invoices that the user chose for this payment, also those that the amount did not reach.
   * Empty when nothing was chosen. Only the log knows them, and it never changes (BR-12).
   */
  @Query(
      value =
          """
          SELECT CAST(chosen ->> 'invoiceId' AS bigint)
          FROM audit_logs, jsonb_array_elements(new_values -> 'chosenInvoices') AS chosen
          WHERE entity_type = 'PAYMENT' AND entity_id = :paymentId AND action = 'CREATE'
          """,
      nativeQuery = true)
  List<Long> findChosenInvoiceIds(Long paymentId);
}
