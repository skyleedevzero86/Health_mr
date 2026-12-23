package com.sleekydz86.finance.payment.listener;

import com.sleekydz86.finance.medicalfee.event.MedicalFeeCreatedEvent;
import com.sleekydz86.finance.medicalfee.event.MedicalFeeDeletedEvent;
import com.sleekydz86.finance.medicalfee.event.MedicalFeeUpdatedEvent;
import com.sleekydz86.finance.payment.service.PaymentRecalculationIssueService;
import com.sleekydz86.finance.payment.service.PaymentRecalculationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class MedicalFeeChangedEventListener {

    private final PaymentRecalculationService recalculationService;
    private final PaymentRecalculationIssueService issueService;

    @TransactionalEventListener(fallbackExecution = true)
    @Async
    public void handleMedicalFeeCreated(MedicalFeeCreatedEvent event) {
        recalculate(event.getTreatmentId());
    }

    @TransactionalEventListener(fallbackExecution = true)
    @Async
    public void handleMedicalFeeUpdated(MedicalFeeUpdatedEvent event) {
        recalculate(event.getTreatmentId());
    }

    @TransactionalEventListener(fallbackExecution = true)
    @Async
    public void handleMedicalFeeDeleted(MedicalFeeDeletedEvent event) {
        recalculate(event.getTreatmentId());
    }

    private void recalculate(Long treatmentId) {
        try {
            recalculationService.recalculate(treatmentId);
        } catch (Exception exception) {
            log.error("결제 금액 재계산 실패: TreatmentId={}", treatmentId, exception);
            try {
                issueService.recordFailure(treatmentId);
            } catch (Exception recordingFailure) {
                log.error("재계산 실패 기록을 남기지 못했습니다: TreatmentId={}", treatmentId, recordingFailure);
            }
        }
    }
}
