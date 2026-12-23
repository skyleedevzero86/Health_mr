package com.sleekydz86.support.examination.journal.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.examination.entity.ExaminationScheduleEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.List;

@Repository
public interface ExaminationScheduleRepository extends BaseRepository<ExaminationScheduleEntity, Long> {

    @Query("SELECT s FROM Examination_Schedule s WHERE s.patientEntity.patientNo.value = :patientNo AND s.inttCd = :inttCd")
    List<ExaminationScheduleEntity> findByPatientEntity_PatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd);

    List<ExaminationScheduleEntity> findByExaminationEntity_ExaminationIdAndInttCd(Long examinationId, String inttCd);

    List<ExaminationScheduleEntity> findByTreatmentEntity_TreatmentId(Long treatmentId);

    List<ExaminationScheduleEntity> findByUserEntity_Id(Long userId);

    List<ExaminationScheduleEntity> findByExaminationDateAndInttCd(LocalDate date, String inttCd);

    List<ExaminationScheduleEntity> findByExaminationDateBetween(LocalDate start, LocalDate end);
}

