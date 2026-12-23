package com.sleekydz86.emrclinical.reservation.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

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

    @Query("SELECT r FROM Reservation r WHERE r.reservationDate BETWEEN :start AND :end AND r.inttCd = :inttCd ORDER BY r.reservationDate ASC")
    List<ReservationEntity> findByPeriodAndInttCd(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("inttCd") String inttCd);

    @Query("SELECT COUNT(r) FROM Reservation r WHERE r.reservationDate BETWEEN :start AND :end AND r.inttCd = :inttCd "
            + "AND r.reservationStatus <> :excluded")
    long countByPeriodAndInttCd(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                                @Param("inttCd") String inttCd, @Param("excluded") ReservationStatus excluded);

    @Query("SELECT r FROM Reservation r WHERE r.reservationStatus = :status AND r.inttCd = :inttCd")
    Page<ReservationEntity> findByStatusAndInttCd(@Param("status") ReservationStatus status, @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT r FROM Reservation r WHERE r.userEntity.id = :doctorId AND r.inttCd = :inttCd")
    List<ReservationEntity> findByDoctorIdAndInttCd(@Param("doctorId") Long doctorId, @Param("inttCd") String inttCd);

    @Query("SELECT r FROM Reservation r WHERE r.inttCd = :inttCd")
    Page<ReservationEntity> findAllByInttCd(@Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT COUNT(r) > 0 FROM Reservation r WHERE r.patientEntity.patientNo.value = :patientNo AND r.reservationDate = :date")
    boolean existsByPatientEntity_PatientNoAndReservationDate(@Param("patientNo") Long patientNo, @Param("date") LocalDateTime date);
    Page<ReservationEntity> findAll(Pageable pageable);
    List<ReservationEntity> findAllByOrderByReservationDateAsc();


    @Deprecated
    List<ReservationEntity> findByReservationYn(String reservationYn);
}

