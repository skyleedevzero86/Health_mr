package com.sleekydz86.domain.auth.dto;

import java.util.List;

public record StaffInviteTarget(String institutionName, List<Department> departments) {

    public record Department(Long id, String name) {
    }
}
