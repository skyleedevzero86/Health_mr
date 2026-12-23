package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.entity.PaymentRecalculationIssueEntity;
import com.sleekydz86.finance.payment.entity.RecalculationIssueReason;
import com.sleekydz86.finance.payment.entity.RecalculationIssueStatus;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PaymentBasisGate {

    private final PaymentRecalculationIssueRepository issueRepository;
    private final PaymentRecalculationService recalculationService;

    public void requireDecidedBasis(Long paymentId) {
        PaymentRecalculationIssueEntity issue = waiting(paymentId);
        if (issue == null) {
            return;
        }
        recalculationService.recalculate(issue.getTreatmentId());
        if (waiting(paymentId) != null) {
            throw new BusinessException("자격 정보를 확인하지 못해 아직 수납할 수 없습니다. 잠시 뒤 다시 시도해 주세요.");
        }
        throw new BusinessException("자격을 확인해 금액을 다시 계산했습니다. 금액을 확인한 뒤 다시 수납해 주세요.");
    }

    private PaymentRecalculationIssueEntity waiting(Long paymentId) {
        return issueRepository.findByPaymentId(paymentId)
                .filter(issue -> TenantContext.requireTenantId().equals(issue.getInstitutionCode()))
                .filter(issue -> issue.getStatus() == RecalculationIssueStatus.PENDING)
                .filter(issue -> issue.getReason() == RecalculationIssueReason.QUALIFICATION_FAILED)
                .orElse(null);
    }
}
