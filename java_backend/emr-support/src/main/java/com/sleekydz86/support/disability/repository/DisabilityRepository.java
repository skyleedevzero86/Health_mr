package com.sleekydz86.support.disability.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.support.disability.entity.DisabilityEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public interface DisabilityRepository extends BaseRepository<DisabilityEntity, Long> {
    @Query("SELECT d FROM Disability d WHERE d.patientEntity.patientNo.value = :patientNo")
    Optional<DisabilityEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo);
    DisabilityEntity findByPatientEntity(PatientEntity patient);

    @Query("SELECT d FROM Disability d WHERE d.patientEntity.inttCd = :inttCd")
    java.util.List<DisabilityEntity> findAllByPatientInstitution(@Param("inttCd") String inttCd);
}

