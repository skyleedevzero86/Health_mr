package com.sleekydz86.care.document.service;

import com.sleekydz86.care.consent.repository.ConsentInstanceRepository;
import com.sleekydz86.care.document.repository.MedicalDocumentRepository;
import com.sleekydz86.care.opinion.repository.MedicalOpinionRepository;
import com.sleekydz86.care.signeddocument.repository.SignedDocumentRepository;
import com.sleekydz86.care.visitconfirmation.repository.VisitConfirmationRepository;
import com.sleekydz86.core.clinical.PatientRecordGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CarePatientRecordGuard implements PatientRecordGuard {

    private final ConsentInstanceRepository consentRepository;
    private final MedicalDocumentRepository documentRepository;
    private final SignedDocumentRepository signedDocumentRepository;
    private final MedicalOpinionRepository opinionRepository;
    private final VisitConfirmationRepository confirmationRepository;

    @Override
    public boolean hasRecords(Long patientNo) {
        return consentRepository.existsByPatientNo(patientNo) || documentRepository.existsByPatientNo(patientNo)
                || signedDocumentRepository.existsByPatientNo(patientNo)
                || opinionRepository.existsByPatientNo(patientNo)
                || confirmationRepository.existsByPatientNo(patientNo);
    }
}
