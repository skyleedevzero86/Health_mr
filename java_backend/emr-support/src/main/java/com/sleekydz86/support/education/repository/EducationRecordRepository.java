package com.sleekydz86.support.education.repository;

import com.sleekydz86.support.education.entity.EducationRecordEntity;
import com.sleekydz86.support.education.type.EducationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface EducationRecordRepository extends JpaRepository<EducationRecordEntity, Long> {

    @Query("SELECT r FROM EducationRecord r JOIN FETCH r.course WHERE r.userId = :userId AND r.inttCd = :inttCd ORDER BY r.recordId DESC")
    List<EducationRecordEntity> findMine(@Param("userId") Long userId, @Param("inttCd") String inttCd);

    @Query("SELECT r FROM EducationRecord r JOIN FETCH r.course WHERE r.inttCd = :inttCd AND r.status = :status ORDER BY r.recordId")
    List<EducationRecordEntity> findByInstitutionAndStatus(@Param("inttCd") String inttCd, @Param("status") EducationStatus status);

    @Query("SELECT r FROM EducationRecord r WHERE r.course.courseId = :courseId AND r.userId = :userId AND r.inttCd = :inttCd")
    Optional<EducationRecordEntity> findByCourseAndUser(@Param("courseId") Long courseId, @Param("userId") Long userId, @Param("inttCd") String inttCd);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM EducationRecord r WHERE r.recordId = :recordId AND r.inttCd = :inttCd")
    Optional<EducationRecordEntity> findForUpdate(@Param("recordId") Long recordId, @Param("inttCd") String inttCd);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE EducationRecord r SET r.status = :to, r.reviewerId = :reviewerId, r.reviewedAt = :at, r.rejectReason = :reason "
            + "WHERE r.recordId = :recordId AND r.inttCd = :inttCd AND r.status = :from")
    int transition(@Param("recordId") Long recordId, @Param("inttCd") String inttCd,
                   @Param("from") EducationStatus from, @Param("to") EducationStatus to,
                   @Param("reviewerId") Long reviewerId, @Param("at") LocalDateTime at, @Param("reason") String reason);
}
