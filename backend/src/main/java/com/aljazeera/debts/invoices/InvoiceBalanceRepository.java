package com.aljazeera.debts.invoices;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Read only: the view is computed from invoices and payments. */
public interface InvoiceBalanceRepository extends Repository<InvoiceBalance, Long> {

  Optional<InvoiceBalance> findByInvoiceId(Long invoiceId);

  /** What the customer may still pay, the oldest first. Without the voided and paid invoices. */
  @Query(
      """
      select b from InvoiceBalance b where b.customerId = :customerId and b.remaining > 0
      order by b.invoiceDate, b.invoiceNo
      """)
  List<InvoiceBalance> findOpenByCustomerId(Long customerId);

  /** The paid ones too, the oldest first. Without the voided invoices. */
  @Query(
      """
      select b from InvoiceBalance b where b.customerId = :customerId
      order by b.invoiceDate, b.invoiceNo
      """)
  List<InvoiceBalance> findByCustomerId(Long customerId);

  /** What the customer owes now. Zero if there are no invoices. */
  @Query(
      "select coalesce(sum(b.remaining), 0) from InvoiceBalance b where b.customerId = :customerId")
  BigDecimal customerBalance(Long customerId);
}
