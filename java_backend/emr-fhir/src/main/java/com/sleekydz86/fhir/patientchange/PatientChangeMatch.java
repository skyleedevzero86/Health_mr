package com.sleekydz86.fhir.patientchange;

public enum PatientChangeMatch {
    SAME, DIFFERENT, MISSING;

    static PatientChangeMatch of(Object ours, Object received) {
        if (ours == null || received == null) {
            return MISSING;
        }
        return ours.equals(received) ? SAME : DIFFERENT;
    }
}
