package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.BaseRepository;
import java.util.List;

public interface InvoiceItemRepository extends BaseRepository<InvoiceItem, Long> {

  List<InvoiceItem> findByInvoiceIdOrderById(Long invoiceId);
}
