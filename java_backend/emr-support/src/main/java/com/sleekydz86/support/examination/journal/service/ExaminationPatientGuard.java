package com.sleekydz86.support.examination.journal.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;

final class ExaminationPatientGuard {

    private static final String DIFFERENT_PATIENT_MESSAGE = "검사 환자는 진료 환자와 같아야 합니다.";

    private ExaminationPatientGuard() {
    }

    static void requireSamePatient(TreatmentRepository treatmentRepository, TreatmentEntity treatment, PatientEntity patient) {
        if (!treatmentRepository.existsByIdAndInttCdAndPatientNo(treatment.getTreatmentId(), treatment.getInttCd(),
                patient.getPatientNoValue())) {
            throw new BusinessException(DIFFERENT_PATIENT_MESSAGE);
        }
    }
}
