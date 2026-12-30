package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.care.opinion.repository.MedicalOpinionRepository;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.prescription.service.TreatmentPrescriptionQuery;
import com.sleekydz86.emrclinical.treatment.service.ClinicalCancelListener;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SourceCancelHandler implements ClinicalCancelListener {

    private final SignedDocumentCancelService cancelService;
    private final TreatmentPrescriptionQuery prescriptionQuery;
    private final MedicalOpinionRepository opinionRepository;

    @Override
    public void prescriptionCancelled(Long actorId, Long prescriptionId, String reason) {
        cancelService.cancelBySource(actorId, SignedDocumentKind.PRESCRIPTION, prescriptionId, reason);
    }

    @Override
    public void treatmentCancelled(Long actorId, Long treatmentId, String reason) {
        prescriptionQuery.prescriptionIds(treatmentId)
                .forEach(id -> cancelService.cancelBySource(actorId, SignedDocumentKind.PRESCRIPTION, id, reason));
        opinionRepository.findIds(treatmentId, TenantContext.requireTenantId())
                .forEach(id -> cancelService.cancelBySource(actorId, SignedDocumentKind.OPINION, id, reason));
    }

    @Override
    public void certificateRevoked(Long actorId, Long certificateId, String reason) {
        cancelService.cancelBySource(actorId, SignedDocumentKind.CERTIFICATE, certificateId, reason);
    }
}
