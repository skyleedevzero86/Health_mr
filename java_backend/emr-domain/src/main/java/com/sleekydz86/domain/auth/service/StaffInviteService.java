package com.sleekydz86.domain.auth.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.core.audit.entity.AuditEntity;
import com.sleekydz86.core.audit.service.AuditHistoryService;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.auth.dto.StaffInviteItem;
import com.sleekydz86.domain.auth.dto.StaffInviteResponse;
import com.sleekydz86.domain.auth.dto.StaffInviteTarget;
import com.sleekydz86.domain.department.service.InstitutionDepartmentService;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class StaffInviteService {

    private static final String PREFIX = "staff_invite:";
    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 12;
    private static final Duration VALID_FOR = Duration.ofDays(3);
    private static final String REFUSED = "초대코드가 맞지 않거나 시간이 지났거나 이미 쓰였습니다. 병원 관리자에게 새 코드를 요청해 주세요.";
    private static final SecureRandom random = new SecureRandom();

    private static final String TARGET = "StaffInvite";
    private static final String ISSUED = "STAFF_INVITE_ISSUED";
    private static final String USED = "REGISTERED_BY_INVITE";
    private static final String CANCELLED = "STAFF_INVITE_CANCELLED";
    private static final Duration LISTED_FOR = Duration.ofDays(30);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RedisTemplate<String, String> redisTemplate;
    private final OperationPermissionGate permissions;
    private final InstitutionRepository institutionRepository;
    private final InstitutionDepartmentService institutionDepartmentService;
    private final UserRepository userRepository;
    private final AuditHistoryService auditHistoryService;
    private final AuditService auditService;

    public record Invite(String id, String institutionCode) {
    }

    @Transactional
    public StaffInviteResponse issue(Long actorId) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        String institutionCode = activeInstitution(TenantContext.requireTenantId()).getInstitutionCode();
        if (institutionDepartmentService.activeDepartments(institutionCode).isEmpty()) {
            throw new BusinessException("우리 병원에서 쓰는 부서를 먼저 정해 주세요.");
        }
        String code = newCode();
        String id = idOf(code);
        record(actorId, ISSUED, id, Map.of("institution", institutionCode));
        redisTemplate.opsForValue().set(PREFIX + id, institutionCode, VALID_FOR);
        return new StaffInviteResponse(code, LocalDateTime.now().plus(VALID_FOR));
    }

    @Transactional(readOnly = true)
    public Invite find(String code) {
        String id = idOf(code);
        String institutionCode = redisTemplate.opsForValue().get(PREFIX + id);
        if (institutionCode == null) {
            throw new BusinessException(REFUSED);
        }
        activeInstitution(institutionCode);
        return new Invite(id, institutionCode);
    }

    @Transactional(readOnly = true)
    public StaffInviteTarget describe(String code) {
        Invite invite = find(code);
        return new StaffInviteTarget(activeInstitution(invite.institutionCode()).getInstitutionName(),
                institutionDepartmentService.activeDepartments(invite.institutionCode()).stream()
                        .map(department -> new StaffInviteTarget.Department(department.getId(), department.getName()))
                        .toList());
    }

    @Transactional
    public void use(Invite invite) {
        if (!take(invite.id())) {
            throw new BusinessException(REFUSED);
        }
    }

    @Transactional
    public void recordUsed(Invite invite, Long userId) {
        record(userId, USED, invite.id(), Map.of("institution", invite.institutionCode()));
    }

    @Transactional
    public void cancel(Long actorId, String inviteId, String reason) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        String institutionCode = TenantContext.requireTenantId();
        List<AuditEntity> events = auditHistoryService.of(TARGET, inviteId);
        if (events.isEmpty() || !institutionCode.equals(value(events.get(0), "institution"))) {
            throw new NotFoundException("초대코드를 찾을 수 없습니다.");
        }
        if (!take(inviteId)) {
            throw new BusinessException("지금 취소할 수 없는 초대코드입니다. 이미 쓰였거나 취소됐거나 시간이 지났거나 가입 처리 중일 수 있으니 잠시 뒤 목록에서 다시 확인해 주세요.");
        }
        record(actorId, CANCELLED, inviteId, Map.of("institution", institutionCode, "reason", reason.trim()));
    }

    @Transactional(readOnly = true)
    public List<StaffInviteItem> list(Long actorId) {
        permissions.require(actorId, OperationPermission.STAFF_MANAGE);
        String institutionCode = TenantContext.requireTenantId();
        Map<String, List<AuditEntity>> invites = auditHistoryService
                .since(TARGET, LocalDateTime.now().minus(LISTED_FOR)).stream()
                .filter(event -> institutionCode.equals(value(event, "institution")))
                .collect(Collectors.groupingBy(AuditEntity::getEntityId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, String> names = userRepository.findAllById(invites.values().stream().flatMap(List::stream)
                        .map(AuditEntity::getUserId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getName));
        List<StaffInviteItem> items = new ArrayList<>();
        invites.forEach((id, events) -> {
            if (ISSUED.equals(events.get(0).getActionType())) {
                items.add(toItem(id, events, names));
            }
        });
        Collections.reverse(items);
        return items;
    }

    private StaffInviteItem toItem(String id, List<AuditEntity> events, Map<Long, String> names) {
        AuditEntity issued = events.get(0);
        AuditEntity closed = events.size() > 1 ? events.get(events.size() - 1) : null;
        LocalDateTime expiresAt = issued.getCreatedAt().plus(VALID_FOR);
        StaffInviteItem.Status status;
        if (closed != null) {
            status = USED.equals(closed.getActionType()) ? StaffInviteItem.Status.USED : StaffInviteItem.Status.CANCELLED;
        } else if (!expiresAt.isAfter(LocalDateTime.now())) {
            status = StaffInviteItem.Status.EXPIRED;
        } else {
            status = Boolean.TRUE.equals(redisTemplate.hasKey(PREFIX + id)) ? StaffInviteItem.Status.ACTIVE : StaffInviteItem.Status.UNAVAILABLE;
        }
        return new StaffInviteItem(id, status, issued.getCreatedAt(), expiresAt, names.get(issued.getUserId()),
                closed == null ? null : closed.getCreatedAt(), closed == null ? null : names.get(closed.getUserId()),
                closed == null ? null : value(closed, "reason"));
    }

    private boolean take(String id) {
        String key = PREFIX + id;
        String stored = redisTemplate.opsForValue().get(key);
        Long left = redisTemplate.getExpire(key, TimeUnit.MILLISECONDS);
        if (stored == null || left == null || left <= 0 || !Boolean.TRUE.equals(redisTemplate.delete(key))) {
            return false;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    giveBack(key, stored, left);
                }
            }
        });
        return true;
    }

    private void giveBack(String key, String stored, long left) {
        try {
            redisTemplate.opsForValue().setIfAbsent(key, stored, Duration.ofMillis(left));
        } catch (DataAccessException e) {
            log.warn("되돌린 처리의 초대코드를 다시 쓸 수 있게 하지 못했습니다. 새 코드를 발급해야 합니다. 원인 종류: {}", e.getClass().getSimpleName());
        }
    }

    private void record(Long actorId, String action, String inviteId, Map<String, Object> after) {
        auditService.logAuditRequired(actorId, action, TARGET, inviteId, null, after, null, null);
    }

    private static String value(AuditEntity event, String field) {
        if (event.getAfterData() == null) {
            return null;
        }
        try {
            return JSON.readTree(event.getAfterData()).path(field).asText(null);
        } catch (JsonProcessingException e) {
            log.warn("초대코드 기록을 읽지 못해 목록에서 뺍니다. 기록 번호: {}, 원인 종류: {}", event.getId(), e.getClass().getSimpleName());
            return null;
        }
    }

    private InstitutionEntity activeInstitution(String institutionCode) {
        return institutionRepository.findActiveByInstitutionCode(institutionCode)
                .orElseThrow(() -> new NotFoundException("존재하지 않거나 비활성화된 기관입니다."));
    }

    private static String newCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
        }
        return code.toString();
    }

    private static String idOf(String code) {
        String plain = code.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(plain.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
