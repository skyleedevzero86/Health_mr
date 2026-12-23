package com.sleekydz86.emrclinical.checkin.dto;

import java.util.List;

public record ReassignAccessResponse(
        Long userId,
        String name,
        String loginId,
        String accountStatus,
        List<Membership> institutions) {

    public record Membership(String institutionCode, String institutionName, boolean reassignAllowed) {
    }
}
