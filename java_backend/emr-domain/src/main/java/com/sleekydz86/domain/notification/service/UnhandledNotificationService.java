package com.sleekydz86.domain.notification.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.notification.dto.UnhandledNotificationResponse;
import com.sleekydz86.domain.notification.entity.UnhandledNotificationEntity;
import com.sleekydz86.domain.notification.repository.UnhandledNotificationRepository;
import com.sleekydz86.domain.notification.type.UnhandledReason;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UnhandledNotificationService {

    private static final int MAX_ROWS = 100;

    private final UnhandledNotificationRepository repository;
    private final InstitutionRepository institutionRepository;
    private final AuditService auditService;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(UnhandledNotice notice, UnhandledReason reason) {
        repository.insertOrReopen(notice.inttCd(), reason.name(), notice.title(), notice.refType(), notice.refId(),
                notice.dedupeKey(), LocalDateTime.now());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void closeByRef(String inttCd, String refType, String refId) {
        repository.closeByRef(inttCd, refType, refId, LocalDateTime.now());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void closeDelivered(UnhandledNotice notice) {
        repository.closeByKey(notice.inttCd(), notice.dedupeKey(), LocalDateTime.now());
    }

    @Transactional(readOnly = true)
    public List<UnhandledNotificationResponse> findOpen() {
        requireAdmin();
        Map<String, String> names = institutionRepository.findAll().stream()
                .collect(Collectors.toMap(InstitutionEntity::getInstitutionCode, InstitutionEntity::getInstitutionName));
        return repository.findOpen(TenantContext.getTenantId(), PageRequest.of(0, MAX_ROWS)).stream()
                .map(entity -> UnhandledNotificationResponse.of(entity, names.getOrDefault(entity.getInttCd(), entity.getInttCd())))
                .toList();
    }

    @Transactional
    public void resolve(Long actorId, Long id) {
        requireAdmin();
        String institution = repository.findById(id).map(UnhandledNotificationEntity::getInttCd).orElse("");
        if (repository.resolve(id, TenantContext.getTenantId(), actorId, LocalDateTime.now()) == 0) {
            throw new NotFoundException("처리할 알림을 찾을 수 없습니다.");
        }
        auditService.logAuditRequired(actorId, "RESOLVE", "UnhandledNotification", String.valueOf(id),
                Map.of("resolved", false), Map.of("resolved", true, "institution", institution), null, null);
    }

    private static void requireAdmin() {
        if (!TenantContext.isAdmin()) {
            throw new ForbiddenException("시스템 관리자만 처리할 수 있습니다.");
        }
    }
}
