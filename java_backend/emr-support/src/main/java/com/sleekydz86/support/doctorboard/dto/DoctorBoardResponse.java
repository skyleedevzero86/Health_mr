package com.sleekydz86.support.doctorboard.dto;

import com.sleekydz86.emrclinical.checkin.dto.DepartmentVisitResponse;

import java.util.List;

public record DoctorBoardResponse(List<DepartmentVisitResponse> departments, List<Doctor> doctors) {

    public record Doctor(
            Long doctorId,
            String doctorName,
            String departmentName,
            String state,
            int inTreatmentCount,
            List<Patient> waiting,
            List<Patient> resultWaiting
    ) {
    }

    public record Patient(Long treatmentId, String displayName, boolean called) {
    }
}
