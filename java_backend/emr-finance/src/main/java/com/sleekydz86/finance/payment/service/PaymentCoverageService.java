package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeResponse;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeUpdateRequest;
import com.sleekydz86.finance.medicalfee.entity.CoverageKind;
import com.sleekydz86.finance.medicalfee.entity.MedicalFeeEntity;
import com.sleekydz86.finance.medicalfee.repository.MedicalFeeRepository;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeService;
import com.sleekydz86.finance.payment.dto.CoverageConfirmRequest;
import com.sleekydz86.finance.payment.dto.CoverageConfirmResponse;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository.PaymentAmounts;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.permission.FinancePermissionPolicy;
import com.sleekydz86.finance.type.PaymentStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentCoverageService {

    private static final String ENTITY = "Payment";
    private static final String COVERAGE_RESULT = "PAYMENT_COVERAGE_RESULT";

    private final PaymentRepository paymentRepository;
    private final PaymentRecalculationIssueRepository issueRepository;
    private final PaymentRecalculationIssueService issueService;
    private final PaymentRecalculationService recalculationService;
    private final MedicalFeeService medicalFeeService;
    private final MedicalFeeRepository medicalFeeRepository;
    private final FinancePermissionPolicy permissionPolicy;
    private final AuditService auditService;
    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    public CoverageConfirmResponse confirm(Long userId, Long treatmentId, CoverageConfirmRequest request) {
        String institution = TenantContext.requireTenantId();
        if (!permissionPolicy.canManagePolicy(userId)) {
            throw new ForbiddenException("급여 구분을 확인할 권한이 없습니다. 시스템 관리자에게 수납 정책 관리 권한을 요청해 주세요.");
        }
        Map<Long, CoverageKind> confirmed = new LinkedHashMap<>();
        request.items().forEach(item -> confirmed.put(item.medicalFeeId(), item.coverageKind()));
        if (confirmed.size() != request.items().size()) {
            throw new BusinessException("같은 진료비를 두 번 보냈습니다. 다시 확인해 주세요.");
        }
        TransactionTemplate saving = new TransactionTemplate(transactionManager);
        saving.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        Saved saved = saving.execute(status -> save(userId, institution, treatmentId, confirmed, request.reason().trim()));
        Long paymentId = saved.paymentId();
        PaymentAmounts before = saved.before();

        String problem = recalculate(treatmentId, paymentId);
        PaymentAmounts after = issueRepository.findAmounts(paymentId).orElse(before);
        boolean decided = problem == null && after.getSelfPay() != null;
        recordResult(COVERAGE_RESULT, userId, paymentId, before, after, decided);
        return new CoverageConfirmResponse(paymentId, decided,
                decided ? "급여 구분을 확인해 금액을 다시 계산했습니다."
                        : problem != null ? problem : "급여 구분은 저장했지만 금액이 정해지지 않았습니다. 수납 상태를 다시 확인해 주세요.", after.getPaymentStatus(),
                won(after.getTotalAmount()), won(after.getSelfPay()), won(after.getCurrentMoney()), won(after.getRemainMoney()));
    }

    public MedicalFeeResponse changeFee(Long medicalFeeId, MedicalFeeUpdateRequest request) {
        String institution = TenantContext.requireTenantId();
        Long treatmentId = request.getMedicalTypeId() == null && request.getMedicalFeeAmount() == null ? null
                : medicalFeeRepository.findTreatmentId(medicalFeeId, institution).orElse(null);
        Long paymentId = treatmentId == null ? null
                : paymentRepository.findOpenPaymentKey(treatmentId).map(PaymentRepository.PaymentKey::getPaymentId).orElse(null);
        if (paymentId == null) {
            return medicalFeeService.updateMedicalFee(medicalFeeId, request);
        }
        CoverageKind earlier = medicalFeeRepository.findCoverageKind(medicalFeeId).orElse(null);
        PaymentAmounts before = issueRepository.findAmounts(paymentId).orElseThrow(PaymentCoverageService::notFound);
        MedicalFeeResponse changed = medicalFeeService.updateMedicalFee(medicalFeeId, request);
        if (changed.getCoverageKind() != earlier || request.getMedicalFeeAmount() != null) {
            String problem = recalculate(treatmentId, paymentId);
            PaymentAmounts after = issueRepository.findAmounts(paymentId).orElse(before);
            if (changed.getCoverageKind() != earlier || problem != null || !amounts(before).equals(amounts(after))) {
                recordResult(changed.getCoverageKind() != earlier ? COVERAGE_RESULT : "PAYMENT_AMOUNT_RESULT", PaymentService.currentUserId(), paymentId, before, after, problem == null && after.getSelfPay() != null);
            }
        }
        return changed;
    }

    private record Saved(Long paymentId, PaymentAmounts before) {
    }

    private Saved save(Long userId, String institution, Long treatmentId, Map<Long, CoverageKind> confirmed, String reason) {
        PaymentEntity payment = paymentRepository.findByTreatmentEntity_TreatmentId(treatmentId)
                .filter(found -> institution.equals(found.getInttCd()))
                .orElseThrow(PaymentCoverageService::notFound);
        paymentRepository.lockTreatment(treatmentId);
        entityManager.refresh(payment, LockModeType.PESSIMISTIC_WRITE);
        if (payment.getPaymentStatus() != PaymentStatus.UNPAID && payment.getPaymentStatus() != PaymentStatus.PARTIAL) {
            throw new BusinessException("완납했거나 취소하거나 환불한 수납은 바꾸지 않습니다. 미수납과 일부 수납만 급여 구분을 확인할 수 있습니다.");
        }
        PaymentAmounts before = issueRepository.findAmounts(payment.getPaymentId()).orElseThrow(PaymentCoverageService::notFound);
        List<MedicalFeeEntity> fees = medicalFeeService.confirmCoverage(treatmentId, confirmed);

        Map<String, Object> earlier = amounts(before);
        earlier.put("fees", fees.stream().map(fee -> line(fee, null)).toList());
        Map<String, Object> now = new LinkedHashMap<>();
        now.put("fees", fees.stream().map(fee -> line(fee, fee.getCoverageKind())).toList());
        now.put("reason", reason);
        auditService.logAuditRequired(userId, "PAYMENT_COVERAGE_CONFIRM", ENTITY, String.valueOf(payment.getPaymentId()), earlier, now, null, null);
        return new Saved(payment.getPaymentId(), before);
    }

    private String recalculate(Long treatmentId, Long paymentId) {
        try {
            String problem = recalculationService.recalculate(treatmentId).orElse(null);
            return problem == null && issueService.isWaitingForQualification(paymentId)
                    ? "급여 구분은 저장했지만 자격 정보를 확인하지 못해 금액을 아직 정하지 못했습니다. 잠시 뒤 수납할 때 다시 확인합니다." : problem;
        } catch (RuntimeException e) {
            log.error("급여 구분이나 단가를 바꾼 뒤 금액을 다시 계산하지 못했습니다: TreatmentId={}", treatmentId, e);
            try {
                issueService.recordFailure(treatmentId);
            } catch (RuntimeException recording) {
                log.error("재계산 실패 기록을 남기지 못했습니다: TreatmentId={}", treatmentId, recording);
            }
            return "급여 구분은 저장했지만 금액을 다시 계산하지 못했습니다. 수납하기 전에 다시 계산합니다.";
        }
    }

    private void recordResult(String action, Long userId, Long paymentId, PaymentAmounts before, PaymentAmounts after, boolean decided) {
        try {
            auditService.logAudit(userId, action, ENTITY, String.valueOf(paymentId),
                    amounts(before), amounts(after), null, null, decided ? "SUCCESS" : "FAILURE");
        } catch (RuntimeException e) {
            log.error("급여 구분이나 단가를 바꾼 뒤 금액의 감사 기록을 남기지 못했고 처리 결과는 그대로 답합니다. PaymentId={} 까닭={}", paymentId,
                    e.getClass().getSimpleName());
        }
    }

    private static Map<String, Object> amounts(PaymentAmounts amounts) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("paymentStatus", amounts.getPaymentStatus().name());
        values.put("totalAmount", won(amounts.getTotalAmount()));
        values.put("selfPay", won(amounts.getSelfPay()));
        values.put("currentMoney", won(amounts.getCurrentMoney()));
        values.put("remainMoney", won(amounts.getRemainMoney()));
        return values;
    }

    private static Map<String, Object> line(MedicalFeeEntity fee, CoverageKind kind) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("medicalFeeId", fee.getMedicalFeeId());
        values.put("coverageKind", kind == null ? null : kind.name());
        return values;
    }

    private static Long won(Money money) {
        return money == null ? null : money.getValue();
    }

    private static NotFoundException notFound() {
        return new NotFoundException("급여 구분을 확인할 수납을 찾을 수 없습니다.");
    }
}
