package com.sleekydz86.finance.payment.recovery;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository;
import com.sleekydz86.finance.payment.repository.PaymentRecalculationIssueRepository.WaitingRecalculation;
import com.sleekydz86.finance.payment.service.PaymentRecalculationIssueService;
import com.sleekydz86.finance.payment.service.PaymentRecalculationService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Slf4j
@Component
@ConditionalOnProperty(name = "payment.recalculation-recovery.enabled", havingValue = "true", matchIfMissing = true)
public class PaymentRecalculationRecoveryJob {

    public static final String METER = "payment.recalculation.recovery";

    private final PaymentRecalculationIssueRepository issueRepository;
    private final PaymentRecalculationService recalculationService;
    private final PaymentRecalculationIssueService issueService;
    private final NotificationPublisher notificationPublisher;
    private final MeterRegistry registry;
    private final int batchLimit;
    private final Duration grace;

    public PaymentRecalculationRecoveryJob(PaymentRecalculationIssueRepository issueRepository,
            PaymentRecalculationService recalculationService, PaymentRecalculationIssueService issueService,
            NotificationPublisher notificationPublisher, ObjectProvider<MeterRegistry> registryProvider,
            @Value("${payment.recalculation-recovery.batch-limit:50}") int batchLimit,
            @Value("${payment.recalculation-recovery.grace:PT1M}") Duration grace) {
        this.issueRepository = issueRepository;
        this.recalculationService = recalculationService;
        this.issueService = issueService;
        this.notificationPublisher = notificationPublisher;
        this.registry = registryProvider.getIfAvailable(SimpleMeterRegistry::new);
        this.batchLimit = batchLimit;
        this.grace = grace;
    }

    @Scheduled(fixedDelayString = "${payment.recalculation-recovery.interval:PT5M}",
            initialDelayString = "${payment.recalculation-recovery.initial-delay:PT1M}")
    public void scheduledRecover() {
        recover();
    }

    public RecoveryResult recover() {
        List<WaitingRecalculation> waiting = issueRepository.findWaitingRecalculations(LocalDateTime.now().minus(grace), batchLimit);
        int recovered = 0;
        int needsCheck = 0;
        int lockBusy = 0;
        int failed = 0;
        for (WaitingRecalculation item : waiting) {
            enter(item.getInstitutionCode());
            try {
                recalculationService.recalculate(item.getTreatmentId());
                if (issueService.isPending(item.getPaymentId())) {
                    needsCheck++;
                    count("needs_check");
                } else {
                    recovered++;
                    count("recovered");
                }
            } catch (PessimisticLockingFailureException busy) {
                lockBusy++;
                count("lock_busy");
                log.warn("수납 금액 재계산 복구가 잠금 경합으로 다음 주기에 다시 시도합니다: TreatmentId={}", item.getTreatmentId());
            } catch (Exception failure) {
                failed++;
                count("failed");
                log.error("수납 금액 재계산 복구 실패: TreatmentId={}", item.getTreatmentId(), failure);
                report(item);
            } finally {
                TenantContext.clear();
            }
        }
        if (!waiting.isEmpty()) {
            log.info("밀린 수납 금액 재계산 복구 결과: 대상={} 복구={} 확인필요={} 잠금경합={} 실패={}", waiting.size(), recovered, needsCheck, lockBusy, failed);
        }
        return new RecoveryResult(waiting.size(), recovered, needsCheck, lockBusy, failed);
    }

    private static void enter(String institution) {
        TenantContext.clear();
        if (institution != null) {
            TenantContext.setTenantIds(List.of(institution));
            TenantContext.setTenantId(institution);
        }
    }

    private void count(String result) {
        registry.counter(METER, "result", result).increment();
    }

    private void report(WaitingRecalculation item) {
        try {
            issueService.recordFailure(item.getTreatmentId());
            if (item.getInstitutionCode() != null) {
                notificationPublisher.publish(new NotificationDraft(
                        item.getInstitutionCode(), Set.of(RoleType.STAFF), null,
                        NotificationType.PAYMENT_RECOVERY_FAILED, "수납 금액 재계산 실패",
                        "진료 번호 " + item.getTreatmentId() + " 의 바뀐 진료비를 수납 금액에 반영하지 못했습니다. 반영될 때까지 수납할 수 없습니다.",
                        "TREATMENT", String.valueOf(item.getTreatmentId()), "RECALCULATION:" + item.getTreatmentId()));
            }
        } catch (Exception recordError) {
            log.error("수납 금액 재계산 실패 기록 저장 실패: TreatmentId={}", item.getTreatmentId(), recordError);
        }
    }

    public record RecoveryResult(int targets, int recovered, int needsCheck, int lockBusy, int failed) {
    }
}
