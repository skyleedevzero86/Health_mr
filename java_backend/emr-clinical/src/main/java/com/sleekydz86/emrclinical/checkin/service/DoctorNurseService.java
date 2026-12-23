package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.dto.DoctorNurseResponse;
import com.sleekydz86.emrclinical.checkin.entity.DoctorNurseEntity;
import com.sleekydz86.emrclinical.checkin.repository.DoctorNurseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DoctorNurseService {

    private final DoctorNurseRepository repository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public DoctorNurseResponse find(Long doctorId) {
        String institution = TenantContext.requireTenantId();
        List<DoctorNurseResponse.Nurse> candidates = nurses(institution, doctorId).stream()
                .map(user -> new DoctorNurseResponse.Nurse(user.getId(), user.getName(),
                        user.getDepartment() != null ? user.getDepartment().getName() : null))
                .toList();
        List<Long> active = selected(institution, doctorId).stream()
                .filter(id -> candidates.stream().anyMatch(nurse -> nurse.userId().equals(id)))
                .toList();
        return new DoctorNurseResponse(active, candidates);
    }

    @Transactional
    public void replace(Long doctorId, List<Long> nurseIds) {
        String institution = TenantContext.requireTenantId();
        Set<Long> allowed = nurses(institution, doctorId).stream().map(UserEntity::getId).collect(Collectors.toSet());
        List<Long> requested = nurseIds.stream().distinct().toList();
        if (!allowed.containsAll(requested)) {
            throw new BusinessException("같은 기관과 진료과에서 근무하는 간호사만 지정할 수 있습니다.");
        }
        List<Long> before = selected(institution, doctorId);
        repository.deleteForDoctor(institution, doctorId);
        repository.saveAll(requested.stream().map(id -> new DoctorNurseEntity(institution, doctorId, id)).toList());
        auditService.logAuditRequired(doctorId, "UPDATE", "DoctorNurse", String.valueOf(doctorId),
                Map.of("nurseIds", before), Map.of("nurseIds", requested), null, null);
    }

    private List<UserEntity> nurses(String institution, Long doctorId) {
        List<UserEntity> users = userRepository.findActiveByInstitution(institution);
        Long departmentId = users.stream()
                .filter(user -> Objects.equals(user.getId(), doctorId) && user.getDepartment() != null)
                .map(user -> user.getDepartment().getId())
                .findFirst()
                .orElse(null);
        return users.stream()
                .filter(user -> user.getRole() == RoleType.NURSE)
                .filter(user -> departmentId != null && user.getDepartment() != null
                        && departmentId.equals(user.getDepartment().getId()))
                .toList();
    }

    private List<Long> selected(String institution, Long doctorId) {
        return repository.findByInttCdAndDoctorId(institution, doctorId).stream()
                .map(DoctorNurseEntity::getNurseId)
                .toList();
    }
}
