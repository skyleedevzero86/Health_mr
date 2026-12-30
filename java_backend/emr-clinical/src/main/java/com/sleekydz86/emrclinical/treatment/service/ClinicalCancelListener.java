package com.sleekydz86.emrclinical.treatment.service;

public interface ClinicalCancelListener {

    void prescriptionCancelled(Long actorId, Long prescriptionId, String reason);

    void treatmentCancelled(Long actorId, Long treatmentId, String reason);

    void certificateRevoked(Long actorId, Long certificateId, String reason);
}
