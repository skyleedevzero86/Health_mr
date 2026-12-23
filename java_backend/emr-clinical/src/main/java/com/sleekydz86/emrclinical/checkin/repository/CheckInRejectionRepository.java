package com.sleekydz86.emrclinical.checkin.repository;

import com.sleekydz86.emrclinical.checkin.entity.CheckInRejectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CheckInRejectionRepository extends JpaRepository<CheckInRejectionEntity, Long> {
    List<CheckInRejectionEntity> findByCheckInId(Long checkInId);
    List<CheckInRejectionEntity> findByCheckInIdIn(java.util.Collection<Long> checkInIds);
}
