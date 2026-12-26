package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.BaseRepository;
import java.util.List;
import org.springframework.data.jpa.repository.Query;

public interface PaymentAllocationRepository extends BaseRepository<PaymentAllocation, Long> {

  List<PaymentAllocation> findByPaymentIdOrderById(Long paymentId);

  /** Oldest first, without the voided payments. */
  @Query(
      """
      select a from PaymentAllocation a join fetch a.payment p
      where a.invoice.id = :invoiceId and p.voidedAt is null
      order by p.paidAt, p.createdAt, p.id
      """)
  List<PaymentAllocation> findActiveByInvoiceId(Long invoiceId);

  /** The voided payments, in the same order. */
  @Query(
      """
      select a from PaymentAllocation a join fetch a.payment p
      where a.invoice.id = :invoiceId and p.voidedAt is not null
      order by p.paidAt, p.createdAt, p.id
      """)
  List<PaymentAllocation> findVoidedByInvoiceId(Long invoiceId);
}
