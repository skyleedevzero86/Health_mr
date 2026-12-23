package com.sleekydz86.finance.payment.repository;

import com.sleekydz86.finance.payment.entity.PaymentTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransactionEntity, Long> {

    boolean existsByPaymentId(Long paymentId);

    Optional<PaymentTransactionEntity> findByPaymentIdAndRequestKey(Long paymentId, String requestKey);

    List<PaymentTransactionEntity> findByPaymentIdOrderByTransactionId(Long paymentId);
}
