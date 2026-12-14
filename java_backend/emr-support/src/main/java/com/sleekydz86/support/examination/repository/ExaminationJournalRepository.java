package com.sleekydz86.support.examination.repository;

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

    @Query("SELECT j FROM Examination_Journal j WHERE j.patientEntity.patientNo.value = :patientNo")
    List<ExaminationJournalEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo);

    List<ExaminationJournalEntity> findByExaminationEntity_ExaminationId(Long examinationId);

    List<ExaminationJournalEntity> findByTreatmentEntity_TreatmentId(Long treatmentId);

    List<ExaminationJournalEntity> findByUserEntity_Id(Long userId);

    List<ExaminationJournalEntity> findByEquipmentEntity_EquipmentId(Long equipmentId);

    List<ExaminationJournalEntity> findByExaminationTimeBetween(LocalDateTime start, LocalDateTime end);
}

