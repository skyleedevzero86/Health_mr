package com.sleekydz86.core.audit.service;


import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sleekydz86.core.audit.entity.AuditEntity;
import com.sleekydz86.core.audit.repository.AuditRepository;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private static final Set<String> BLOCKED_KEYS = Set.of(
            "patientname", "patientrrn", "patienttel", "patientemail", "patientpassport",
            "rrn", "tel", "phone", "email", "passport", "username", "name",
            "contractmanager", "contractmanagertel", "contractmanageremail", "contracttelephone",
            "symptoms", "patienthistory"
    );
    public static final int MAX_REASON_LENGTH = 200;
    private static final int MAX_USER_AGENT_LENGTH = 500;
    private final AuditRepository auditRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate separately;
    private final Counter lost;

    public AuditService(AuditRepository auditRepository, ObjectMapper objectMapper,
                        PlatformTransactionManager transactionManager, ObjectProvider<MeterRegistry> registryProvider) {
        this.auditRepository = auditRepository;
        this.objectMapper = objectMapper;
        this.separately = new TransactionTemplate(transactionManager);
        this.separately.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.lost = Counter.builder("emr.audit.write.failures").description("저장하지 못한 감사 기록 수")
                .register(registryProvider.getIfAvailable(SimpleMeterRegistry::new));
    }

    public void logAudit(Long userId, String actionType, String entityType, String entityId,
                         Object beforeData, Object afterData, String ipAddress, String userAgent) {
        logAudit(userId, actionType, entityType, entityId, beforeData, afterData, ipAddress, userAgent, "SUCCESS");
    }

    public void logAudit(Long userId, String actionType, String entityType, String entityId,
                         Object beforeData, Object afterData, String ipAddress, String userAgent, String outcome) {
        AuditEntity auditEntity;
        try {
            auditEntity = AuditEntity.builder()
                    .userId(userId)
                    .actionType(actionType)
                    .entityType(entityType)
                    .entityId(entityId)
                    .beforeData(toJson(beforeData))
                    .afterData(toJson(afterData))
                    .ipAddress(ipAddress)
                    .userAgent(shorten(userAgent))
                    .outcome(outcome)
                    .createdAt(LocalDateTime.now())
                    .build();
        } catch (IllegalArgumentException e) {
            reportLoss(userId, actionType, entityType, entityId, outcome, e);
            return;
        }
        try {
            separately.executeWithoutResult(status -> auditRepository.save(auditEntity));
            log.debug("감사 로그 기록 성공: {} - {} - {} - {}", actionType, entityType, entityId, outcome);
        } catch (TransactionException e) {
            reportLoss(userId, actionType, entityType, entityId, outcome, e);
            throw e;
        } catch (RuntimeException e) {
            reportLoss(userId, actionType, entityType, entityId, outcome, e);
            throw new UnexpectedRollbackException("감사 기록을 저장하지 못했습니다.", e);
        }
    }

    private void reportLoss(Long userId, String actionType, String entityType, String entityId, String outcome, RuntimeException cause) {
        lost.increment();
        log.error("감사 기록 유실. 직원 번호={} 동작={} 대상={} 대상 번호={} 결과={} 까닭={}", userId, actionType, entityType, entityId,
                outcome, cause.getClass().getSimpleName());
    }

    private static String shorten(String userAgent) {
        return userAgent != null && userAgent.length() > MAX_USER_AGENT_LENGTH ? userAgent.substring(0, MAX_USER_AGENT_LENGTH) : userAgent;
    }


    @Transactional(propagation = Propagation.MANDATORY)
    public void logAuditRequired(Long userId, String actionType, String entityType, String entityId,
                                 Object beforeData, Object afterData, String ipAddress, String userAgent) {
        auditRepository.saveAndFlush(AuditEntity.builder()
                .userId(userId)
                .actionType(actionType)
                .entityType(entityType)
                .entityId(entityId)
                .beforeData(toJson(beforeData))
                .afterData(toJson(afterData))
                .ipAddress(ipAddress)
                .userAgent(userAgent)
                .outcome("SUCCESS")
                .createdAt(LocalDateTime.now())
                .build());
    }

    private String toJson(Object obj) {
        if (obj == null) {
            return null;
        }
        try {
            JsonNode node = objectMapper.valueToTree(obj);
            return objectMapper.writeValueAsString(stripPersonalData(node));
        } catch (Exception e) {
            countLostContent(obj, e);
            return null;
        }
    }

    public void countLostContent(Object content, Exception cause) {
        lost.increment();
        log.error("감사 기록 유실. 내용을 글자로 바꾸지 못해 내용 없이 저장합니다. 자료={} 까닭={}", content.getClass().getName(),
                cause.getClass().getSimpleName());
    }

    private JsonNode stripPersonalData(JsonNode node) {
        if (node == null || node.isNull()) {
            return node;
        }
        if (node.isObject()) {
            ObjectNode objectNode = (ObjectNode) node;
            Iterator<String> fieldNames = objectNode.fieldNames();
            java.util.List<String> removed = new java.util.ArrayList<>();
            while (fieldNames.hasNext()) {
                String fieldName = fieldNames.next();
                if (BLOCKED_KEYS.contains(fieldName.toLowerCase(Locale.ROOT))) {
                    removed.add(fieldName);
                } else {
                    objectNode.set(fieldName, stripPersonalData(objectNode.get(fieldName)));
                }
            }
            removed.forEach(objectNode::remove);
            return objectNode;
        }
        if (node.isArray()) {
            ArrayNode arrayNode = (ArrayNode) node;
            for (int i = 0; i < arrayNode.size(); i++) {
                arrayNode.set(i, stripPersonalData(arrayNode.get(i)));
            }
            return arrayNode;
        }
        return node;
    }

    @Transactional
    public void logRead(Long userId, String entityType, String entityId, String reason) {
        if (reason != null && reason.length() > MAX_REASON_LENGTH) {
            throw new ValidationException("조회 사유는 " + MAX_REASON_LENGTH + "자 이하여야 합니다.");
        }
        String ipAddress = null;
        String userAgent = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            ipAddress = attributes.getRequest().getRemoteAddr();
            userAgent = attributes.getRequest().getHeader("User-Agent");
        }
        auditRepository.save(AuditEntity.builder()
                .userId(userId)
                .actionType("READ")
                .entityType(entityType)
                .entityId(entityId)
                .ipAddress(ipAddress)
                .userAgent(shorten(userAgent))
                .outcome("SUCCESS")
                .reason(reason == null || reason.isBlank() ? null : reason)
                .createdAt(LocalDateTime.now())
                .build());
    }

    public void logSimpleAudit(Long userId, String actionType, String entityType, String entityId,
                               String ipAddress, String userAgent) {
        logAudit(userId, actionType, entityType, entityId, null, null, ipAddress, userAgent);
    }
}
