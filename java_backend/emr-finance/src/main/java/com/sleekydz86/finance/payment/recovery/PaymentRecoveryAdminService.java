package com.sleekydz86.finance.payment.recovery;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.lock.exception.LockAcquisitionException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.type.PaymentMethod;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class PaymentRecoveryAdminService {

    public static final int MAX_PAGE_SIZE = 100;

    private final PaymentRecoveryAdminQuery query;
    private final PaymentService paymentService;
    private final RecoveryAttemptRecorder attemptRecorder;
    private final AuditService auditService;
    private final int maxAttempts;
    private final int lookbackDays;

    public PaymentRecoveryAdminService(PaymentRecoveryAdminQuery query, PaymentService paymentService,
            RecoveryAttemptRecorder attemptRecorder, AuditService auditService,
            @Value("${payment.recovery.max-attempts:3}") int maxAttempts,
            @Value("${payment.recovery.lookback-days:7}") int lookbackDays) {
        this.query = query;
        this.paymentService = paymentService;
        this.attemptRecorder = attemptRecorder;
        this.auditService = auditService;
        this.maxAttempts = maxAttempts;
        this.lookbackDays = lookbackDays;
    }

    public RecoveryPage list(RecoveryCaseState state, int page, int size) {
        String institution = TenantContext.requireTenantId();
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        List<PaymentRecoveryAdminQuery.RecoveryCase> items =
                query.list(institution, state, maxAttempts, lookbackDays, safeSize, safePage * safeSize);
        long total = query.count(institution, state, maxAttempts, lookbackDays);
        return new RecoveryPage(items, total, safePage, safeSize, maxAttempts, lookbackDays);
    }

    public Map<String, Long> countByState(String institution) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (RecoveryCaseState state : RecoveryCaseState.values()) {
            counts.put(state.name(), query.count(institution, state, maxAttempts, lookbackDays));
        }
        return counts;
    }

    public RetryOutcome retry(Long userId, Long treatmentId) {
        String institution = TenantContext.requireTenantId();
        query.findOne(institution, treatmentId, maxAttempts, lookbackDays)
                .orElseThrow(() -> new NotFoundException("결제가 누락된 진료를 찾을 수 없습니다."));
        try {
            PaymentRegisterRequest request = new PaymentRegisterRequest();
            request.setTreatmentId(treatmentId);
            request.setPaymentMethod(PaymentMethod.CASH);
            paymentService.registerPayment(request);
            audit(userId, treatmentId, "CREATED", "SUCCESS");
            return RetryOutcome.CREATED;
        } catch (DuplicateException | DataIntegrityViolationException e) {
            audit(userId, treatmentId, "ALREADY_EXISTS", "SUCCESS");
            return RetryOutcome.ALREADY_EXISTS;
        } catch (LockAcquisitionException | PessimisticLockingFailureException e) {
            audit(userId, treatmentId, "LOCK_BUSY", "FAILURE");
            throw new BusinessException("다른 처리가 진행 중입니다. 잠시 후 다시 시도해 주세요.");
        } catch (RuntimeException e) {
            recordFailureSafely(treatmentId, institution, e);
            audit(userId, treatmentId, "FAILED:" + e.getClass().getSimpleName(), "FAILURE");
            throw e;
        }
    }

    private void recordFailureSafely(Long treatmentId, String institution, RuntimeException cause) {
        try {
            attemptRecorder.recordFailure(treatmentId, institution, cause.getClass().getSimpleName());
        } catch (Exception recordError) {
            log.error("수동 재처리 실패 기록 저장 실패: TreatmentId={}", treatmentId, recordError);
        }
    }

    private void audit(Long userId, Long treatmentId, String result, String outcome) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("result", result);
        try {
            auditService.logAudit(userId, "PAYMENT_RECOVERY_RETRY", "Treatment", String.valueOf(treatmentId),
                    null, after, null, null, outcome);
        } catch (RuntimeException e) {
            log.error("수동 재처리의 감사 기록을 남기지 못했고 처리 결과는 그대로 답합니다. TreatmentId={} 까닭={}", treatmentId,
                    e.getClass().getSimpleName());
        }
    }

    public enum RetryOutcome {
        CREATED,
        ALREADY_EXISTS
    }

    public record RecoveryPage(List<PaymentRecoveryAdminQuery.RecoveryCase> items, long total, int page, int size,
                               int maxAttempts, int lookbackDays) {
    }
}
