package com.sleekydz86.emrclinical.checkin.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record DoctorNurseRequest(@NotNull @Size(max = 20) List<@NotNull Long> nurseIds) {
}
