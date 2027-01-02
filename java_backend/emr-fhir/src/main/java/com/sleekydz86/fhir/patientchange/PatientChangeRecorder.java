package com.sleekydz86.fhir.patientchange;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.fhir.hl7v2.Hl7v2AcceptedHandler;
import com.sleekydz86.fhir.hl7v2.Hl7v2AdtData;
import com.sleekydz86.fhir.hl7v2.Hl7v2Message;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
public class PatientChangeRecorder implements Hl7v2AcceptedHandler {

    private final Hl7PatientChangeRepository repository;
    private final PatientRepository patientRepository;

    @Override
    public void accepted(Long messageId, Hl7v2AdtData data, Hl7v2Message message) {
        String institution = TenantContext.requireTenantId();
        ReceivedPatient received = ReceivedPatient.of(data, message, LocalDateTime.now());
        Hl7PatientChangeEntity change = Hl7PatientChangeEntity.of(messageId, institution, received);
        PatientEntity patient = received.patientNo() == null ? null
                : patientRepository.findForNewRecord(received.patientNo(), institution).orElse(null);
        if (patient != null && PatientComparison.of(change, patient).nothingToTell()) {
            change.markUnchanged();
        }
        repository.saveAndFlush(change);
    }

    @Override
    public boolean acceptedElsewhere(Long messageId) {
        return repository.existsByMessageIdAndInttCdNot(messageId, TenantContext.requireTenantId());
    }
}
