package com.sleekydz86.finance.parking;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ParkingPassRepository extends JpaRepository<ParkingPassEntity, Long> {

    @Query("SELECT p FROM ParkingPass p WHERE p.passId = :passId AND p.inttCd = :inttCd")
    Optional<ParkingPassEntity> findByIdAndInttCd(@Param("passId") Long passId, @Param("inttCd") String inttCd);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM ParkingPass p WHERE p.passId = :passId AND p.inttCd = :inttCd")
    Optional<ParkingPassEntity> findByIdAndInttCdForUpdate(@Param("passId") Long passId, @Param("inttCd") String inttCd);

    @Query("SELECT p.certificateId FROM ParkingPass p WHERE p.passId = :passId AND p.inttCd = :inttCd")
    Optional<Long> findCertificateId(@Param("passId") Long passId, @Param("inttCd") String inttCd);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM ParkingPass p WHERE p.inttCd = :inttCd AND p.certificateId = :certificateId")
    List<ParkingPassEntity> findByCertificateForUpdate(@Param("inttCd") String inttCd,
                                                       @Param("certificateId") Long certificateId);

    boolean existsBySourceOnceKey(String sourceOnceKey);

    boolean existsByActivePatientDayKey(String key);

    boolean existsByActiveVehicleDayKey(String key);

    Page<ParkingPassEntity> findByInttCdAndPassDateOrderByPassIdDesc(String inttCd, LocalDate passDate, Pageable pageable);

    @Query("SELECT p FROM ParkingPass p WHERE p.inttCd = :inttCd AND p.certificateId = :certificateId")
    List<ParkingPassEntity> findByCertificate(@Param("inttCd") String inttCd, @Param("certificateId") Long certificateId);

    @Query("SELECT p FROM ParkingPass p WHERE p.inttCd = :inttCd AND p.status = com.sleekydz86.finance.parking.ParkingPassStatus.ISSUED")
    List<ParkingPassEntity> findIssued(@Param("inttCd") String inttCd);

    @Query("SELECT DISTINCT p.inttCd FROM ParkingPass p WHERE p.status = com.sleekydz86.finance.parking.ParkingPassStatus.ISSUED")
    List<String> findInstitutionsWithIssued();

    @Query("SELECT p FROM ParkingPass p WHERE p.status <> com.sleekydz86.finance.parking.ParkingPassStatus.ISSUED "
            + "AND p.closedAt < :cutoff AND p.vehicleNoHmac IS NOT NULL ORDER BY p.passId")
    List<ParkingPassEntity> findPurgeCandidates(@Param("cutoff") LocalDateTime cutoff, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ParkingPass p SET p.status = com.sleekydz86.finance.parking.ParkingPassStatus.USED, "
            + "p.usedBy = :by, p.usedAt = :now, p.closedAt = :now, p.version = p.version + 1 "
            + "WHERE p.passId = :passId AND p.inttCd = :inttCd AND p.version = :version "
            + "AND p.status = com.sleekydz86.finance.parking.ParkingPassStatus.ISSUED AND p.validUntil > :now")
    int markUsed(@Param("passId") Long passId, @Param("inttCd") String inttCd, @Param("version") Long version,
                 @Param("by") Long by, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ParkingPass p SET p.status = com.sleekydz86.finance.parking.ParkingPassStatus.CANCELLED, "
            + "p.activePatientDayKey = NULL, p.activeVehicleDayKey = NULL, p.cancelledBy = :by, p.cancelledAt = :now, "
            + "p.cancelReason = :reason, p.closedAt = :now, p.version = p.version + 1 "
            + "WHERE p.passId = :passId AND p.inttCd = :inttCd AND p.version = :version "
            + "AND p.status = com.sleekydz86.finance.parking.ParkingPassStatus.ISSUED")
    int cancel(@Param("passId") Long passId, @Param("inttCd") String inttCd, @Param("version") Long version,
               @Param("by") Long by, @Param("now") LocalDateTime now, @Param("reason") String reason);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ParkingPass p SET p.status = com.sleekydz86.finance.parking.ParkingPassStatus.CANCELLED, "
            + "p.activePatientDayKey = NULL, p.activeVehicleDayKey = NULL, p.cancelledAt = :now, "
            + "p.cancelReason = :reason, p.closedAt = :now, p.version = p.version + 1 "
            + "WHERE p.passId = :passId AND p.inttCd = :inttCd "
            + "AND p.status = com.sleekydz86.finance.parking.ParkingPassStatus.ISSUED")
    int cancelIssued(@Param("passId") Long passId, @Param("inttCd") String inttCd, @Param("now") LocalDateTime now,
                     @Param("reason") String reason);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ParkingPass p SET p.status = com.sleekydz86.finance.parking.ParkingPassStatus.EXPIRED, "
            + "p.activePatientDayKey = NULL, p.activeVehicleDayKey = NULL, p.closedAt = :now, p.version = p.version + 1 "
            + "WHERE p.passId = :passId AND p.inttCd = :inttCd "
            + "AND p.status = com.sleekydz86.finance.parking.ParkingPassStatus.ISSUED AND p.validUntil <= :now")
    int expireOne(@Param("passId") Long passId, @Param("inttCd") String inttCd, @Param("now") LocalDateTime now);

}
