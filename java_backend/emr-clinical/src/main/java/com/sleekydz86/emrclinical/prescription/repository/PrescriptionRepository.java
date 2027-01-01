package com.sleekydz86.emrclinical.prescription.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionExportRow;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PrescriptionRepository extends BaseRepository<PrescriptionEntity, Long> {

    List<PrescriptionEntity> findByTreatmentEntity_TreatmentId(Long treatmentId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Prescription p WHERE p.prescriptionId = :prescriptionId AND p.inttCd = :inttCd")
    Optional<PrescriptionEntity> findByIdAndInttCdForUpdate(@Param("prescriptionId") Long prescriptionId,
            @Param("inttCd") String inttCd);

    @Query("SELECT p.prescriptionId FROM Prescription p WHERE p.treatmentEntity.treatmentId = :treatmentId AND p.inttCd = :inttCd ORDER BY p.prescriptionId")
    List<Long> findIdsByTreatmentIdAndInttCd(@Param("treatmentId") Long treatmentId, @Param("inttCd") String inttCd);

    @Query("SELECT p.treatmentEntity.treatmentId FROM Prescription p WHERE p.prescriptionId = :prescriptionId AND p.inttCd = :inttCd")
    Optional<Long> findTreatmentIdByIdAndInttCd(@Param("prescriptionId") Long prescriptionId, @Param("inttCd") String inttCd);

    @Query("SELECT p.prescriptionStatus FROM Prescription p WHERE p.prescriptionId = :prescriptionId AND p.inttCd = :inttCd")
    Optional<PrescriptionStatus> findStatusByIdAndInttCd(@Param("prescriptionId") Long prescriptionId, @Param("inttCd") String inttCd);

    @Query("SELECT p FROM Prescription p WHERE p.patientEntity.patientNo.value = :patientNo AND p.inttCd = :inttCd")
    Page<PrescriptionEntity> findByPatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT p FROM Prescription p WHERE p.prescriptionDoc.id = :doctorId AND p.inttCd = :inttCd")
    Page<PrescriptionEntity> findByDoctorIdAndInttCd(@Param("doctorId") Long doctorId, @Param("inttCd") String inttCd, Pageable pageable);

    Page<PrescriptionEntity> findByPrescriptionStatusAndInttCd(PrescriptionStatus status, String inttCd, Pageable pageable);

    Page<PrescriptionEntity> findByPrescriptionTypeAndInttCd(PrescriptionType type, String inttCd, Pageable pageable);

    Page<PrescriptionEntity> findByInttCd(String inttCd, Pageable pageable);

    @Query("SELECT pt, u FROM Prescription p LEFT JOIN p.patientEntity pt LEFT JOIN p.prescriptionDoc u "
            + "WHERE p.prescriptionId IN :prescriptionIds")
    List<Object[]> loadPeople(@Param("prescriptionIds") List<Long> prescriptionIds);

    @Query("SELECT p FROM Prescription p LEFT JOIN FETCH p.prescriptionItems i WHERE p.prescriptionId IN :prescriptionIds "
            + "ORDER BY p.prescriptionId, i.prescriptionItemId")
    List<PrescriptionEntity> loadItems(@Param("prescriptionIds") List<Long> prescriptionIds);

    @Query("SELECT new com.sleekydz86.emrclinical.prescription.dto.PrescriptionExportRow(p.prescriptionId, pt.patientNo.value, "
            + "pt.patientName, u.name, p.prescriptionDate, p.prescriptionStatus, p.prescriptionType, p.prescriptionMemo) "
            + "FROM Prescription p LEFT JOIN p.patientEntity pt LEFT JOIN p.prescriptionDoc u WHERE p.inttCd = :inttCd "
            + "AND p.prescriptionId > :after AND (:patientNo IS NULL OR pt.patientNo.value = :patientNo) "
            + "AND (:doctorId IS NULL OR u.id = :doctorId) ORDER BY p.prescriptionId")
    List<PrescriptionExportRow> findExportRows(@Param("inttCd") String inttCd, @Param("patientNo") Long patientNo,
            @Param("doctorId") Long doctorId, @Param("after") Long after, Limit limit);

    @Query("SELECT new com.sleekydz86.emrclinical.prescription.dto.PrescriptionExportRow(p.prescriptionId, pt.patientNo.value, "
            + "pt.patientName, u.name, p.prescriptionDate, p.prescriptionStatus, p.prescriptionType, p.prescriptionMemo) "
            + "FROM Prescription p LEFT JOIN p.patientEntity pt LEFT JOIN p.prescriptionDoc u WHERE p.inttCd = :inttCd "
            + "AND p.prescriptionDate >= :from AND p.prescriptionDate <= :end AND (p.prescriptionDate > :from "
            + "OR (p.prescriptionDate = :from AND p.prescriptionId > :after)) ORDER BY p.prescriptionDate, p.prescriptionId")
    List<PrescriptionExportRow> findExportRowsByPeriod(@Param("inttCd") String inttCd, @Param("from") LocalDateTime from,
            @Param("end") LocalDateTime end, @Param("after") Long after, Limit limit);

    @Query("SELECT p FROM Prescription p WHERE p.prescriptionDate >= :start AND p.prescriptionDate <= :end AND p.inttCd = :inttCd")
    List<PrescriptionEntity> findByPeriodAndInttCd(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
            @Param("inttCd") String inttCd);

    @Query("SELECT p FROM Prescription p WHERE p.treatmentEntity.treatmentId = :treatmentId AND p.inttCd = :inttCd "
            + "ORDER BY CASE WHEN p.prescriptionStatus = com.sleekydz86.emrclinical.types.PrescriptionStatus.CANCELLED THEN 1 ELSE 0 END, "
            + "p.prescriptionDate DESC, p.prescriptionId DESC")
    List<PrescriptionEntity> findListByTreatmentIdAndInttCd(@Param("treatmentId") Long treatmentId, @Param("inttCd") String inttCd);

    default Optional<PrescriptionEntity> findByTreatmentIdAndInttCd(Long treatmentId, String inttCd) {
        return findListByTreatmentIdAndInttCd(treatmentId, inttCd).stream().findFirst();
    }

    @Query("SELECT p FROM Prescription p WHERE p.patientEntity.patientNo.value = :patientNo")
    List<PrescriptionEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo);

    @Query("SELECT p FROM Prescription p WHERE p.patientEntity.patientNo.value = :patientNo")
    Page<PrescriptionEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo, Pageable pageable);

    List<PrescriptionEntity> findByPrescriptionDoc_Id(Long doctorId);

    Page<PrescriptionEntity> findByPrescriptionDoc_Id(Long doctorId, Pageable pageable);

    List<PrescriptionEntity> findByPrescriptionStatus(PrescriptionStatus status);

    Page<PrescriptionEntity> findByPrescriptionStatus(PrescriptionStatus status, Pageable pageable);

    List<PrescriptionEntity> findByPrescriptionType(PrescriptionType type);

    Page<PrescriptionEntity> findByPrescriptionType(PrescriptionType type, Pageable pageable);

    List<PrescriptionEntity> findByPrescriptionDateBetween(LocalDateTime start, LocalDateTime end);

    Page<PrescriptionEntity> findAll(Pageable pageable);

    List<PrescriptionEntity> findAllByOrderByPrescriptionDateDesc();

    @Query("SELECT p FROM Prescription p WHERE p.prescriptionDate >= :start AND p.prescriptionDate < :end")
    List<PrescriptionEntity> findByPrescriptionDateRange(@Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

    default List<PrescriptionEntity> findTodayPrescriptions(LocalDate date) {
        return findByPrescriptionDateRange(date.atStartOfDay(), date.plusDays(1).atStartOfDay());
    }

    @Query("SELECT COUNT(p) FROM Prescription p WHERE p.prescriptionDate BETWEEN :start AND :end")
    Long countByDateRange(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
}

