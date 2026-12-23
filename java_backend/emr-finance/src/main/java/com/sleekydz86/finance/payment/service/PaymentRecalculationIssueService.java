package com.sleekydz86.finance.payment.service;

import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.entity.PaymentRecalculationIssueEntity;
import com.sleekydz86.finance.payment.entity.RecalculationIssueReason;
import com.sleekydz86.finance.payment.entity.RecalculationIssueStatus;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    public void recordFailure(Long treatmentId) {
        paymentRepository.findByTreatmentEntity_TreatmentId(treatmentId)
                .ifPresent(payment -> record(payment, RecalculationIssueReason.PROCESSING_FAILED));
    }

    @Transactional
    public void resolve(Long paymentId) {
        issueRepository.findByPaymentId(paymentId)
                .filter(issue -> issue.getStatus() == RecalculationIssueStatus.PENDING)
                .ifPresent(issue -> {
                    issue.resolve();
                    issueRepository.save(issue);
                });
    }

    @Transactional(readOnly = true)
    public boolean isWaitingForQualification(Long paymentId) {
        return issueRepository.findByPaymentId(paymentId)
                .filter(issue -> issue.getStatus() == RecalculationIssueStatus.PENDING)
                .filter(issue -> issue.getReason() == RecalculationIssueReason.QUALIFICATION_FAILED)
                .isPresent();
    }
}
