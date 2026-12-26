package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.BaseRepository;
import java.util.List;
import org.springframework.data.jpa.repository.Query;

public interface InvoiceItemRepository extends BaseRepository<InvoiceItem, Long> {

  List<InvoiceItem> findByInvoiceIdOrderById(Long invoiceId);

  @Query(
      """
      select i from InvoiceItem i join fetch i.product p join fetch p.category
      where i.invoice.id = :invoiceId order by i.id
      """)
  List<InvoiceItem> findWithCategoryByInvoiceId(Long invoiceId);
}
