package com.sleekydz86.support.examination.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.domain.common.tenant.CancelReason;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.support.equipment.entity.EquipmentEntity;
import com.sleekydz86.support.equipment.repository.EquipmentRepository;
import com.sleekydz86.support.examination.dto.ExaminationRegisterRequest;
import com.sleekydz86.support.examination.dto.ExaminationResponse;
import com.sleekydz86.support.examination.dto.ExaminationUpdateRequest;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.repository.ExaminationRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class ExaminationService {

    private final AuditService auditService;
    private final ExaminationRepository examinationRepository;
    private final EquipmentRepository equipmentRepository;

    public ExaminationService(ExaminationRepository examinationRepository, EquipmentRepository equipmentRepository,
                              AuditService auditService) {
        this.auditService = auditService;
        this.examinationRepository = examinationRepository;
        this.equipmentRepository = equipmentRepository;
    }

    public ExaminationEntity registerExamination(ExaminationRegisterRequest request) {
        TenantContext.requireTenantId();
        EquipmentEntity foundEquipment = null;

        if (request.getEquipmentId() != null) {
            foundEquipment = TenantGuard.requireOwned(equipmentRepository.findByEquipmentId(request.getEquipmentId()).orElse(null), "장비 정보를 찾을 수 없습니다.");
        }

        Long price = request.getExaminationPrice() != null && !request.getExaminationPrice().isBlank()
                ? Long.parseLong(request.getExaminationPrice())
                : 0L;
        
        ExaminationEntity examinationEntity = ExaminationEntity.builder()
                .equipmentEntity(foundEquipment)
                .examinationName(request.getExaminationName())
                .examinationType(request.getExaminationType())
                .examinationConstraints(request.getExaminationConstraints())
                .examinationLocation(request.getExaminationLocation())
                .examinationPrice(price)
                .build();

        examinationEntity.updateResultInfo(request.getExaminationCode(), request.getResultUnit(), request.getReferenceRange());
        return examinationRepository.save(examinationEntity);
    }

    public ExaminationResponse readExamination(Long examinationId) {
        ExaminationEntity examinationEntity = TenantGuard.requireOwned(examinationRepository.findByExaminationId(examinationId).orElse(null), "해당 검사 정보가 없습니다.");
        EquipmentEntity equipment = examinationEntity.getEquipmentEntity();

        return new ExaminationResponse(
                examinationEntity.getExaminationId(),
                equipment != null ? equipment.getEquipmentId() : null,
                equipment != null ? equipment.getEquipmentName() : null,
                examinationEntity.getExaminationName(),
                examinationEntity.getExaminationType(),
                examinationEntity.getExaminationConstraints(),
                examinationEntity.getExaminationLocation(),
                String.valueOf(examinationEntity.getExaminationPrice()),
                examinationEntity.getExaminationCode(),
                examinationEntity.getResultUnit(),
                examinationEntity.getReferenceRange()
        );
    }


    public List<ExaminationResponse> readExaminationByEquipmentId(Long equipmentId) {
        EquipmentEntity foundEquipment = TenantGuard.requireOwned(equipmentRepository.findByEquipmentId(equipmentId).orElse(null), "해당 장비 정보가 없습니다.");

        List<ExaminationEntity> examinationEntities = examinationRepository.findAllByEquipmentEntityAndInttCd(foundEquipment, TenantContext.requireTenantId());

        return examinationEntities.stream()
                .map(examinationEntity -> {
                    EquipmentEntity equipment = examinationEntity.getEquipmentEntity();
                    return new ExaminationResponse(
                            examinationEntity.getExaminationId(),
                            equipment != null ? equipment.getEquipmentId() : null,
                            equipment != null ? equipment.getEquipmentName() : null,
                            examinationEntity.getExaminationName(),
                            examinationEntity.getExaminationType(),
                            examinationEntity.getExaminationConstraints(),
                            examinationEntity.getExaminationLocation(),
                            String.valueOf(examinationEntity.getExaminationPrice()),
                            examinationEntity.getExaminationCode(),
                            examinationEntity.getResultUnit(),
                            examinationEntity.getReferenceRange()
                    );
                })
                .collect(Collectors.toList());
    }


    public List<ExaminationResponse> readAllExamination() {
        List<ExaminationEntity> examinationEntities = examinationRepository.findAllByInttCd(TenantContext.requireTenantId());

        return examinationEntities.stream()
                .map(examinationEntity -> {
                    EquipmentEntity equipment = examinationEntity.getEquipmentEntity();
                    return new ExaminationResponse(
                            examinationEntity.getExaminationId(),
                            equipment != null ? equipment.getEquipmentId() : null,
                            equipment != null ? equipment.getEquipmentName() : null,
                            examinationEntity.getExaminationName(),
                            examinationEntity.getExaminationType(),
                            examinationEntity.getExaminationConstraints(),
                            examinationEntity.getExaminationLocation(),
                            String.valueOf(examinationEntity.getExaminationPrice()),
                            examinationEntity.getExaminationCode(),
                            examinationEntity.getResultUnit(),
                            examinationEntity.getReferenceRange()
                    );
                })
                .collect(Collectors.toList());
    }

    @Transactional
    public ExaminationEntity updateExamination(Long examinationId, ExaminationUpdateRequest request) {
        ExaminationEntity existingEntity = TenantGuard.requireOwned(examinationRepository.findByExaminationId(examinationId).orElse(null), "해당 검사 정보가 없습니다.");

        if (request.getEquipmentId() != null) {
            existingEntity.assignEquipment(TenantGuard.requireOwned(equipmentRepository.findByEquipmentId(request.getEquipmentId()).orElse(null), "갱신하려는 해당 장비 정보가 없습니다."));
        } else if (Boolean.TRUE.equals(request.getClearEquipment())) {
            existingEntity.unassignEquipment();
        }

        existingEntity.updateInfo(request.getExaminationName(), request.getExaminationType(),
                request.getExaminationLocation());
        if (request.getExaminationConstraints() != null) {
            existingEntity.updateConstraints(request.getExaminationConstraints());
        }
        if (request.getExaminationPrice() != null && !request.getExaminationPrice().isBlank()) {
            existingEntity.updatePrice(Long.parseLong(request.getExaminationPrice()));
        }

        existingEntity.updateResultInfo(request.getExaminationCode(), request.getResultUnit(), request.getReferenceRange());
        return examinationRepository.save(existingEntity);
    }

    @Transactional
    public ExaminationResponse deleteExamination(Long actorId, Long examinationId, String reason) {
        String cancelReason = CancelReason.require(reason);
        ExaminationEntity examinationEntity = TenantGuard.requireOwned(examinationRepository.findByExaminationId(examinationId).orElse(null), "해당 검사 정보가 없습니다.");

        EquipmentEntity equipment = examinationEntity.getEquipmentEntity();

        ExaminationResponse deletedExamination = new ExaminationResponse(
                examinationEntity.getExaminationId(),
                equipment != null ? equipment.getEquipmentId() : null,
                equipment != null ? equipment.getEquipmentName() : null,
                examinationEntity.getExaminationName(),
                examinationEntity.getExaminationType(),
                examinationEntity.getExaminationConstraints(),
                examinationEntity.getExaminationLocation(),
                String.valueOf(examinationEntity.getExaminationPrice()),
                examinationEntity.getExaminationCode(),
                examinationEntity.getResultUnit(),
                examinationEntity.getReferenceRange()
        );

        if (examinationRepository.countRecords(examinationId) > 0) {
            throw new BusinessException("검사 기록이나 일정이 있는 검사는 삭제할 수 없습니다.");
        }
        examinationRepository.delete(examinationEntity);
        auditService.logAuditRequired(actorId, "DELETE", "Examination", String.valueOf(examinationId),
                examinationEntity.getExaminationName(), "삭제 사유 " + cancelReason, null, null);

        return deletedExamination;
    }
}

