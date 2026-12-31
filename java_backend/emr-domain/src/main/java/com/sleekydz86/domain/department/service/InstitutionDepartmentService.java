package com.sleekydz86.domain.department.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.dto.InstitutionDepartmentResponse;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.entity.InstitutionDepartment;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.department.repository.InstitutionDepartmentRepository;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class InstitutionDepartmentService {

    private final InstitutionDepartmentRepository mappingRepository;
    private final DepartmentRepository departmentRepository;
    private final InstitutionRepository institutionRepository;
    private final OperationPermissionGate permissions;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<InstitutionDepartmentResponse> list(Long actorId) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        Set<Long> active = activeDepartments(TenantContext.requireTenantId()).stream()
                .map(DepartmentEntity::getId).collect(Collectors.toSet());
        return departmentRepository.findAllByOrderByNameAsc().stream()
                .map(department -> new InstitutionDepartmentResponse(department.getId(), department.getName(), active.contains(department.getId())))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void change(Long actorId, Long departmentId, boolean active) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        String institutionCode = TenantContext.requireTenantId();
        InstitutionEntity institution = institutionRepository.findActiveByInstitutionCode(institutionCode)
                .orElseThrow(() -> new NotFoundException("존재하지 않거나 비활성화된 기관입니다."));
        DepartmentEntity department = departmentRepository.findById(departmentId)
                .orElseThrow(() -> new NotFoundException("부서를 찾을 수 없습니다."));
        InstitutionDepartment mapping = mappingRepository.lockForChange(institution.getInstitutionId(), departmentId).orElse(null);
        boolean before = mapping != null && mapping.isActive();
        if (before == active) {
            return;
        }
        if (mapping == null) {
            mappingRepository.save(new InstitutionDepartment(institution, department, active));
        } else {
            mapping.change(active);
        }
        auditService.logAuditRequired(actorId, "UPDATE", "InstitutionDepartment", institutionCode + ":" + departmentId,
                Map.of("active", before), Map.of("active", active), null, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireActive(String institutionCode, Long departmentId, String refusal) {
        InstitutionEntity institution = institutionRepository.findActiveByInstitutionCode(institutionCode)
                .orElseThrow(() -> new NotFoundException("존재하지 않거나 비활성화된 기관입니다."));
        if (mappingRepository.lockForAssignment(institution.getInstitutionId(), departmentId)
                .filter(InstitutionDepartment::isActive).isEmpty()) {
            throw new BusinessException(refusal);
        }
    }

    @Transactional(readOnly = true)
    public List<DepartmentEntity> activeDepartments(String institutionCode) {
        return mappingRepository.findActiveDepartments(institutionCode);
    }
}
