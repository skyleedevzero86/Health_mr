package com.sleekydz86.finance.payment.repository;

import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.entity.PaymentRecalculationIssueEntity;
import com.sleekydz86.finance.payment.entity.RecalculationIssueStatus;
import com.sleekydz86.finance.type.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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
