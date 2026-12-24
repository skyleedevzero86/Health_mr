package com.sleekydz86.support.recess.service;

import com.sleekydz86.support.attendance.service.DoctorLeaveFinder;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.recess.dto.RecessRequest;
import com.sleekydz86.support.recess.dto.RecessResponse;
import com.sleekydz86.support.recess.entity.RecessEntity;
import com.sleekydz86.support.recess.repository.RecessRepository;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RecessService {

    private final RecessRepository recessRepository;
    private final UserMembershipQuery members;
    private final DoctorLeaveFinder doctorLeaveFinder;

    @Transactional
    public RecessResponse registerRecess(RecessRequest req) {

        validateTimeSlot(req.getRecessStart(), req.getRecessEnd());

        UserEntity user = members.requireMember(req.getUserId());

        if (user.getRole() != req.getRole()) {
            throw new RuntimeException("사용자의 역할이 일치하지 않습니다.");
        }

        LocalDateTime start = adjustToHalfHour(req.getRecessStart());
        LocalDateTime end = adjustToHalfHour(req.getRecessEnd());

        RecessEntity entity = RecessEntity.builder()
                .userEntity(user)
                .recessStart(start)
                .recessEnd(end)
                .recessReason(req.getRecessReason())
                .build();

        doctorLeaveFinder.lock(TenantContext.requireTenantId(), user.getId());
        RecessEntity saved = recessRepository.save(entity);
        return toDto(saved, user);
    }

    @Transactional
    public RecessResponse updateRecess(Long id, RecessRequest req) {

        validateTimeSlot(req.getRecessStart(), req.getRecessEnd());

        RecessEntity existing = TenantGuard.requireOwned(recessRepository.findById(id).orElse(null), "휴진 정보를 찾을 수 없습니다.");

        UserEntity user = existing.getUserEntity();

        if (user.getRole() != req.getRole()) {
            throw new RuntimeException("사용자의 역할이 일치하지 않습니다.");
        }

        LocalDateTime start = adjustToHalfHour(req.getRecessStart());
        LocalDateTime end = adjustToHalfHour(req.getRecessEnd());

        RecessEntity updated = RecessEntity.builder()
                .id(existing.getId())
                .userEntity(user)
                .recessStart(start)
                .recessEnd(end)
                .recessReason(req.getRecessReason() != null ? req.getRecessReason() : existing.getRecessReason())
                .build();
        updated.setInttCd(existing.getInttCd());
        updated.setCreatedDate(existing.getCreatedDate());

        doctorLeaveFinder.lock(existing.getInttCd(), user.getId());
        RecessEntity saved = recessRepository.save(updated);
        return toDto(saved, user);
    }

    @Transactional
    public void deleteRecess(Long id) {
        RecessEntity entity = TenantGuard.requireOwned(recessRepository.findById(id).orElse(null), "휴진 정보를 찾을 수 없습니다.");
        doctorLeaveFinder.lock(entity.getInttCd(), entity.getUserEntity().getId());
        recessRepository.delete(entity);
    }

    @Transactional(readOnly = true)
    public List<RecessResponse> listByRole(RoleType role) {
        return recessRepository.findByUserEntity_RoleAndInttCd(role, TenantContext.requireTenantId()).stream()
                .map(e -> toDto(e, e.getUserEntity()))
                .collect(Collectors.toList());
    }

    private void validateTimeSlot(LocalDateTime start, LocalDateTime end) {
        if (start.getMinute() % 30 != 0 || end.getMinute() % 30 != 0) {
            throw new RuntimeException("시간은 반드시 30분 단위여야 합니다.");
        }
        if (end.isBefore(start) || end.isEqual(start)) {
            throw new RuntimeException("종료 시간은 시작 시간 이후여야 합니다.");
        }
    }

    private LocalDateTime adjustToHalfHour(LocalDateTime time) {
        int minute = time.getMinute();
        int adjustedMinute = (minute < 30) ? 0 : 30;
        return time.withMinute(adjustedMinute).withSecond(0).withNano(0);
    }

    private RecessResponse toDto(RecessEntity entity, UserEntity user) {
        return new RecessResponse(
                entity.getId(),
                user.getId(),
                user.getName(),
                user.getRole().name(),
                entity.getRecessStart(),
                entity.getRecessEnd(),
                entity.getRecessReason(),
                entity.getCreatedDate()
        );
    }
}

