package com.sleekydz86.support.attendance.repository;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.attendance.entity.LeaveEntity;
import com.sleekydz86.support.attendance.type.LeaveType;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface LeaveRepository extends BaseRepository<LeaveEntity, Long> {

    Optional<LeaveEntity> findByLeaveId(Long leaveId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<LeaveEntity> findWithLockByLeaveId(Long leaveId);

    List<LeaveEntity> findByUserEntity_Id(Long userId);

    List<LeaveEntity> findByUserEntity_IdAndStartDateBetween(
            Long userId, LocalDate start, LocalDate end);

    List<LeaveEntity> findByLeaveType(LeaveType leaveType);

    List<LeaveEntity> findByStatus(String status);

    List<LeaveEntity> findByInttCd(String inttCd);

    List<LeaveEntity> findByInttCdAndStartDateBetween(String inttCd, LocalDate start, LocalDate end);

    @Query("SELECT l FROM Leave l WHERE l.inttCd = :inttCd AND l.status = 'APPROVED' "
            + "AND l.userEntity.role = com.sleekydz86.domain.user.type.RoleType.DOCTOR "
            + "AND l.startDate <= :to AND l.endDate >= :from")
    List<LeaveEntity> findApprovedOfDoctors(@Param("inttCd") String inttCd, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT l FROM Leave l WHERE l.inttCd = :inttCd AND l.userEntity.id = :userId AND l.status = 'APPROVED' "
            + "AND l.startDate <= :to AND l.endDate >= :from")
    List<LeaveEntity> findApprovedForShare(@Param("inttCd") String inttCd, @Param("userId") Long userId,
                                           @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT l.userEntity.id FROM Leave l WHERE l.leaveId = :leaveId AND l.inttCd = :inttCd")
    Optional<Long> findOwnerId(@Param("leaveId") Long leaveId, @Param("inttCd") String inttCd);
}
