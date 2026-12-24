package com.sleekydz86.emrclinical.checkin.dto;

public record DepartmentVisitResponse(String departmentName, long checkIns, long waitingDoctor, long completed,
                                      long reservations) {
}
