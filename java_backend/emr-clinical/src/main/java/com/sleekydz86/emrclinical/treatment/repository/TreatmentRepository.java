package com.sleekydz86.emrclinical.treatment.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentExportRow;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface TreatmentRepository extends BaseRepository<TreatmentEntity, Long>, TreatmentRepositoryCustom {

    @Query("SELECT t FROM Treatments t LEFT JOIN FETCH t.treatmentDoc LEFT JOIN FETCH t.departmentEntity LEFT JOIN FETCH t.patientEntity "
            + "WHERE t.inttCd = :inttCd AND t.treatmentStatus IN :statuses AND t.treatmentDate >= :start AND t.treatmentDate < :end "
            + "ORDER BY t.treatmentDate, t.treatmentId")
    List<TreatmentEntity> findWaitingByInstitution(@Param("inttCd") String inttCd,
            @Param("statuses") java.util.Collection<TreatmentStatus> statuses,
            @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("SELECT t.treatmentDoc.id AS doctorId, MAX(t.treatmentDate) AS latestDate FROM Treatments t WHERE t.inttCd = :inttCd "
            + "AND t.treatmentStatus = com.sleekydz86.emrclinical.types.TreatmentStatus.IN_PROGRESS "
            + "AND t.treatmentDate < :end GROUP BY t.treatmentDoc.id")
    List<InProgressDoctor> findInProgressDoctors(@Param("inttCd") String inttCd, @Param("end") LocalDateTime end);

    interface InProgressDoctor {
        Long getDoctorId();

        LocalDateTime getLatestDate();
    }

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Treatments t WHERE t.treatmentId = :treatmentId AND t.inttCd = :inttCd")
    java.util.Optional<TreatmentEntity> findByIdAndInttCdForUpdate(@Param("treatmentId") Long treatmentId,
            @Param("inttCd") String inttCd);

    @Query(value = "SELECT treatment_status FROM treatments WHERE treatment_id = :treatmentId AND intt_cd = :inttCd FOR UPDATE", nativeQuery = true)
    java.util.Optional<String> lockStatus(@Param("treatmentId") Long treatmentId, @Param("inttCd") String inttCd);

    @Query("SELECT COUNT(t) > 0 FROM Treatments t WHERE t.treatmentId = :treatmentId AND t.inttCd = :inttCd "
            + "AND t.patientEntity.patientNo.value = :patientNo")
    boolean existsByIdAndInttCdAndPatientNo(@Param("treatmentId") Long treatmentId, @Param("inttCd") String inttCd,
            @Param("patientNo") Long patientNo);

    @Query("SELECT t FROM Treatments t WHERE t.patientEntity.patientNo.value = :patientNo AND t.inttCd = :inttCd")
    Page<TreatmentEntity> findByPatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT t FROM Treatments t WHERE t.treatmentDoc.id = :doctorId AND t.inttCd = :inttCd")
    Page<TreatmentEntity> findByDoctorIdAndInttCd(@Param("doctorId") Long doctorId, @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT t FROM Treatments t WHERE t.treatmentDoc.id = :doctorId AND t.inttCd = :inttCd")
    List<TreatmentEntity> findListByDoctorIdAndInttCd(@Param("doctorId") Long doctorId, @Param("inttCd") String inttCd);

    Page<TreatmentEntity> findByTreatmentTypeAndInttCd(TreatmentType type, String inttCd, Pageable pageable);

    Page<TreatmentEntity> findByTreatmentStatusAndInttCd(TreatmentStatus status, String inttCd, Pageable pageable);

    @Query("SELECT t FROM Treatments t WHERE t.treatmentDate >= :start AND t.treatmentDate <= :end AND t.inttCd = :inttCd "
            + "ORDER BY t.treatmentId")
    List<TreatmentEntity> findByPeriodAndInttCd(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
            @Param("inttCd") String inttCd);

    @Query("SELECT t.checkInEntity.checkInId FROM Treatments t WHERE t.checkInEntity.checkInId IN :checkInIds "
            + "AND t.treatmentStatus <> com.sleekydz86.emrclinical.types.TreatmentStatus.PENDING")
    List<Long> findCheckInIdsBeyondPending(@Param("checkInIds") List<Long> checkInIds);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Treatments t WHERE t.checkInEntity.checkInId = :checkInId AND t.inttCd = :inttCd")
    List<TreatmentEntity> findByCheckInIdAndInttCdForUpdate(@Param("checkInId") Long checkInId, @Param("inttCd") String inttCd);

    @Query("SELECT t FROM Treatments t WHERE t.checkInEntity.checkInId = :checkInId AND t.inttCd = :inttCd")
    List<TreatmentEntity> findByCheckInIdAndInttCd(@Param("checkInId") Long checkInId, @Param("inttCd") String inttCd);

    @Query("SELECT p, u, d FROM Treatments t LEFT JOIN t.patientEntity p LEFT JOIN t.treatmentDoc u "
            + "LEFT JOIN t.departmentEntity d WHERE t.treatmentId IN :treatmentIds")
    List<Object[]> loadPeople(@Param("treatmentIds") List<Long> treatmentIds);

    @Query("SELECT new com.sleekydz86.emrclinical.treatment.dto.TreatmentExportRow(t.treatmentId, cp.patientNo.value, cp.patientName, "
            + "u.name, t.treatmentDate, t.treatmentStatus, t.treatmentType, d.name) FROM Treatments t LEFT JOIN t.checkInEntity c "
            + "LEFT JOIN c.patientEntity cp LEFT JOIN t.patientEntity p LEFT JOIN t.treatmentDoc u LEFT JOIN t.departmentEntity d "
            + "WHERE t.inttCd = :inttCd AND t.treatmentId > :after AND (:patientNo IS NULL OR p.patientNo.value = :patientNo) "
            + "AND (:doctorId IS NULL OR u.id = :doctorId) AND (:start IS NULL OR t.treatmentDate >= :start) "
            + "AND (:end IS NULL OR t.treatmentDate <= :end) ORDER BY t.treatmentId")
    List<TreatmentExportRow> findExportRows(@Param("inttCd") String inttCd, @Param("patientNo") Long patientNo,
            @Param("doctorId") Long doctorId, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
            @Param("after") Long after, Limit limit);

    Page<TreatmentEntity> findByInttCd(String inttCd, Pageable pageable);

    @Query("SELECT t FROM Treatments t WHERE t.patientEntity.patientNo.value = :patientNo")
    List<TreatmentEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo);

    @Query("SELECT t FROM Treatments t WHERE t.patientEntity.patientNo.value = :patientNo")
    Page<TreatmentEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo, Pageable pageable);

    @Query("SELECT COUNT(t) > 0 FROM Treatments t WHERE t.treatmentId = :treatmentId "
            + "AND t.patientEntity.patientNo.value = :patientNo")
    boolean existsByTreatmentIdAndPatientNo(@Param("treatmentId") Long treatmentId, @Param("patientNo") Long patientNo);

    List<TreatmentEntity> findByTreatmentDoc_Id(Long doctorId);

    Page<TreatmentEntity> findByTreatmentDoc_Id(Long doctorId, Pageable pageable);

    List<TreatmentEntity> findByTreatmentType(TreatmentType type);

    Page<TreatmentEntity> findByTreatmentType(TreatmentType type, Pageable pageable);

    List<TreatmentEntity> findByTreatmentStatus(TreatmentStatus status);

    Page<TreatmentEntity> findByTreatmentStatus(TreatmentStatus status, Pageable pageable);

    List<TreatmentEntity> findByCheckInEntity_CheckInId(Long checkInId);

    List<TreatmentEntity> findByTreatmentDateBetween(LocalDateTime start, LocalDateTime end);

    List<TreatmentEntity> findByDepartmentEntity_Id(Long departmentId);

    Page<TreatmentEntity> findAll(Pageable pageable);

    List<TreatmentEntity> findAllByOrderByTreatmentDateDesc();

    @Query("SELECT t FROM Treatments t LEFT JOIN FETCH t.checkInEntity ci LEFT JOIN FETCH ci.patientEntity LEFT JOIN FETCH t.patientEntity LEFT JOIN FETCH t.treatmentDoc LEFT JOIN FETCH t.departmentEntity WHERE t.treatmentId = :treatmentId AND t.inttCd = :inttCd")
    java.util.Optional<TreatmentEntity> findDetailByIdAndInttCd(@Param("treatmentId") Long treatmentId, @Param("inttCd") String inttCd);

    @Query(value = "select patient_no from treatments where treatment_id = :treatmentId", nativeQuery = true)
    Long findStoredPatientNo(@Param("treatmentId") Long treatmentId);

    @Query("SELECT t FROM Treatments t LEFT JOIN FETCH t.departmentEntity WHERE t.patientEntity.patientNo.value = :patientNo "
            + "AND t.treatmentDoc.id = :doctorId AND t.inttCd = :inttCd "
            + "AND t.treatmentStatus = com.sleekydz86.emrclinical.types.TreatmentStatus.COMPLETED "
            + "AND t.treatmentDate >= :start AND t.treatmentDate < :end ORDER BY t.treatmentDate, t.treatmentId")
    List<TreatmentEntity> findCompletedVisits(@Param("patientNo") Long patientNo, @Param("doctorId") Long doctorId,
                                              @Param("inttCd") String inttCd, @Param("start") LocalDateTime start,
                                              @Param("end") LocalDateTime end);
}
