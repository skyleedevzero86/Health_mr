package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.core.tenant.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Component
public class DoctorAssigner {

    private final ObjectProvider<AvailableDoctorSource> sources;

    public DoctorAssigner(ObjectProvider<AvailableDoctorSource> sources) {
        this.sources = sources;
    }

    public List<Long> candidates(String institution, Long departmentId, Set<Long> excluded) {
        AvailableDoctorSource source = sources.getIfAvailable();
        if (source == null || institution == null || departmentId == null) {
            return List.of();
        }
        return source.availableDoctorIds(institution, departmentId).stream()
                .filter(id -> !excluded.contains(id))
                .toList();
    }

    public boolean isOnDuty(String institution, Long userId) {
        AvailableDoctorSource source = sources.getIfAvailable();
        return source != null && source.isOnDuty(institution, userId);
    }

    public Long resolve(Long requestedUserId, Long departmentId) {
        if (requestedUserId != null) {
            return requestedUserId;
        }
        List<Long> candidates = candidates(TenantContext.getTenantId(), departmentId, Set.of());
        if (candidates.isEmpty()) {
            log.info("배정할 수 있는 의사가 없어 담당의 없이 배정 대기로 둡니다 진료과={}", departmentId);
            return null;
        }
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }
}
