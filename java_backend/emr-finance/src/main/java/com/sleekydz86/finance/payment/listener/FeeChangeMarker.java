package com.sleekydz86.finance.payment.listener;

import com.sleekydz86.finance.payment.service.PaymentChangeListener;
import com.sleekydz86.finance.payment.service.PaymentRecalculationIssueService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class FeeChangeMarker implements PaymentChangeListener {

    private final PaymentRecalculationIssueService issueService;

    @Override
    public void feesChanged(Long actorId, Long treatmentId, String reason) {
        issueService.markFeeChanged(treatmentId);
    }

    @Override
    public void cancelledOrRefunded(Long actorId, Long paymentId, String reason) {
    }
}
