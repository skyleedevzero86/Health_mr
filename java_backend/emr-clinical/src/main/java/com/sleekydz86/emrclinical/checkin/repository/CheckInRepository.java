package com.sleekydz86.emrclinical.checkin.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface CheckInRepository extends BaseRepository<CheckInEntity, Long>, CheckInRepositoryCustom {

    @Query("SELECT c FROM CheckIn c WHERE c.patientEntity.patientNo.value = :patientNo")
    List<CheckInEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo);
    List<CheckInEntity> findByCheckInDateBetween(java.time.LocalDateTime startDate, java.time.LocalDateTime endDate);
    List<CheckInEntity> findByCheckInStatus(CheckInStatus status);

    Optional<CheckInEntity> findByCheckInId(Long checkInId);

    @Query("SELECT c FROM CheckIn c LEFT JOIN FETCH c.patientEntity LEFT JOIN FETCH c.userEntity LEFT JOIN FETCH c.departmentEntity WHERE c.checkInId = :checkInId")
    Optional<CheckInEntity> findDetailById(@Param("checkInId") Long checkInId);

    @Query("SELECT CASE WHEN COUNT(c) > 0 THEN true ELSE false END FROM CheckIn c "
            + "WHERE c.patientEntity.patientNo.value = :patientNo "
            + "AND c.checkinDay = :day "
            + "AND c.departmentEntity.id = :departmentId "
            + "AND c.dupSlot = 1")
    boolean existsActiveByPatientDayAndDepartment(
            @Param("patientNo") Long patientNo,
            @Param("day") LocalDate day,
            @Param("departmentId") Long departmentId);

    @Query("SELECT COUNT(c) > 0 FROM CheckIn c WHERE c.reservationId = :reservationId AND c.inttCd = :inttCd AND c.dupSlot = 1")
    boolean existsActiveByReservation(@Param("reservationId") Long reservationId, @Param("inttCd") String inttCd);

    @Query("SELECT t.treatmentStatus FROM Treatments t WHERE t.checkInEntity.reservationId = :reservationId "
            + "AND t.checkInEntity.inttCd = :inttCd AND t.checkInEntity.dupSlot = 1")
    List<TreatmentStatus> findTreatmentStatusesByReservation(@Param("reservationId") Long reservationId, @Param("inttCd") String inttCd);

    @Query("SELECT t.treatmentStatus FROM Treatments t WHERE t.checkInEntity.checkInId = :checkInId")
    List<TreatmentStatus> findTreatmentStatusesByCheckIn(@Param("checkInId") Long checkInId);

    @Query("SELECT c FROM CheckIn c LEFT JOIN FETCH c.patientEntity LEFT JOIN FETCH c.userEntity LEFT JOIN FETCH c.departmentEntity "
            + "WHERE c.checkinDay = :day AND c.inttCd = :inttCd ORDER BY c.checkInDate")
    List<CheckInEntity> findByDayAndInttCd(@Param("day") LocalDate day, @Param("inttCd") String inttCd);

    @Query("SELECT c FROM CheckIn c LEFT JOIN FETCH c.patientEntity LEFT JOIN FETCH c.userEntity u LEFT JOIN FETCH c.departmentEntity "
            + "WHERE c.checkinDay < :day AND c.inttCd = :inttCd "
            + "AND c.checkInStatus = com.sleekydz86.emrclinical.types.CheckInStatus.PENDING "
            + "AND (u IS NULL OR u.role <> com.sleekydz86.domain.user.type.RoleType.DOCTOR "
            + "OR EXISTS (SELECT 1 FROM CheckInAssignmentHistory h WHERE h.checkInId = c.checkInId "
            + "AND h.action = com.sleekydz86.emrclinical.checkin.entity.AssignmentAction.REASSIGNED)) "
            + "ORDER BY c.checkInDate")
    List<CheckInEntity> findCarriedOver(@Param("day") LocalDate day, @Param("inttCd") String inttCd);

    @Query("SELECT c FROM CheckIn c WHERE c.patientEntity.patientNo.value = :patientNo AND c.inttCd = :inttCd")
    List<CheckInEntity> findByPatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd);

    @Query("SELECT c FROM CheckIn c LEFT JOIN FETCH c.patientEntity LEFT JOIN FETCH c.userEntity LEFT JOIN FETCH c.departmentEntity WHERE c.checkInId = :checkInId AND c.inttCd = :inttCd")
    Optional<CheckInEntity> findDetailByIdAndInttCd(@Param("checkInId") Long checkInId, @Param("inttCd") String inttCd);

    @Query("SELECT c FROM CheckIn c WHERE c.checkInId = :checkInId AND c.inttCd = :inttCd")
    Optional<CheckInEntity> findByCheckInIdAndInttCd(@Param("checkInId") Long checkInId, @Param("inttCd") String inttCd);

    @Query("SELECT c FROM CheckIn c WHERE c.checkInId = :checkInId AND c.inttCd = :inttCd")
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<CheckInEntity> findByCheckInIdAndInttCdForUpdate(@Param("checkInId") Long checkInId, @Param("inttCd") String inttCd);
}

