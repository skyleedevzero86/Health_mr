package com.sleekydz86.support.schedule.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.support.schedule.dto.ScheduleRequest;
import com.sleekydz86.support.schedule.dto.ScheduleResponse;
import com.sleekydz86.support.schedule.entity.WorkScheduleEntity;
import com.sleekydz86.support.schedule.repository.WorkScheduleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional
public class MyScheduleService {

    private static final int MAX_RANGE_DAYS = 62;
    private static final int MAX_LENGTH_DAYS = 366;
    private static final String ENTITY = "WorkSchedule";

    private final WorkScheduleRepository repository;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<ScheduleResponse> findMine(Long userId, LocalDate from, LocalDate to) {
        String institution = TenantContext.requireTenantId();
        if (to.isBefore(from) || from.plusDays(MAX_RANGE_DAYS).isBefore(to)) {
            throw new BusinessException("조회 기간은 62일 안에서 골라 주세요.");
        }
        return repository.findMine(institution, userId, from.atStartOfDay(), to.plusDays(1).atStartOfDay()).stream()
                .map(ScheduleResponse::from)
                .toList();
    }

    public ScheduleResponse create(Long userId, ScheduleRequest request) {
        WorkScheduleEntity schedule = new WorkScheduleEntity(TenantContext.requireTenantId(), userId);
        apply(schedule, request);
        repository.saveAndFlush(schedule);
        auditService.logAuditRequired(userId, "CREATE", ENTITY, schedule.getScheduleId().toString(), null, snapshot(schedule), null, null);
        return ScheduleResponse.from(schedule);
    }

    public ScheduleResponse update(Long userId, Long scheduleId, ScheduleRequest request) {
        WorkScheduleEntity schedule = findActive(userId, scheduleId);
        Map<String, Object> before = snapshot(schedule);
        apply(schedule, request);
        auditService.logAuditRequired(userId, "UPDATE", ENTITY, scheduleId.toString(), before, snapshot(schedule), null, null);
        return ScheduleResponse.from(schedule);
    }

    public void cancel(Long userId, Long scheduleId) {
        WorkScheduleEntity schedule = findActive(userId, scheduleId);
        schedule.cancel(LocalDateTime.now());
        auditService.logAuditRequired(userId, "CANCEL", ENTITY, scheduleId.toString(), snapshot(schedule), null, null, null);
    }

    private WorkScheduleEntity findActive(Long userId, Long scheduleId) {
        WorkScheduleEntity schedule = repository.findMineForUpdate(scheduleId, TenantContext.requireTenantId(), userId)
                .orElseThrow(() -> new NotFoundException("일정을 찾을 수 없습니다."));
        if (schedule.isCancelled()) {
            throw new BusinessException("이미 취소한 일정입니다.");
        }
        return schedule;
    }

    private static void apply(WorkScheduleEntity schedule, ScheduleRequest request) {
        if (request.type() == null) {
            throw new BusinessException("일정 구분을 골라 주세요.");
        }
        if (request.startAt() == null || request.endAt() == null) {
            throw new BusinessException("시작과 종료 시각을 입력해 주세요.");
        }
        if (!request.endAt().isAfter(request.startAt())) {
            throw new BusinessException("종료 시각은 시작 시각보다 뒤여야 합니다.");
        }
        if (request.startAt().plusDays(MAX_LENGTH_DAYS).isBefore(request.endAt())) {
            throw new BusinessException("일정은 1년을 넘을 수 없습니다.");
        }
        String title = text(request.title(), 100, "제목");
        if (title == null) {
            throw new BusinessException("제목을 입력해 주세요.");
        }
        schedule.change(request.type(), title, text(request.place(), 100, "장소"), text(request.memo(), 500, "메모"),
                request.startAt(), request.endAt());
    }

    private static String text(String value, int max, String label) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new BusinessException(label + " 글자 수는 " + max + "자까지입니다.");
        }
        return trimmed;
    }

    private static Map<String, Object> snapshot(WorkScheduleEntity schedule) {
        return Map.of("institution", schedule.getInttCd(), "scheduleType", schedule.getType().name(),
                "startAt", schedule.getStartAt().toString(), "endAt", schedule.getEndAt().toString());
    }
}
