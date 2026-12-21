package com.sleekydz86.finance.payment.recovery;

import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.lock.exception.LockAcquisitionException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.type.PaymentMethod;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(name = "payment.recovery.enabled", havingValue = "true", matchIfMissing = true)
public class TreatmentPaymentRecoveryJob {

    private final MissingPaymentQuery missingPaymentQuery;
    private final PaymentService paymentService;
    private final int batchLimit;
    private final int graceMinutes;
    private final int maxAttempts;
    private final int lookbackDays;
    private final RecoveryAttemptRecorder attemptRecorder;
    private final NotificationPublisher notificationPublisher;

    public TreatmentPaymentRecoveryJob(MissingPaymentQuery missingPaymentQuery, PaymentService paymentService,
            RecoveryAttemptRecorder attemptRecorder, NotificationPublisher notificationPublisher,
            @Value("${payment.recovery.batch-limit:50}") int batchLimit,
            @Value("${payment.recovery.grace-minutes:30}") int graceMinutes,
            @Value("${payment.recovery.max-attempts:3}") int maxAttempts,
            @Value("${payment.recovery.lookback-days:7}") int lookbackDays) {
        this.lookbackDays = lookbackDays;
        this.notificationPublisher = notificationPublisher;
        this.attemptRecorder = attemptRecorder;
        this.maxAttempts = maxAttempts;
        this.missingPaymentQuery = missingPaymentQuery;
        this.paymentService = paymentService;
        this.batchLimit = batchLimit;
        this.graceMinutes = graceMinutes;
    }

    @Scheduled(fixedDelayString = "${payment.recovery.interval:PT30M}",
            initialDelayString = "${payment.recovery.initial-delay:PT10M}")
    public void scheduledRecover() {
        recover();
    }

    public RecoveryResult recover() {
        List<MissingPaymentQuery.MissingPayment> missing = missingPaymentQuery.find(batchLimit, graceMinutes, maxAttempts, lookbackDays);
        int created = 0;
        int alreadyExists = 0;
        int failed = 0;
        int lockBusy = 0;
        for (MissingPaymentQuery.MissingPayment item : missing) {
            TenantContext.clear();
            TenantContext.setTenantIds(List.of(item.institutionCode()));
            TenantContext.setTenantId(item.institutionCode());
            try {
                PaymentRegisterRequest request = new PaymentRegisterRequest();
                request.setTreatmentId(item.treatmentId());
                request.setPaymentMethod(PaymentMethod.CASH);
                paymentService.registerPayment(request);
                created++;
            } catch (DuplicateException | DataIntegrityViolationException e) {
                alreadyExists++;
            } catch (LockAcquisitionException | PessimisticLockingFailureException e) {
                lockBusy++;
                log.warn("결제 복구 잠금 경합으로 다음 주기에 다시 시도합니다: TreatmentId={}", item.treatmentId());
            } catch (Exception e) {
                failed++;
                log.error("누락된 결제 복구 실패: TreatmentId={}", item.treatmentId(), e);
                recordFailureSafely(item, e);
            } finally {
                TenantContext.clear();
            }
        }
        if (!missing.isEmpty()) {
            log.info("누락된 결제 복구 결과: 대상={} 생성={} 이미있음={} 잠금경합={} 실패={}", missing.size(), created, alreadyExists, lockBusy, failed);
        }
        return new RecoveryResult(missing.size(), created, alreadyExists, failed, lockBusy);
    }

    private void recordFailureSafely(MissingPaymentQuery.MissingPayment item, Exception cause) {
        try {
            attemptRecorder.recordFailure(item.treatmentId(), item.institutionCode(), cause.getClass().getSimpleName());
            notificationPublisher.publish(new NotificationDraft(
                    item.institutionCode(), java.util.Set.of(RoleType.STAFF), null,
                    NotificationType.PAYMENT_RECOVERY_FAILED, "결제 복구 실패",
                    "진료 번호 " + item.treatmentId() + " 의 결제 자동 복구가 실패했습니다. 결제 복구 관리에서 확인해 주세요.",
                    "TREATMENT", String.valueOf(item.treatmentId()), "RECOVERY:" + item.treatmentId()));
        } catch (Exception recordError) {
            log.error("결제 복구 실패 기록 저장 실패: TreatmentId={}", item.treatmentId(), recordError);
        }
    }

    public record RecoveryResult(int targets, int created, int alreadyExists, int failed, int lockBusy) {
        public RecoveryResult(int targets, int created, int alreadyExists, int failed) {
            this(targets, created, alreadyExists, failed, 0);
        }
    }
}
