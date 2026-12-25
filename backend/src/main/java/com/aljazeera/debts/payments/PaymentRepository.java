package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.BaseRepository;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends BaseRepository<Payment, Long> {

  Optional<Payment> findByRequestKey(UUID requestKey);
}
