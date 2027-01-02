package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.entity.PaymentRecalculationIssueEntity;
import com.sleekydz86.finance.payment.entity.RecalculationIssueReason;
import com.sleekydz86.finance.payment.entity.RecalculationIssueStatus;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PaymentRecalculationIssueService {

    private final PaymentRecalculationIssueRepository issueRepository;
    private final PaymentRepository paymentRepository;

    @Transactional
    public void record(PaymentEntity payment, RecalculationIssueReason reason) {
        Long paymentId = payment.getPaymentId();
        Long treatmentId = payment.getTreatmentEntity().getTreatmentId();
        issueRepository.findByPaymentId(paymentId).ifPresentOrElse(
                issue -> {
                    issue.fail(reason);
                    issueRepository.save(issue);
                },
                () -> issueRepository.save(
                        new PaymentRecalculationIssueEntity(payment.getInttCd(), paymentId, treatmentId, reason)));
    }

    @Transactional
    public void markFeeChanged(Long treatmentId) {
        paymentRepository.findOpenPaymentKey(treatmentId).ifPresent(key -> issueRepository.findByPaymentId(key.getPaymentId()).ifPresentOrElse(
                issue -> {
                    issue.waitFor(RecalculationIssueReason.FEE_CHANGED);
                    issueRepository.save(issue);
                },
                () -> issueRepository.save(PaymentRecalculationIssueEntity.feeChanged(
                        key.getInstitutionCode(), key.getPaymentId(), treatmentId))));
    }

    @Transactional
    public void recordFailure(Long treatmentId) {
        paymentRepository.findByTreatmentEntity_TreatmentId(treatmentId)
                .ifPresent(payment -> record(payment, RecalculationIssueReason.PROCESSING_FAILED));
    }

    @Transactional
    public void resolve(Long paymentId) {
        issueRepository.findByPaymentId(paymentId)
                .filter(issue -> issue.getStatus() == RecalculationIssueStatus.PENDING)
                .ifPresent(issue -> {
                    if (issue.isOnlyFeeChangeMark()) {
                        issueRepository.delete(issue);
                        return;
                    }
                    issue.resolve();
                    issueRepository.save(issue);
                });
    }

    @Transactional(readOnly = true)
    public boolean isPending(Long paymentId) {
        return issueRepository.findByPaymentId(paymentId)
                .filter(issue -> issue.getStatus() == RecalculationIssueStatus.PENDING)
                .isPresent();
    }

    @Transactional(readOnly = true)
    public boolean isAmountOutdated(Long paymentId) {
        return issueRepository.isAmountOutdated(paymentId, TenantContext.requireTenantId());
    }

    @Transactional(readOnly = true)
    public boolean isWaitingForCoverage(Long paymentId) {
        return issueRepository.existsByPaymentIdAndReasonAndStatus(paymentId,
                RecalculationIssueReason.COVERAGE_UNKNOWN, RecalculationIssueStatus.PENDING);
    }

    @Transactional(readOnly = true)
    public Optional<RecalculationIssueReason> findUnfinishedRecalculation(Long paymentId) {
        return issueRepository.findUnfinishedRecalculation(paymentId);
    }

    @Transactional(readOnly = true)
    public boolean isWaitingForQualification(Long paymentId) {
        return issueRepository.findQualificationWait(paymentId)
                .filter(wait -> wait.getStatus() == RecalculationIssueStatus.PENDING)
                .isPresent();
    }
}
