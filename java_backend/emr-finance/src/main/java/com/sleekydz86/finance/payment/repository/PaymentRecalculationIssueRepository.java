package com.sleekydz86.finance.payment.repository;

import com.sleekydz86.finance.payment.entity.PaymentRecalculationIssueEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentRecalculationIssueRepository extends JpaRepository<PaymentRecalculationIssueEntity, Long> {

    Optional<PaymentRecalculationIssueEntity> findByPaymentId(Long paymentId);
}
