package com.sleekydz86.domain.department.dto;

import com.sleekydz86.domain.department.type.DepartmentType;

import java.util.List;

public record OrgChartResponse(String institutionCode, List<DepartmentNode> departments) {

    public record DepartmentNode(
            Long id,
            String code,
            String name,
            String engName,
            DepartmentType type,
            Long parentId,
            int memberCount,
            List<Member> members
    ) {
    }

    public record Member(Long userId, String name, String role) {
    }
}
