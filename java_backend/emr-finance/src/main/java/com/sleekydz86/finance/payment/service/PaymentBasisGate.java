package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.entity.RecalculationIssueStatus;
import com.sleekydz86.finance.payment.exception.PaymentAmountCheckException;
import com.sleekydz86.finance.payment.exception.PaymentAmountOutdatedException;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository.PaymentAmounts;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository.QualificationWait;
import com.sleekydz86.finance.type.PaymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class PaymentBasisGate {

    private static final String LOOKUP_FAILED = "자격 정보를 확인하지 못해 아직 수납할 수 없습니다. 잠시 뒤 다시 시도해 주세요.";

    private final PaymentRecalculationIssueRepository issueRepository;
    private final PaymentRecalculationService recalculationService;

    public <T> T collect(Long paymentId, Supplier<T> collecting) {
        requireCollectible(paymentId);
        try {
            return collecting.get();
        } catch (PaymentAmountOutdatedException changedMeanwhile) {
            requireCollectible(paymentId);
            return collecting.get();
        }
    }

    private void requireCollectible(Long paymentId) {
        requireDecidedBasis(paymentId);
        requireCurrentAmount(paymentId);
    }

    private void requireCurrentAmount(Long paymentId) {
        String institution = TenantContext.requireTenantId();
        if (!issueRepository.isAmountOutdated(paymentId, institution)) {
            return;
        }
        PaymentAmounts before = issueRepository.findAmounts(paymentId).orElseThrow(PaymentAmountOutdatedException::new);
        Optional<String> undecided = recalculationService.recalculate(before.getTreatmentId());
        if (undecided.isPresent()) {
            throw new BusinessException(undecided.get());
        }
        if (issueRepository.isAmountOutdated(paymentId, institution)) {
            throw new PaymentAmountOutdatedException();
        }
        PaymentAmounts now = issueRepository.findAmounts(paymentId).orElse(before);
        throw new PaymentAmountCheckException("바뀐 진료비로 금액을 다시 계산했습니다.", now.getPaymentStatus(),
                now.getTotalAmount(), now.getSelfPay(), now.getCurrentMoney(), now.getRemainMoney());
    }

    public void requireDecidedBasis(Long paymentId) {
        QualificationWait wait = findWait(paymentId).orElse(null);
        if (wait == null || wait.getPaymentStatus() == PaymentStatus.PAID) {
            return;
        }
        if (wait.getPaymentStatus() == PaymentStatus.CANCELLED || wait.getPaymentStatus() == PaymentStatus.REFUNDED) {
            throw new BusinessException("취소되거나 환불된 결제는 수납할 수 없습니다.");
        }
        if (!isPending(wait)) {
            return;
        }
        Optional<String> typeProblem = recalculationService.recalculate(wait.getTreatmentId());
        QualificationWait decided = findWait(paymentId).orElse(wait);
        if (isPending(decided)) {
            throw new BusinessException(typeProblem.orElse(LOOKUP_FAILED));
        }
        throw new PaymentAmountCheckException("자격을 확인해 금액을 다시 계산했습니다.", decided.getPaymentStatus(),
                decided.getTotalAmount(), decided.getSelfPay(), decided.getCurrentMoney(), decided.getRemainMoney());
    }

    private Optional<QualificationWait> findWait(Long paymentId) {
        return issueRepository.findQualificationWait(paymentId)
                .filter(wait -> TenantContext.requireTenantId().equals(wait.getInstitutionCode()));
    }

    private static boolean isPending(QualificationWait wait) {
        return wait.getStatus() == RecalculationIssueStatus.PENDING;
    }
}
