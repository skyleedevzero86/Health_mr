package com.sleekydz86.emrclinical.treatment.statistics.visit;

public record DoctorVisits(Long doctorId, String name, long received, long completed, long treatmentSeconds, Long waitMinutes) {
}
