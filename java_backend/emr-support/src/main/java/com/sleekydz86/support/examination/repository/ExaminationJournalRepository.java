package com.sleekydz86.support.examination.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Modifying;
import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.support.examination.entity.ExaminationJournalEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface ExaminationJournalRepository extends BaseRepository<ExaminationJournalEntity, Long> {

    List<ExaminationJournalEntity> findExaminationJournalEntitiesByPatientEntity(PatientEntity patientEntity);

    @Query("SELECT j FROM Examination_Journal j WHERE j.patientEntity.patientNo.value = :patientNo AND j.inttCd = :inttCd")
    List<ExaminationJournalEntity> findByPatientEntity_PatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd);

    List<ExaminationJournalEntity> findByExaminationEntity_ExaminationIdAndInttCd(Long examinationId, String inttCd);

    List<ExaminationJournalEntity> findByTreatmentEntity_TreatmentIdAndInttCd(Long treatmentId, String inttCd);

    List<ExaminationJournalEntity> findByUserEntity_Id(Long userId);

    List<ExaminationJournalEntity> findByEquipmentEntity_EquipmentId(Long equipmentId);

    List<ExaminationJournalEntity> findByExaminationTimeBetween(LocalDateTime start, LocalDateTime end);

    @Query("SELECT j FROM Examination_Journal j WHERE j.inttCd = :inttCd AND j.treatmentEntity.treatmentId IN :treatmentIds "
            + "AND j.patientEntity.patientNo.value = j.treatmentEntity.patientEntity.patientNo.value")
    List<ExaminationJournalEntity> findForBoard(@Param("inttCd") String inttCd,
                                                @Param("treatmentIds") java.util.Collection<Long> treatmentIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Examination_Journal r WHERE r.examinationJournalId = :id")
    Optional<ExaminationJournalEntity> lockById(@Param("id") Long id);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Examination_Journal r SET r.cancelledAt = :at, r.cancelledBy = :actorId, r.cancelReason = :reason "
            + "WHERE r.examinationJournalId = :id AND r.cancelledAt IS NULL")
    int cancelIfActive(@Param("id") Long id, @Param("actorId") Long actorId,
                       @Param("at") java.time.LocalDateTime at, @Param("reason") String reason);
}
