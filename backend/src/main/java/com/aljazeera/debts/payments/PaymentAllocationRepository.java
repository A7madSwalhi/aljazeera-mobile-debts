package com.aljazeera.debts.payments;

import com.aljazeera.debts.common.BaseRepository;
import java.util.List;

public interface PaymentAllocationRepository extends BaseRepository<PaymentAllocation, Long> {

  List<PaymentAllocation> findByPaymentIdOrderById(Long paymentId);
}
