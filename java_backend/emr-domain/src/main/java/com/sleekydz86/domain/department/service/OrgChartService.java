package com.sleekydz86.domain.department.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.dto.OrgChartResponse;
import com.sleekydz86.domain.department.dto.OrgChartResponse.DepartmentNode;
import com.sleekydz86.domain.department.dto.OrgChartResponse.Member;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrgChartService {

    private final DepartmentRepository departmentRepository;
    private final UserRepository userRepository;

    public OrgChartResponse getOrgChart() {
        String institution = TenantContext.requireTenantId();
        Map<Long, List<Member>> membersByDepartment = new LinkedHashMap<>();
        for (UserEntity user : userRepository.findActiveWithDepartmentByInstitution(institution)) {
            membersByDepartment
                    .computeIfAbsent(user.getDepartment().getId(), key -> new ArrayList<>())
                    .add(new Member(user.getId(), user.getName(), user.getRole().name()));
        }
        List<DepartmentNode> nodes = new ArrayList<>();
        for (DepartmentEntity department : departmentRepository.findAllByOrderByNameAsc()) {
            List<Member> members = membersByDepartment.getOrDefault(department.getId(), List.of());
            nodes.add(new DepartmentNode(department.getId(), department.getCode(), department.getName(),
                    department.getEngName(), department.getType(), null, members.size(), members));
        }
        return new OrgChartResponse(institution, nodes);
    }
}
