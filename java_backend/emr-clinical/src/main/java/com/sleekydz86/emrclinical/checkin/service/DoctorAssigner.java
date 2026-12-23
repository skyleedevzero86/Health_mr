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

    public Long resolve(Long requestedUserId, Long departmentId, Long actorId) {
        if (requestedUserId != null) {
            return requestedUserId;
        }
        String institution = TenantContext.getTenantId();
        AvailableDoctorSource source = sources.getIfAvailable();
        if (source == null || institution == null || departmentId == null) {
            return actorId;
        }
        List<Long> candidates = source.availableDoctorIds(institution, departmentId);
        if (candidates.isEmpty()) {
            log.info("업무 대기 중인 의사가 없어 접수한 직원을 담당자로 둡니다 진료과={}", departmentId);
            return actorId;
        }
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }
}
