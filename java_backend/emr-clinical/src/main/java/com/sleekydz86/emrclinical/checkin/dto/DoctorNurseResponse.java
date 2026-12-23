package com.sleekydz86.emrclinical.checkin.dto;

import java.util.List;

public record DoctorNurseResponse(List<Long> nurseIds, List<Nurse> candidates) {
    public record Nurse(Long userId, String name, String departmentName) {
    }
}
