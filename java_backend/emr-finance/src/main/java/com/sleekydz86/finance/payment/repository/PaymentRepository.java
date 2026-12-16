package com.sleekydz86.finance.payment.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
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

    @Query("SELECT p FROM Payment p LEFT JOIN FETCH p.patientEntity LEFT JOIN FETCH p.treatmentEntity WHERE p.paymentId = :paymentId")
    Optional<PaymentEntity> findDetailById(@Param("paymentId") Long paymentId);

    @Query("SELECT p FROM Payment p WHERE p.paymentId = :paymentId")
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<PaymentEntity> findByIdForUpdate(@Param("paymentId") Long paymentId);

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
            + "p.paymentCurrentMoney.value = p.paymentTotalAmount.value, "
            + "p.paymentRemainMoney.value = 0 "
            + "where p.paymentId = :paymentId and p.paymentStatus in :openStatuses")
    int markPaidIfOpen(
            @Param("paymentId") Long paymentId,
            @Param("paidStatus") PaymentStatus paidStatus,
            @Param("method") PaymentMethod method,
            @Param("approvalNumber") String approvalNumber,
            @Param("cardCompany") String cardCompany,
            @Param("paidAt") LocalDateTime paidAt,
            @Param("openStatuses") List<PaymentStatus> openStatuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Payment p set p.paymentStatus = :cancelledStatus, p.cancelReason = :reason "
            + "where p.paymentId = :paymentId and p.paymentStatus = :unpaidStatus")
    int markCancelledIfUnpaid(
            @Param("paymentId") Long paymentId,
            @Param("cancelledStatus") PaymentStatus cancelledStatus,
            @Param("reason") String reason,
            @Param("unpaidStatus") PaymentStatus unpaidStatus);
}

