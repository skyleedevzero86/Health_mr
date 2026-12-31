package com.sleekydz86.domain.institution.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.audit.service.ChangedFields;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.dto.InstitutionCreateRequest;
import com.sleekydz86.domain.institution.dto.InstitutionResponse;
import com.sleekydz86.domain.institution.dto.InstitutionUpdateRequest;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.HashMap;
import java.util.Map;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InstitutionService {

    private final InstitutionRepository institutionRepository;
    private final UserInstitutionRepository userInstitutionRepository;
    private final TokenBlacklistService tokenBlacklistService;
    private final AuditService auditService;
    private final com.sleekydz86.domain.department.repository.InstitutionDepartmentRepository institutionDepartmentRepository;

    @Transactional
    public InstitutionResponse create(Long actorId, InstitutionCreateRequest request) {
        InstitutionResponse created = create(request);
        recordChange(actorId, "CREATE", created.getInstitutionId(), null);
        return created;
    }

    @Transactional
    public InstitutionResponse create(InstitutionCreateRequest request) {

        if (institutionRepository.existsByInstitutionCode(request.getInstitutionCode())) {
            throw new DuplicateException("이미 사용 중인 기관 코드입니다.");
        }

        InstitutionEntity institution = InstitutionEntity.builder()
                .institutionCode(request.getInstitutionCode())
                .institutionName(request.getInstitutionName())
                .institutionEngName(request.getInstitutionEngName())
                .institutionAddress(request.getInstitutionAddress())
                .institutionTel(request.getInstitutionTel())
                .institutionEmail(request.getInstitutionEmail())
                .directorName(request.getDirectorName())
                .isActive(true)
                .build();

        InstitutionEntity saved = institutionRepository.save(institution);
        return InstitutionResponse.from(saved);
    }

    public InstitutionResponse findByCode(String institutionCode) {
        InstitutionEntity institution = institutionRepository.findActiveByInstitutionCode(institutionCode)
                .orElseThrow(() -> new NotFoundException("기관을 찾을 수 없습니다."));


        if (!TenantContext.isAdmin() && !TenantContext.belongsToTenant(institutionCode)) {
            throw new NotFoundException("기관을 찾을 수 없습니다.");
        }

        return InstitutionResponse.from(institution);
    }

    public InstitutionResponse findById(Long institutionId) {
        InstitutionEntity institution = institutionRepository.findById(institutionId)
                .orElseThrow(() -> new NotFoundException("기관을 찾을 수 없습니다."));

        if (!TenantContext.isAdmin() && !TenantContext.belongsToTenant(institution.getInstitutionCode())) {
            throw new NotFoundException("기관을 찾을 수 없습니다.");
        }

        return InstitutionResponse.from(institution);
    }

    public List<InstitutionResponse> findAll() {
        List<InstitutionEntity> institutions;

        if (TenantContext.isAdmin()) {

            institutions = institutionRepository.findAll();
        } else {

            List<String> tenantIds = TenantContext.getTenantIds();
            if (tenantIds == null || tenantIds.isEmpty()) {
                return List.of();
            }
            institutions = institutionRepository.findAll().stream()
                    .filter(institution -> tenantIds.contains(institution.getInstitutionCode()))
                    .toList();
        }

        return institutions.stream()
                .map(InstitutionResponse::from)
                .toList();
    }

    public List<InstitutionResponse> findAllActive() {
        List<InstitutionEntity> institutions;

        if (TenantContext.isAdmin()) {

            institutions = institutionRepository.findAll().stream()
                    .filter(InstitutionEntity::isActive)
                    .toList();
        } else {

            List<String> tenantIds = TenantContext.getTenantIds();
            if (tenantIds == null || tenantIds.isEmpty()) {
                return List.of();
            }
            institutions = institutionRepository.findAll().stream()
                    .filter(InstitutionEntity::isActive)
                    .filter(institution -> tenantIds.contains(institution.getInstitutionCode()))
                    .toList();
        }

        return institutions.stream()
                .map(InstitutionResponse::from)
                .toList();
    }

    @Transactional
    public InstitutionResponse update(Long actorId, Long institutionId, InstitutionUpdateRequest request) {
        InstitutionEntity institution = institutionRepository.findById(institutionId)
                .orElseThrow(() -> new NotFoundException("기관을 찾을 수 없습니다."));

        Map<String, Object> before = fields(institution);
        institution.update(
                request.getInstitutionName(),
                request.getInstitutionEngName(),
                request.getInstitutionAddress(),
                request.getInstitutionTel(),
                request.getInstitutionEmail(),
                request.getDirectorName()
        );

        InstitutionEntity saved = institutionRepository.save(institution);
        recordChange(actorId, "UPDATE", institutionId, ChangedFields.between(before, fields(saved)));
        return InstitutionResponse.from(saved);
    }

    @Transactional
    public InstitutionResponse activate(Long actorId, Long institutionId) {
        InstitutionEntity institution = institutionRepository.findById(institutionId)
                .orElseThrow(() -> new NotFoundException("기관을 찾을 수 없습니다."));

        institution.activate();
        recordStatus(actorId, institution, "사용 중지", "사용");
        InstitutionEntity saved = institutionRepository.save(institution);
        return InstitutionResponse.from(saved);
    }

    @Transactional
    public InstitutionResponse deactivate(Long actorId, Long institutionId) {
        InstitutionEntity institution = institutionRepository.findById(institutionId)
                .orElseThrow(() -> new NotFoundException("기관을 찾을 수 없습니다."));

        institution.deactivate();
        recordStatus(actorId, institution, "사용", "사용 중지");
        revokeStaffSessions(institution.getInstitutionCode());
        InstitutionEntity saved = institutionRepository.save(institution);
        return InstitutionResponse.from(saved);
    }

    @Transactional
    public void delete(Long actorId, Long institutionId) {
        InstitutionEntity institution = institutionRepository.findById(institutionId)
                .orElseThrow(() -> new NotFoundException("기관을 찾을 수 없습니다."));

        institutionDepartmentRepository.deleteByInstitution(institutionId);
        institutionRepository.delete(institution);
        recordChange(actorId, "DELETE", institutionId, null);
    }

    private void recordChange(Long actorId, String action, Long institutionId, Object detail) {
        auditService.logAuditRequired(actorId, action, "Institution", String.valueOf(institutionId), null, detail, null, null);
    }

    private static Map<String, Object> fields(InstitutionEntity institution) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("병원 이름", institution.getInstitutionName());
        fields.put("영문 이름", institution.getInstitutionEngName());
        fields.put("주소", institution.getInstitutionAddress());
        fields.put("전화", institution.getInstitutionTel());
        fields.put("이메일", institution.getInstitutionEmail());
        fields.put("원장", institution.getDirectorName());
        return fields;
    }


    private void recordStatus(Long actorId, InstitutionEntity institution, String before, String after) {
        auditService.logAuditRequired(actorId, "UPDATE", "InstitutionStatus",
                String.valueOf(institution.getInstitutionId()), before, after, null, null);
    }

    private void revokeStaffSessions(String institutionCode) {
        tokenBlacklistService.revokeUserTokens(userInstitutionRepository.findStaffIdsByInstitutionCode(institutionCode));
    }

    public boolean existsByCode(String institutionCode) {
        return institutionRepository.existsByInstitutionCode(institutionCode);
    }

    public List<String> findActiveCodesOf(Long userId) {
        return userInstitutionRepository.findActiveInstitutionCodesByUserId(userId);
    }

    public boolean existsActiveByCode(String institutionCode) {
        return institutionRepository.findActiveByInstitutionCode(institutionCode).isPresent();
    }

    public String findNameByCode(String institutionCode) {
        return institutionCode == null ? null : institutionRepository.findByInstitutionCode(institutionCode)
                .map(InstitutionEntity::getInstitutionName).orElse(null);
    }

    public InstitutionEntity getInstitutionEntityByCode(String institutionCode) {
        return institutionRepository.findByInstitutionCode(institutionCode)
                .orElseThrow(() -> new NotFoundException("기관을 찾을 수 없습니다."));
    }
}

