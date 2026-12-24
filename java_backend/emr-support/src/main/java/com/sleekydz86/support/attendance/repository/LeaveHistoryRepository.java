package com.sleekydz86.support.attendance.repository;

import com.sleekydz86.support.attendance.entity.LeaveHistoryEntity;
import org.springframework.data.repository.Repository;

import java.util.List;

public interface LeaveHistoryRepository extends Repository<LeaveHistoryEntity, Long> {

    LeaveHistoryEntity save(LeaveHistoryEntity history);

    List<LeaveHistoryEntity> findByLeaveIdAndInttCdOrderByHistoryIdAsc(Long leaveId, String inttCd);
}
