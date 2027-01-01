package com.sleekydz86.emrclinical.reservation.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.emrclinical.reservation.dto.ReservationExportRow;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReservationRepository extends BaseRepository<ReservationEntity, Long>, ReservationRepositoryCustom {

    @Query("SELECT r FROM Reservation r WHERE r.patientEntity.patientNo.value = :patientNo")
    List<ReservationEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo);

    @Query("SELECT r FROM Reservation r WHERE r.patientEntity.patientNo.value = :patientNo")
    Page<ReservationEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo, Pageable pageable);

    List<ReservationEntity> findByReservationDateBetween(LocalDateTime start, LocalDateTime end);

    Page<ReservationEntity> findByReservationDateBetween(LocalDateTime start, LocalDateTime end, Pageable pageable);

    List<ReservationEntity> findByReservationStatus(ReservationStatus status);

    Page<ReservationEntity> findByReservationStatus(ReservationStatus status, Pageable pageable);

    List<ReservationEntity> findByReservationDate(LocalDateTime date);

    List<ReservationEntity> findByUserEntity_Id(Long userId);

    @Query("SELECT r FROM Reservation r WHERE r.patientEntity.patientNo.value = :patientNo AND r.inttCd = :inttCd")
    Page<ReservationEntity> findByPatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT r FROM Reservation r WHERE r.patientEntity.patientNo.value = :patientNo AND r.inttCd = :inttCd "
            + "AND r.reservationStatus IN :statuses AND r.reservationDate >= :from ORDER BY r.reservationDate, r.reservationId")
    List<ReservationEntity> findUpcoming(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd,
                                         @Param("statuses") List<ReservationStatus> statuses,
                                         @Param("from") LocalDateTime from, Limit limit);

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reservation r WHERE r.reservationId = :reservationId AND r.inttCd = :inttCd")
    Optional<ReservationEntity> findByIdAndInttCdForUpdate(@Param("reservationId") Long reservationId, @Param("inttCd") String inttCd);

    @Query("SELECT r FROM Reservation r WHERE r.reservationId IN :reservationIds AND r.inttCd = :inttCd")
    List<ReservationEntity> findByIdsAndInttCd(@Param("reservationIds") List<Long> reservationIds, @Param("inttCd") String inttCd);

    @Query("SELECT r FROM Reservation r WHERE r.reservationId = :reservationId AND r.inttCd = :inttCd")
    Optional<ReservationEntity> findByIdAndInttCd(@Param("reservationId") Long reservationId, @Param("inttCd") String inttCd);

    @Query("SELECT r FROM Reservation r WHERE r.reservationDate BETWEEN :start AND :end AND r.inttCd = :inttCd "
            + "ORDER BY r.reservationDate ASC, r.reservationId ASC")
    List<ReservationEntity> findByPeriodAndInttCd(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("inttCd") String inttCd);

    @Query("SELECT COUNT(r) FROM Reservation r WHERE r.reservationDate BETWEEN :start AND :end AND r.inttCd = :inttCd "
            + "AND r.reservationStatus <> :excluded")
    long countByPeriodAndInttCd(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                                @Param("inttCd") String inttCd, @Param("excluded") ReservationStatus excluded);

    @Query("SELECT d.name AS departmentName, COUNT(r) AS reservations FROM Reservation r LEFT JOIN r.userEntity u LEFT JOIN u.department d "
            + "WHERE r.reservationDate BETWEEN :start AND :end AND r.inttCd = :inttCd AND r.reservationStatus <> :excluded GROUP BY d.name")
    List<DepartmentReservations> countByDepartment(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                                                   @Param("inttCd") String inttCd, @Param("excluded") ReservationStatus excluded);

    interface DepartmentReservations {
        String getDepartmentName();

        long getReservations();
    }

    @Query("SELECT r FROM Reservation r WHERE r.reservationStatus = :status AND r.inttCd = :inttCd")
    Page<ReservationEntity> findByStatusAndInttCd(@Param("status") ReservationStatus status, @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT r FROM Reservation r WHERE r.userEntity.id = :doctorId AND r.inttCd = :inttCd ORDER BY r.reservationId")
    List<ReservationEntity> findByDoctorIdAndInttCd(@Param("doctorId") Long doctorId, @Param("inttCd") String inttCd);

    @Query("SELECT p, u FROM Reservation r LEFT JOIN r.patientEntity p LEFT JOIN r.userEntity u WHERE r.reservationId IN :reservationIds")
    List<Object[]> loadPeople(@Param("reservationIds") List<Long> reservationIds);

    @Query("SELECT new com.sleekydz86.emrclinical.reservation.dto.ReservationExportRow(r.reservationId, p.patientNo, p.patientName, "
            + "r.reservationDate, r.reservationStatus, u.name) FROM Reservation r LEFT JOIN r.patientEntity p LEFT JOIN r.userEntity u "
            + "WHERE r.inttCd = :inttCd AND r.reservationId > :after AND (:patientNo IS NULL OR p.patientNo.value = :patientNo) "
            + "ORDER BY r.reservationId")
    List<ReservationExportRow> findExportRows(@Param("inttCd") String inttCd, @Param("patientNo") Long patientNo,
            @Param("after") Long after, Limit limit);

    @Query("SELECT new com.sleekydz86.emrclinical.reservation.dto.ReservationExportRow(r.reservationId, p.patientNo, p.patientName, "
            + "r.reservationDate, r.reservationStatus, u.name) FROM Reservation r LEFT JOIN r.patientEntity p LEFT JOIN r.userEntity u "
            + "WHERE r.inttCd = :inttCd AND r.reservationDate >= :from AND r.reservationDate <= :end AND (r.reservationDate > :from "
            + "OR (r.reservationDate = :from AND r.reservationId > :after)) ORDER BY r.reservationDate, r.reservationId")
    List<ReservationExportRow> findExportRowsByPeriod(@Param("inttCd") String inttCd, @Param("from") LocalDateTime from,
            @Param("end") LocalDateTime end, @Param("after") Long after, Limit limit);

    @Query("SELECT r FROM Reservation r WHERE r.inttCd = :inttCd")
    Page<ReservationEntity> findAllByInttCd(@Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT COUNT(r) > 0 FROM Reservation r WHERE r.patientEntity.patientNo.value = :patientNo AND r.reservationDate = :date "
            + "AND r.inttCd = :inttCd AND r.reservationId <> :exceptId "
            + "AND r.reservationStatus <> com.sleekydz86.emrclinical.types.ReservationStatus.CANCELLED")
    boolean existsActiveAt(@Param("patientNo") Long patientNo, @Param("date") LocalDateTime date,
                           @Param("inttCd") String inttCd, @Param("exceptId") Long exceptId);

    Page<ReservationEntity> findAll(Pageable pageable);
    List<ReservationEntity> findAllByOrderByReservationDateAsc();


    @Deprecated
    List<ReservationEntity> findByReservationYn(String reservationYn);
}

