package com.sleekydz86.support.doctortreatment.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.doctortreatment.entity.DoctorTreatmentEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface DoctorTreatmentRepository extends BaseRepository<DoctorTreatmentEntity, Long> {

    Optional<DoctorTreatmentEntity> findByDoctorTreatmentId(Long doctorTreatmentId);

    List<DoctorTreatmentEntity> findByUserEntity_IdAndInttCd(Long userId, String inttCd);

    @Query("SELECT t FROM DoctorTreatment t WHERE t.patientEntity.patientNo.value = :patientNo AND t.inttCd = :inttCd")
    List<DoctorTreatmentEntity> findByPatientEntity_PatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd);

    List<DoctorTreatmentEntity> findByUserEntity_IdAndDoctorTreatmentStartBetweenAndInttCd(
            Long userId, LocalDateTime start, LocalDateTime end, String inttCd);

    Long countByUserEntity_Id(Long userId);
}

