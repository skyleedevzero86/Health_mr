package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TreatmentPaymentQuery {

    private final PaymentRepository paymentRepository;

    public List<Long> paymentIds(Long treatmentId) {
        return paymentRepository.findIdsOfTreatment(treatmentId, TenantContext.requireTenantId());
    }
}
