package com.sleekydz86.finance.medicalfee.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.finance.medicalfee.entity.CoverageKind;
import com.sleekydz86.finance.medicalfee.entity.MedicalFeeEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface MedicalFeeRepository extends BaseRepository<MedicalFeeEntity, Long> {

    List<MedicalFeeEntity> findByTreatmentEntity_TreatmentId(Long treatmentId);

    List<MedicalFeeEntity> findByMedicalTypeEntity_MedicalTypeId(Long medicalTypeId);

    Optional<MedicalFeeEntity> findByTreatmentEntity_TreatmentIdAndMedicalTypeEntity_MedicalTypeId(
            Long treatmentId, Long medicalTypeId);

    Page<MedicalFeeEntity> findAll(Pageable pageable);

    Page<MedicalFeeEntity> findByTreatmentEntity_TreatmentId(Long treatmentId, Pageable pageable);

    List<MedicalFeeEntity> findAllByOrderByCreatedDateDesc();

    Optional<MedicalFeeEntity> findByMedicalFeeIdAndTreatmentEntity_InttCd(Long medicalFeeId, String inttCd);

    @Query("SELECT mf.coverageKind FROM medical_fee mf WHERE mf.medicalFeeId = :medicalFeeId")
    Optional<com.sleekydz86.finance.medicalfee.entity.CoverageKind> findCoverageKind(@Param("medicalFeeId") Long medicalFeeId);

    @Query("SELECT mf.treatmentEntity.treatmentId FROM medical_fee mf WHERE mf.medicalFeeId = :medicalFeeId AND mf.treatmentEntity.inttCd = :inttCd")
    Optional<Long> findTreatmentId(@Param("medicalFeeId") Long medicalFeeId, @Param("inttCd") String inttCd);

    List<MedicalFeeEntity> findByTreatmentEntity_InttCd(String inttCd);

    Page<MedicalFeeEntity> findByTreatmentEntity_InttCd(String inttCd, Pageable pageable);

    List<MedicalFeeEntity> findByMedicalTypeEntity_MedicalTypeIdAndTreatmentEntity_InttCd(Long medicalTypeId, String inttCd);

    @Query("SELECT COALESCE(SUM(mf.medicalFeeAmount.value * mf.quantity), 0) " +
            "FROM medical_fee mf WHERE mf.treatmentEntity.treatmentId = :treatmentId")
    Long getTotalMedicalFeeByTreatmentId(@Param("treatmentId") Long treatmentId);

    @Query("SELECT mf.coverageKind AS coverageKind, SUM(mf.medicalFeeAmount.value * mf.quantity) AS amount " +
            "FROM medical_fee mf WHERE mf.treatmentEntity.treatmentId = :treatmentId GROUP BY mf.coverageKind")
    List<CoverageSum> sumByCoverage(@Param("treatmentId") Long treatmentId);

    interface CoverageSum {

        CoverageKind getCoverageKind();

        Long getAmount();
    }

    @Query("SELECT mf.medicalTypeEntity.medicalTypeId, mf.medicalTypeEntity.medicalTypeName, " +
            "COUNT(mf), SUM(mf.medicalFeeAmount.value * mf.quantity) " +
            "FROM medical_fee mf GROUP BY mf.medicalTypeEntity.medicalTypeId, mf.medicalTypeEntity.medicalTypeName")
    List<Object[]> getMedicalFeeStatisticsByType();
}

