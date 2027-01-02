package com.sleekydz86.care.consent.fhir;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.fhir.exception.FhirResourceNotFoundException;
import com.sleekydz86.fhir.web.FhirResponses;
import lombok.RequiredArgsConstructor;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Consent;
import org.hl7.fhir.r4.model.DocumentReference;
import org.hl7.fhir.r4.model.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.function.Function;

@Service
@Transactional
@RequiredArgsConstructor
public class ConsentFhirService {
    private static final String CONSENT = "Consent";
    private static final String DOCUMENT = "DocumentReference";
    private static final String AUDIT_ENTITY = "CONSENT";

    private final ConfirmedConsentRepository consents;
    private final PatientRepository patients;
    private final ConsentFhirMapper mapper;
    private final AuditService auditService;

    public Consent consent(Long userId, Long id, String reason) {
        return mapper.toConsent(read(CONSENT, userId, id, reason));
    }

    public DocumentReference document(Long userId, Long id, String reason) {
        return mapper.toDocument(read(DOCUMENT, userId, id, reason));
    }

    public Bundle consents(Long userId, String patient, String reason) {
        return search(CONSENT, userId, patient, reason, mapper::toConsent);
    }

    public Bundle documents(Long userId, String subject, String reason) {
        return search(DOCUMENT, userId, subject, reason, mapper::toDocument);
    }

    private ConfirmedConsent read(String type, Long userId, Long id, String reason) {
        ConfirmedConsent found = consents.findConfirmedFile(id)
                .filter(item -> inHospital(item.consent().getPatientNo()))
                .orElseThrow(() -> new FhirResourceNotFoundException(type, id));
        auditService.logRead(userId, AUDIT_ENTITY, "fhir:" + type + "/" + id, reason);
        return found;
    }

    private <R extends Resource> Bundle search(String type, Long userId, String patient, String reason,
                                               Function<ConfirmedConsent, R> change) {
        Long patientNo = FhirResponses.patientNo("Consent".equals(type) ? "patient" : "subject", patient);
        auditService.logRead(userId, AUDIT_ENTITY, "fhir:" + type + "?patient:" + patientNo, reason);
        List<ConfirmedConsent> found = inHospital(patientNo) ? consents.findConfirmedFiles(patientNo) : List.of();
        return FhirResponses.searchset(type, found.stream().map(change).toList());
    }

    private boolean inHospital(Long patientNo) {
        return patients.findByPatientNoAndInttCd(patientNo, TenantContext.requireTenantId()).isPresent();
    }
}
