package com.sleekydz86.finance.payment.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.finance.payment.dto.OpenPaymentCounts;
import com.sleekydz86.finance.payment.dto.PaymentExportRow;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRepository extends BaseRepository<PaymentEntity, Long> {

    @Query("SELECT p FROM Payment p LEFT JOIN FETCH p.patientEntity LEFT JOIN FETCH p.treatmentEntity WHERE p.treatmentEntity.treatmentId = :treatmentId")
    Optional<PaymentEntity> findByTreatmentEntity_TreatmentId(@Param("treatmentId") Long treatmentId);

    @Query("SELECT COUNT(p) > 0 FROM Payment p WHERE p.inttCd = :inttCd AND p.approvalNumber = :approvalNumber "
            + "AND p.paymentMethod = :method AND p.approvalDate >= :from AND p.approvalDate < :to")
    boolean existsApproval(@Param("inttCd") String inttCd, @Param("approvalNumber") String approvalNumber,
                           @Param("method") com.sleekydz86.finance.type.PaymentMethod method,
                           @Param("from") java.time.LocalDateTime from, @Param("to") java.time.LocalDateTime to);

    @Query("SELECT p FROM Payment p LEFT JOIN FETCH p.patientEntity LEFT JOIN FETCH p.treatmentEntity WHERE p.paymentId = :paymentId AND p.inttCd = :inttCd")
    Optional<PaymentEntity> findDetailByIdAndInttCd(@Param("paymentId") Long paymentId, @Param("inttCd") String inttCd);

    @Query("SELECT p.paymentId FROM Payment p WHERE p.treatmentEntity.treatmentId = :treatmentId AND p.inttCd = :inttCd ORDER BY p.paymentId")
    List<Long> findIdsOfTreatment(@Param("treatmentId") Long treatmentId, @Param("inttCd") String inttCd);

    @Query("SELECT p.treatmentEntity.treatmentId FROM Payment p WHERE p.paymentId = :paymentId AND p.inttCd = :inttCd")
    Optional<Long> findTreatmentId(@Param("paymentId") Long paymentId, @Param("inttCd") String inttCd);

    @Query("SELECT p FROM Payment p LEFT JOIN FETCH p.patientEntity LEFT JOIN FETCH p.treatmentEntity "
            + "WHERE p.treatmentEntity.treatmentId = :treatmentId AND p.inttCd = :inttCd")
    Optional<PaymentEntity> findByTreatmentIdAndInttCd(@Param("treatmentId") Long treatmentId, @Param("inttCd") String inttCd);

    @Query("SELECT p FROM Payment p WHERE p.patientEntity.patientNo.value = :patientNo AND p.inttCd = :inttCd")
    List<PaymentEntity> findByPatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd);

    @Query("SELECT p FROM Payment p WHERE p.patientEntity.patientNo.value = :patientNo AND p.inttCd = :inttCd")
    Page<PaymentEntity> findByPatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT p FROM Payment p WHERE p.paymentStatus = :status AND p.inttCd = :inttCd")
    List<PaymentEntity> findByStatusAndInttCd(@Param("status") PaymentStatus status, @Param("inttCd") String inttCd);

    @Query("SELECT p FROM Payment p WHERE p.paymentStatus = :status AND p.inttCd = :inttCd")
    Page<PaymentEntity> findByStatusAndInttCd(@Param("status") PaymentStatus status, @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT p FROM Payment p WHERE p.paymentStatus IN :statuses AND p.inttCd = :inttCd "
            + "AND ((:undecided = true AND (p.paymentSelfPay.value IS NULL OR p.paymentRemainMoney.value IS NULL)) "
            + "OR (:undecided = false AND p.paymentSelfPay.value IS NOT NULL AND p.paymentRemainMoney.value IS NOT NULL))")
    Page<PaymentEntity> findOpenByAmountUndecided(@Param("statuses") List<PaymentStatus> statuses, @Param("inttCd") String inttCd,
            @Param("undecided") boolean undecided, Pageable pageable);

    @Query("SELECT new com.sleekydz86.finance.payment.dto.OpenPaymentCounts("
            + "COUNT(CASE WHEN p.paymentStatus = com.sleekydz86.finance.type.PaymentStatus.UNPAID "
            + "AND p.paymentSelfPay.value IS NOT NULL AND p.paymentRemainMoney.value IS NOT NULL THEN 1 END), "
            + "COUNT(CASE WHEN p.paymentStatus = com.sleekydz86.finance.type.PaymentStatus.PARTIAL "
            + "AND p.paymentSelfPay.value IS NOT NULL AND p.paymentRemainMoney.value IS NOT NULL THEN 1 END), "
            + "COUNT(CASE WHEN p.paymentSelfPay.value IS NULL OR p.paymentRemainMoney.value IS NULL THEN 1 END)) "
            + "FROM Payment p WHERE p.inttCd = :inttCd AND p.paymentStatus IN "
            + "(com.sleekydz86.finance.type.PaymentStatus.UNPAID, com.sleekydz86.finance.type.PaymentStatus.PARTIAL)")
    OpenPaymentCounts countOpenByInttCd(@Param("inttCd") String inttCd);

    @Query("SELECT p FROM Payment p WHERE p.paymentDate >= :start AND p.paymentDate <= :end AND p.inttCd = :inttCd")
    List<PaymentEntity> findByPeriodAndInttCd(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
            @Param("inttCd") String inttCd);

    @Query("SELECT p FROM Payment p WHERE p.inttCd = :inttCd")
    List<PaymentEntity> findAllByInttCd(@Param("inttCd") String inttCd);

    @Query("SELECT pt FROM Payment p JOIN p.patientEntity pt WHERE p.paymentId IN :paymentIds")
    List<PatientEntity> loadPatients(@Param("paymentIds") List<Long> paymentIds);

    @Query("SELECT new com.sleekydz86.finance.payment.dto.PaymentExportRow(p.paymentId, pt.patientNo, pt.patientName, "
            + "p.treatmentEntity.treatmentId, p.paymentStatus, p.paymentTotalAmount, p.paymentSelfPay, p.paymentInsuranceMoney, "
            + "p.paymentCurrentMoney, p.paymentRemainMoney, p.paymentMethod, p.paymentDate) "
            + "FROM Payment p LEFT JOIN p.patientEntity pt WHERE p.inttCd = :inttCd AND (:status IS NULL OR p.paymentStatus = :status) "
            + "AND p.paymentId > :after ORDER BY p.paymentId")
    List<PaymentExportRow> findExportRows(@Param("inttCd") String inttCd, @Param("status") PaymentStatus status,
            @Param("after") Long after, Limit limit);

    @Query("SELECT new com.sleekydz86.finance.payment.dto.PaymentExportRow(p.paymentId, pt.patientNo, pt.patientName, "
            + "p.treatmentEntity.treatmentId, p.paymentStatus, p.paymentTotalAmount, p.paymentSelfPay, p.paymentInsuranceMoney, "
            + "p.paymentCurrentMoney, p.paymentRemainMoney, p.paymentMethod, p.paymentDate) "
            + "FROM Payment p LEFT JOIN p.patientEntity pt WHERE p.inttCd = :inttCd AND (:status IS NULL OR p.paymentStatus = :status) "
            + "AND p.paymentDate >= :from AND p.paymentDate <= :end AND (p.paymentDate > :from "
            + "OR (p.paymentDate = :from AND p.paymentId > :after)) ORDER BY p.paymentDate, p.paymentId")
    List<PaymentExportRow> findExportRowsByPeriod(@Param("inttCd") String inttCd, @Param("status") PaymentStatus status,
            @Param("from") LocalDateTime from, @Param("end") LocalDateTime end, @Param("after") Long after, Limit limit);

    @Query(value = "SELECT treatment_id FROM treatments WHERE treatment_id = :treatmentId FOR UPDATE", nativeQuery = true)
    Optional<Long> lockTreatment(@Param("treatmentId") Long treatmentId);

    @Query("SELECT p.paymentId AS paymentId, p.inttCd AS institutionCode FROM Payment p WHERE p.treatmentEntity.treatmentId = :treatmentId "
            + "AND p.paymentStatus IN (com.sleekydz86.finance.type.PaymentStatus.UNPAID, com.sleekydz86.finance.type.PaymentStatus.PARTIAL, "
            + "com.sleekydz86.finance.type.PaymentStatus.PAID)")
    Optional<PaymentKey> findOpenPaymentKey(@Param("treatmentId") Long treatmentId);

    interface PaymentKey {

        Long getPaymentId();

        String getInstitutionCode();
    }

    @Query("SELECT p FROM Payment p WHERE p.paymentId = :paymentId AND p.inttCd = :inttCd")
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<PaymentEntity> findByIdAndInttCdForUpdate(@Param("paymentId") Long paymentId, @Param("inttCd") String inttCd);

    @Query("SELECT p FROM Payment p WHERE p.patientEntity.patientNo.value = :patientNo")
    List<PaymentEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo);

    List<PaymentEntity> findByPaymentStatus(PaymentStatus status);

    List<PaymentEntity> findByPaymentMethod(PaymentMethod method);

    List<PaymentEntity> findByPaymentDateBetween(LocalDateTime start, LocalDateTime end);

    @Query("SELECT p FROM Payment p WHERE p.paymentDate >= :start AND p.paymentDate < :end")
    List<PaymentEntity> findByPaymentDateRange(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    default List<PaymentEntity> findByPaymentDate(LocalDate date) {
        return findByPaymentDateRange(date.atStartOfDay(), date.plusDays(1).atStartOfDay());
    }

    Optional<PaymentEntity> findByTreatmentEntity_TreatmentIdAndPaymentStatus(Long treatmentId, PaymentStatus status);

    Page<PaymentEntity> findAll(Pageable pageable);

    Page<PaymentEntity> findByInttCd(String inttCd, Pageable pageable);

    @Query("SELECT p FROM Payment p WHERE p.patientEntity.patientNo.value = :patientNo")
    Page<PaymentEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo, Pageable pageable);

    Page<PaymentEntity> findByPaymentStatus(PaymentStatus status, Pageable pageable);

    Page<PaymentEntity> findByPaymentDateBetween(LocalDateTime start, LocalDateTime end, Pageable pageable);

    List<PaymentEntity> findAllByOrderByPaymentDateDesc();

    default List<PaymentEntity> findTodayPayments() {
        return findByPaymentDate(LocalDate.now());
    }

    @Query("SELECT COUNT(p), SUM(p.paymentTotalAmount.value), SUM(p.paymentCurrentMoney.value) " +
            "FROM Payment p WHERE p.paymentDate BETWEEN :start AND :end")
    Object[] getPaymentStatisticsByDateRange(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("SELECT SUM(p.paymentRemainMoney.value) FROM Payment p " +
            "WHERE p.patientEntity.patientNo.value = :patientNo AND p.paymentStatus IN :statuses")
    Long getUnpaidAmountByPatientNo(@Param("patientNo") Long patientNo,
                                    @Param("statuses") List<PaymentStatus> statuses);

    @Query("SELECT CASE WHEN COUNT(p) > 0 THEN true ELSE false END " +
            "FROM Payment p WHERE p.treatmentEntity.treatmentId = :treatmentId " +
            "AND p.paymentStatus = :status")
    boolean existsByTreatmentIdAndStatus(@Param("treatmentId") Long treatmentId,
                                         @Param("status") PaymentStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Payment p set p.paymentStatus = :paidStatus, p.paymentMethod = :method, "
            + "p.approvalNumber = :approvalNumber, p.cardCompany = :cardCompany, "
            + "p.paymentDate = :paidAt, p.approvalDate = :paidAt, "
            + "p.paymentCurrentMoney.value = p.paymentSelfPay.value, "
            + "p.paymentRemainMoney.value = 0, p.receivedChecked = true, p.completionNotifiedAt = coalesce(p.completionNotifiedAt, :paidAt) "
            + "where p.paymentId = :paymentId and p.inttCd = :inttCd and p.paymentStatus in :openStatuses "
            + "and p.paymentSelfPay.value = :confirmedSelfPay and p.paymentRemainMoney.value = :confirmedRemainMoney")
    int markPaidIfOpen(
            @Param("paymentId") Long paymentId,
            @Param("paidStatus") PaymentStatus paidStatus,
            @Param("method") PaymentMethod method,
            @Param("approvalNumber") String approvalNumber,
            @Param("cardCompany") String cardCompany,
            @Param("paidAt") LocalDateTime paidAt,
            @Param("openStatuses") List<PaymentStatus> openStatuses,
            @Param("inttCd") String inttCd,
            @Param("confirmedSelfPay") Long confirmedSelfPay,
            @Param("confirmedRemainMoney") Long confirmedRemainMoney);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Payment p set p.paymentStatus = :cancelledStatus, p.cancelReason = :reason "
            + "where p.paymentId = :paymentId and p.paymentStatus = :unpaidStatus")
    int markCancelledIfUnpaid(
            @Param("paymentId") Long paymentId,
            @Param("cancelledStatus") PaymentStatus cancelledStatus,
            @Param("reason") String reason,
            @Param("unpaidStatus") PaymentStatus unpaidStatus);
}

