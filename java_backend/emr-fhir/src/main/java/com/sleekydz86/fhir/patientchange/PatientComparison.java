package com.sleekydz86.fhir.patientchange;

import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.fhir.hl7v2.Hl7v2AdtService;

record PatientComparison(PatientChangeMatch name, PatientChangeMatch birth, PatientChangeMatch gender) {

    static PatientComparison of(Hl7PatientChangeEntity change, PatientEntity patient) {
        return new PatientComparison(PatientChangeMatch.of(patient.getPatientName(), change.getReceivedName()),
                PatientChangeMatch.of(patient.getPatientBirth(), change.birth()),
                PatientChangeMatch.of(genderOf(patient), change.getReceivedGender()));
    }

    static String genderOf(PatientEntity patient) {
        String gender = Hl7v2AdtService.toHl7Gender(patient.getPatientGender());
        return "U".equals(gender) ? null : gender;
    }

    boolean nothingToTell() {
        return name == PatientChangeMatch.SAME && birth != PatientChangeMatch.DIFFERENT && gender != PatientChangeMatch.DIFFERENT;
    }

    boolean personUnclear() {
        return birth != PatientChangeMatch.SAME && gender != PatientChangeMatch.SAME;
    }

    boolean needsConfirmation() {
        return birth != PatientChangeMatch.SAME || gender != PatientChangeMatch.SAME;
    }
}
