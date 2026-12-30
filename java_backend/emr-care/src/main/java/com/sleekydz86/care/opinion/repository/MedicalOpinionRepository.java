package com.sleekydz86.care.opinion.repository;

import com.sleekydz86.care.opinion.entity.MedicalOpinionEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MedicalOpinionRepository extends JpaRepository<MedicalOpinionEntity, Long> {

    boolean existsByPatientNo(Long patientNo);

    List<MedicalOpinionEntity> findByInttCdAndTreatmentIdOrderByOpinionIdDesc(String inttCd, Long treatmentId);

    Optional<MedicalOpinionEntity> findByOpinionIdAndInttCd(Long opinionId, String inttCd);

    @Query("SELECT o.treatmentId FROM MedicalOpinion o WHERE o.opinionId = :opinionId AND o.inttCd = :inttCd")
    Optional<Long> findTreatmentId(@Param("opinionId") Long opinionId, @Param("inttCd") String inttCd);

    @Query("SELECT o.opinionId FROM MedicalOpinion o WHERE o.treatmentId = :treatmentId AND o.inttCd = :inttCd ORDER BY o.opinionId")
    List<Long> findIds(@Param("treatmentId") Long treatmentId, @Param("inttCd") String inttCd);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM MedicalOpinion o WHERE o.opinionId = :opinionId AND o.inttCd = :inttCd")
    Optional<MedicalOpinionEntity> lockOpinion(@Param("opinionId") Long opinionId, @Param("inttCd") String inttCd);
}
