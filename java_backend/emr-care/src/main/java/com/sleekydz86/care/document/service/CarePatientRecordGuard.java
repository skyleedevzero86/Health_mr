package com.sleekydz86.care.document.service;

import com.sleekydz86.care.consent.repository.ConsentInstanceRepository;
import com.sleekydz86.care.document.repository.MedicalDocumentRepository;
import com.sleekydz86.core.clinical.PatientRecordGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CarePatientRecordGuard implements PatientRecordGuard {

    private final ConsentInstanceRepository consentRepository;
    private final MedicalDocumentRepository documentRepository;

    @Override
    public boolean hasRecords(Long patientNo) {
        return consentRepository.existsByPatientNo(patientNo) || documentRepository.existsByPatientNo(patientNo);
    }
}
