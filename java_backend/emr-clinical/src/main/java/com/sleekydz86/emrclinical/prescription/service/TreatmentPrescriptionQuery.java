package com.sleekydz86.emrclinical.prescription.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TreatmentPrescriptionQuery {

    private final PrescriptionRepository prescriptionRepository;

    public List<Long> prescriptionIds(Long treatmentId) {
        return prescriptionRepository.findIdsByTreatmentIdAndInttCd(treatmentId, TenantContext.requireTenantId());
    }
}
