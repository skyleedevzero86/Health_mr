package com.sleekydz86.core.audit.service;

import com.sleekydz86.core.audit.entity.AuditEntity;
import com.sleekydz86.core.audit.repository.AuditRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditHistoryService {

    private final AuditRepository auditRepository;

    public Optional<AuditEntity> last(String entityType, String entityId) {
        return auditRepository.findFirstByEntityTypeAndEntityIdOrderByIdDesc(entityType, entityId);
    }

    public List<AuditEntity> of(String entityType, String entityId) {
        return auditRepository.findByEntityTypeAndEntityIdOrderByIdAsc(entityType, entityId);
    }

    public List<AuditEntity> since(String entityType, LocalDateTime after) {
        return auditRepository.findByEntityTypeAndCreatedAtAfterOrderByIdAsc(entityType, after);
    }
}
