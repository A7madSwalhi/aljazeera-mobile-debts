package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.BaseRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends BaseRepository<Payment, Long> {

  Optional<Payment> findByRequestKey(UUID requestKey);

  /**
   * The latest payment of this amount that was entered since then, by anyone and in any way, also
   * with an invoice (BR-11). A voided one was taken back, so it is not a payment any more.
   */
  @Query(
      """
      select p from Payment p
      where p.customer.id = :customerId and p.amount = :amount
        and p.createdAt >= :since and p.voidedAt is null
      order by p.createdAt desc, p.id desc
      limit 1
      """)
  Optional<Payment> findSimilar(Long customerId, BigDecimal amount, Instant since);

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
