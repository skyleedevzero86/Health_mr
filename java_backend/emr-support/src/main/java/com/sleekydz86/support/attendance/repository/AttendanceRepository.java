package com.sleekydz86.support.attendance.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.attendance.entity.AttendanceEntity;
import com.sleekydz86.support.attendance.type.AttendanceType;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface AttendanceRepository extends BaseRepository<AttendanceEntity, Long> {

    Optional<AttendanceEntity> findByAttendanceId(Long attendanceId);

    @org.springframework.data.jpa.repository.Query("SELECT a.userEntity.id FROM Attendance a WHERE a.attendanceId = :attendanceId")
    Optional<Long> findOwnerId(@org.springframework.data.repository.query.Param("attendanceId") Long attendanceId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT a FROM Attendance a WHERE a.attendanceId = :attendanceId")
    Optional<AttendanceEntity> findWithLockByAttendanceId(
            @org.springframework.data.repository.query.Param("attendanceId") Long attendanceId);

    @org.springframework.data.jpa.repository.Query("SELECT a FROM Attendance a JOIN ("
            + "SELECT b.userEntity.id AS userId, MAX(b.attendanceTime.value) AS latest FROM Attendance b "
            + "WHERE b.inttCd = :inttCd AND (:type IS NULL OR b.attendanceType = :type) GROUP BY b.userEntity.id) m "
            + "ON m.userId = a.userEntity.id AND m.latest = a.attendanceTime.value "
            + "WHERE a.inttCd = :inttCd AND (:type IS NULL OR a.attendanceType = :type) ORDER BY a.attendanceId")
    List<AttendanceEntity> findLatestByInstitution(
            @org.springframework.data.repository.query.Param("inttCd") String inttCd,
            @org.springframework.data.repository.query.Param("type") AttendanceType type);

    @org.springframework.data.jpa.repository.Query(value = "SELECT a FROM Attendance a JOIN FETCH a.userEntity u LEFT JOIN FETCH u.department "
            + "WHERE a.inttCd = :inttCd AND a.attendanceTime.value >= :start AND a.attendanceTime.value < :end "
            + "AND (:userId IS NULL OR u.id = :userId) AND (:type IS NULL OR a.attendanceType = :type) "
            + "ORDER BY a.attendanceTime.value DESC, a.attendanceId DESC",
            countQuery = "SELECT COUNT(a) FROM Attendance a WHERE a.inttCd = :inttCd "
                    + "AND a.attendanceTime.value >= :start AND a.attendanceTime.value < :end "
                    + "AND (:userId IS NULL OR a.userEntity.id = :userId) AND (:type IS NULL OR a.attendanceType = :type)")
    org.springframework.data.domain.Page<AttendanceEntity> searchRecords(
            @org.springframework.data.repository.query.Param("inttCd") String inttCd,
            @org.springframework.data.repository.query.Param("userId") Long userId,
            @org.springframework.data.repository.query.Param("type") AttendanceType type,
            @org.springframework.data.repository.query.Param("start") LocalDateTime start,
            @org.springframework.data.repository.query.Param("end") LocalDateTime end,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query("SELECT a FROM Attendance a WHERE a.userEntity.id = :userId AND a.inttCd = :inttCd "
            + "AND (:type IS NULL OR a.attendanceType = :type) ORDER BY a.attendanceTime.value DESC, a.attendanceId DESC")
    List<AttendanceEntity> findLatestFirst(
            @org.springframework.data.repository.query.Param("userId") Long userId,
            @org.springframework.data.repository.query.Param("inttCd") String inttCd,
            @org.springframework.data.repository.query.Param("type") AttendanceType type,
            org.springframework.data.domain.Pageable pageable);

    List<AttendanceEntity> findByUserEntity_Id(Long userId);

    List<AttendanceEntity> findByUserEntity_IdAndAttendanceTime_ValueBetween(
            Long userId, LocalDateTime start, LocalDateTime end);

    List<AttendanceEntity> findByUserEntity_IdAndAttendanceTypeAndAttendanceTime_ValueBetween(
            Long userId, AttendanceType type, LocalDateTime start, LocalDateTime end);

    List<AttendanceEntity> findByAttendanceTime_ValueBetweenAndInttCd(
            LocalDateTime start, LocalDateTime end, String inttCd);

    List<AttendanceEntity> findByInttCd(String inttCd);
}

