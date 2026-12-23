package com.sleekydz86.emrclinical.prescription.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionItemEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PrescriptionItemRepository extends BaseRepository<PrescriptionItemEntity, Long> {

    List<PrescriptionItemEntity> findByPrescriptionEntity_PrescriptionId(Long prescriptionId);

    @Query("SELECT i FROM Prescription_Item i WHERE i.prescriptionEntity.patientEntity.patientNo.value = :patientNo")
    List<PrescriptionItemEntity> findByPrescriptionEntity_PatientEntity_PatientNo(@Param("patientNo") Long patientNo);

    @Query("SELECT i FROM Prescription_Item i WHERE i.prescriptionEntity.patientEntity.patientNo.value = :patientNo "
            + "AND i.prescriptionEntity.inttCd = :inttCd")
    List<PrescriptionItemEntity> findByPatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd);

    @Query("SELECT i FROM Prescription_Item i WHERE i.prescriptionItemId = :itemId AND i.prescriptionEntity.inttCd = :inttCd")
    java.util.Optional<PrescriptionItemEntity> findByItemIdAndInttCd(@Param("itemId") Long itemId, @Param("inttCd") String inttCd);
}
