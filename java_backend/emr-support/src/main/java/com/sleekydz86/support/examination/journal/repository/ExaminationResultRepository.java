package com.sleekydz86.support.examination.journal.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Modifying;
import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.examination.entity.ExaminationResultEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.List;

@Repository
public interface ExaminationResultRepository extends BaseRepository<ExaminationResultEntity, Long> {

    @Query("SELECT r FROM Examination_Result r WHERE r.patientEntity.patientNo.value = :patientNo AND r.inttCd = :inttCd")
    List<ExaminationResultEntity> findByPatientEntity_PatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd);

    List<ExaminationResultEntity> findByExaminationEntity_ExaminationIdAndInttCd(Long examinationId, String inttCd);

    List<ExaminationResultEntity> findByTreatmentEntity_TreatmentId(Long treatmentId);

    List<ExaminationResultEntity> findByExaminationDateAndInttCd(LocalDate date, String inttCd);

    List<ExaminationResultEntity> findByExaminationDateBetween(LocalDate start, LocalDate end);

    List<ExaminationResultEntity> findByExaminationNormal(Boolean normal);

    @Query("SELECT DISTINCT r.treatmentEntity.treatmentId FROM Examination_Result r "
            + "WHERE r.inttCd = :inttCd AND r.treatmentEntity.treatmentId IN :treatmentIds "
            + "AND r.patientEntity.patientNo.value = r.treatmentEntity.patientEntity.patientNo.value")
    List<Long> findTreatmentIdsWithResult(@Param("inttCd") String inttCd,
                                          @Param("treatmentIds") java.util.Collection<Long> treatmentIds);

    @Query("SELECT r FROM Examination_Result r WHERE r.inttCd = :inttCd AND r.treatmentEntity.treatmentId IN :treatmentIds "
            + "AND r.patientEntity.patientNo.value = r.treatmentEntity.patientEntity.patientNo.value")
    List<ExaminationResultEntity> findForBoard(@Param("inttCd") String inttCd,
                                               @Param("treatmentIds") java.util.Collection<Long> treatmentIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Examination_Result r WHERE r.examinationResultId = :id")
    Optional<ExaminationResultEntity> lockById(@Param("id") Long id);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Examination_Result r SET r.cancelledAt = :at, r.cancelledBy = :actorId, r.cancelReason = :reason "
            + "WHERE r.examinationResultId = :id AND r.cancelledAt IS NULL")
    int cancelIfActive(@Param("id") Long id, @Param("actorId") Long actorId,
                       @Param("at") java.time.LocalDateTime at, @Param("reason") String reason);

    @Query("SELECT r.treatmentEntity.treatmentId FROM Examination_Result r WHERE r.examinationResultId = :id AND r.inttCd = :inttCd")
    Optional<Long> findTreatmentId(@Param("id") Long id, @Param("inttCd") String inttCd);

    @Query("SELECT r FROM Examination_Result r JOIN FETCH r.examinationEntity WHERE r.treatmentEntity.treatmentId = :treatmentId "
            + "AND r.inttCd = :inttCd AND r.confirmedAt IS NOT NULL ORDER BY r.examinationDate, r.examinationResultId")
    List<ExaminationResultEntity> findConfirmed(@Param("treatmentId") Long treatmentId, @Param("inttCd") String inttCd);
}
