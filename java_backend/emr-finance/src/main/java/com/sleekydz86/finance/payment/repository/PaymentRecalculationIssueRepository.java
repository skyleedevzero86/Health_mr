package com.sleekydz86.finance.payment.repository;

import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.entity.PaymentRecalculationIssueEntity;
import com.sleekydz86.finance.payment.entity.RecalculationIssueReason;
import com.sleekydz86.finance.payment.entity.RecalculationIssueStatus;
import com.sleekydz86.finance.type.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentRecalculationIssueRepository extends JpaRepository<PaymentRecalculationIssueEntity, Long> {

    Optional<PaymentRecalculationIssueEntity> findByPaymentId(Long paymentId);

    @Query("select i.institutionCode as institutionCode, i.treatmentId as treatmentId, i.status as status, "
            + "p.paymentStatus as paymentStatus, p.paymentTotalAmount as totalAmount, p.paymentSelfPay as selfPay, "
            + "p.paymentCurrentMoney as currentMoney, p.paymentRemainMoney as remainMoney "
            + "from PaymentRecalculationIssueEntity i "
            + "join Payment p on p.paymentId = i.paymentId where i.paymentId = :paymentId "
            + "and i.reason = com.sleekydz86.finance.payment.entity.RecalculationIssueReason.QUALIFICATION_FAILED")
    Optional<QualificationWait> findQualificationWait(@Param("paymentId") Long paymentId);

    @Query("select p.inttCd as institutionCode, p.treatmentEntity.treatmentId as treatmentId, p.paymentStatus as paymentStatus, "
            + "p.paymentTotalAmount as totalAmount, p.paymentSelfPay as selfPay, "
            + "p.paymentCurrentMoney as currentMoney, p.paymentRemainMoney as remainMoney "
            + "from Payment p where p.paymentId = :paymentId")
    Optional<PaymentAmounts> findAmounts(@Param("paymentId") Long paymentId);

    @Query("select count(p) > 0 from Payment p where p.paymentId = :paymentId and p.inttCd = :inttCd "
            + "and p.paymentStatus in (com.sleekydz86.finance.type.PaymentStatus.UNPAID, com.sleekydz86.finance.type.PaymentStatus.PARTIAL) "
            + "and ((p.paymentTotalAmount.value <> (select coalesce(sum(f.medicalFeeAmount.value * f.quantity), 0) from medical_fee f "
            + "where f.treatmentEntity = p.treatmentEntity) "
            + "and (exists (select 1 from medical_fee f where f.treatmentEntity = p.treatmentEntity) "
            + "or exists (select 1 from PaymentRecalculationIssueEntity i where i.paymentId = p.paymentId "
            + "and i.status = com.sleekydz86.finance.payment.entity.RecalculationIssueStatus.PENDING))) "
            + "or (p.paymentSelfPay.value is not null and (p.selfPayRate is null or p.selfPayRate < 1) and p.coverageApplied = false "
            + "and exists (select 1 from medical_fee f where f.treatmentEntity = p.treatmentEntity and f.medicalFeeAmount.value * f.quantity <> 0 "
            + "and (f.coverageKind is null or f.coverageKind <> com.sleekydz86.finance.medicalfee.entity.CoverageKind.COVERED))) "
            + "or exists (select 1 from PaymentRecalculationIssueEntity i where i.paymentId = p.paymentId "
            + "and i.status = com.sleekydz86.finance.payment.entity.RecalculationIssueStatus.PENDING "
            + "and i.reason in (com.sleekydz86.finance.payment.entity.RecalculationIssueReason.FEE_CHANGED, "
            + "com.sleekydz86.finance.payment.entity.RecalculationIssueReason.PROCESSING_FAILED)))")
    boolean isAmountOutdated(@Param("paymentId") Long paymentId, @Param("inttCd") String inttCd);

    boolean existsByPaymentIdAndReasonAndStatus(Long paymentId, RecalculationIssueReason reason, RecalculationIssueStatus status);

    @Query("select i.reason from PaymentRecalculationIssueEntity i join Payment p on p.paymentId = i.paymentId "
            + "where i.paymentId = :paymentId and i.status = com.sleekydz86.finance.payment.entity.RecalculationIssueStatus.PENDING "
            + "and (i.reason in (com.sleekydz86.finance.payment.entity.RecalculationIssueReason.FEE_CHANGED, "
            + "com.sleekydz86.finance.payment.entity.RecalculationIssueReason.PROCESSING_FAILED) "
            + "or (i.reason = com.sleekydz86.finance.payment.entity.RecalculationIssueReason.QUALIFICATION_FAILED and p.selfPayRate is not null) "
            + "or (i.reason = com.sleekydz86.finance.payment.entity.RecalculationIssueReason.COVERAGE_UNKNOWN and p.paymentSelfPay.value is null))")
    Optional<RecalculationIssueReason> findUnfinishedRecalculation(@Param("paymentId") Long paymentId);

    @Query(value = "SELECT i.payment_id AS paymentId, i.treatment_id AS treatmentId, i.intt_cd AS institutionCode FROM payment_recalculation_issue i "
            + "JOIN payment p ON p.payment_id = i.payment_id "
            + "WHERE i.status = 'PENDING' AND i.updated_at < :before "
            + "AND (i.reason IN ('FEE_CHANGED', 'PROCESSING_FAILED') OR (i.reason = 'QUALIFICATION_FAILED' AND p.self_pay_rate IS NOT NULL)) "
            + "ORDER BY i.updated_at, i.issue_id LIMIT :size", nativeQuery = true)
    List<WaitingRecalculation> findWaitingRecalculations(@Param("before") LocalDateTime before, @Param("size") int size);

    interface WaitingRecalculation {

        Long getPaymentId();

        Long getTreatmentId();

        String getInstitutionCode();
    }

    interface PaymentAmounts {

        String getInstitutionCode();

        Long getTreatmentId();

        PaymentStatus getPaymentStatus();

        Money getTotalAmount();

        Money getSelfPay();

        Money getCurrentMoney();

        Money getRemainMoney();
    }

    interface QualificationWait {

        String getInstitutionCode();

        Long getTreatmentId();

        RecalculationIssueStatus getStatus();

        PaymentStatus getPaymentStatus();

        Money getTotalAmount();

        Money getSelfPay();

        Money getCurrentMoney();

        Money getRemainMoney();
    }
}
