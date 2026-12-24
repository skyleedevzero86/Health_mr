package com.sleekydz86.support.schedule.repository;

import com.sleekydz86.support.schedule.entity.WorkScheduleEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface WorkScheduleRepository extends JpaRepository<WorkScheduleEntity, Long> {

    @Query("SELECT s FROM WorkSchedule s WHERE s.inttCd = :inttCd AND s.userId = :userId AND s.cancelledAt IS NULL "
            + "AND s.startAt < :end AND s.endAt > :start ORDER BY s.startAt, s.scheduleId")
    List<WorkScheduleEntity> findMine(@Param("inttCd") String inttCd, @Param("userId") Long userId,
                                      @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM WorkSchedule s WHERE s.scheduleId = :id AND s.inttCd = :inttCd AND s.userId = :userId")
    Optional<WorkScheduleEntity> findMineForUpdate(@Param("id") Long id, @Param("inttCd") String inttCd,
                                                   @Param("userId") Long userId);
}
