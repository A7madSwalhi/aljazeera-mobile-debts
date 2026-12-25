package com.aljazeera.debts.invoices;

import com.aljazeera.debts.common.BaseRepository;
import java.util.Optional;
import java.util.UUID;

public interface InvoiceRepository extends BaseRepository<Invoice, Long> {

  Optional<Invoice> findByRequestKey(UUID requestKey);
}
