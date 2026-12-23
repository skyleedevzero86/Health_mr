package com.sleekydz86.emrclinical.checkin.repository;

import com.sleekydz86.emrclinical.checkin.entity.CheckInAssignmentHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface CheckInAssignmentHistoryRepository extends JpaRepository<CheckInAssignmentHistoryEntity, Long> {
    List<CheckInAssignmentHistoryEntity> findByCheckInIdInOrderByHistoryIdAsc(Collection<Long> checkInIds);
}
