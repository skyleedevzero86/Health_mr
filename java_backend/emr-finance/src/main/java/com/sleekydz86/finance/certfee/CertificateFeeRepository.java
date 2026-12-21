package com.sleekydz86.finance.certfee;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Optional;

public interface CertificateFeeRepository extends JpaRepository<CertificateFeeEntity, Long> {

    @Query("SELECT f FROM CertificateFee f WHERE f.feeId = :feeId AND f.inttCd = :inttCd")
    Optional<CertificateFeeEntity> findByIdAndInttCd(@Param("feeId") Long feeId, @Param("inttCd") String inttCd);

    @Query("SELECT f FROM CertificateFee f WHERE f.inttCd = :inttCd AND f.docType = :docType AND f.certificateId = :certificateId "
            + "AND f.feeId = (SELECT MAX(f2.feeId) FROM CertificateFee f2 WHERE f2.inttCd = f.inttCd AND f2.docType = f.docType AND f2.certificateId = f.certificateId)")
    Optional<CertificateFeeEntity> findByCertificate(@Param("inttCd") String inttCd, @Param("docType") String docType,
                                                     @Param("certificateId") Long certificateId);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT f FROM CertificateFee f WHERE f.inttCd = :inttCd AND f.docType = :docType AND f.certificateId = :certificateId "
            + "AND f.feeId = (SELECT MAX(f2.feeId) FROM CertificateFee f2 WHERE f2.inttCd = f.inttCd AND f2.docType = f.docType AND f2.certificateId = f.certificateId)")
    Optional<CertificateFeeEntity> findByCertificateForShare(@Param("inttCd") String inttCd,
                                                             @Param("docType") String docType,
                                                             @Param("certificateId") Long certificateId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM CertificateFee f WHERE f.inttCd = :inttCd AND f.docType = :docType AND f.certificateId = :certificateId "
            + "AND f.feeId = (SELECT MAX(f2.feeId) FROM CertificateFee f2 WHERE f2.inttCd = f.inttCd AND f2.docType = f.docType AND f2.certificateId = f.certificateId)")
    Optional<CertificateFeeEntity> findByCertificateForUpdate(@Param("inttCd") String inttCd,
                                                             @Param("docType") String docType,
                                                             @Param("certificateId") Long certificateId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CertificateFee f SET f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.PAID, "
            + "f.paymentMethod = :method, f.approvalNumber = :approval, f.approvalKey = :approvalKey, "
            + "f.paidAmount = :paidAmount, f.paymentSource = :source, f.verificationStatus = :verification, "
            + "f.paidBy = :by, f.paidAt = :now, f.version = f.version + 1 "
            + "WHERE f.feeId = :feeId AND f.inttCd = :inttCd AND f.version = :version "
            + "AND f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.UNPAID")
    int markPaid(@Param("feeId") Long feeId, @Param("inttCd") String inttCd, @Param("version") Long version,
                 @Param("method") com.sleekydz86.finance.type.PaymentMethod method,
                 @Param("approval") String approval, @Param("approvalKey") String approvalKey,
                 @Param("paidAmount") Long paidAmount, @Param("source") String source,
                 @Param("verification") String verification, @Param("by") Long by, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CertificateFee f SET f.refundRequired = true, f.refundRequiredAt = :now, f.refundRequiredReason = :reason "
            + "WHERE f.inttCd = :inttCd AND f.docType = :docType AND f.certificateId = :certificateId "
            + "AND f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.PAID AND f.refundRequired = false")
    int markRefundRequiredByCertificate(@Param("inttCd") String inttCd, @Param("docType") String docType,
                                        @Param("certificateId") Long certificateId, @Param("now") LocalDateTime now,
                                        @Param("reason") String reason);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CertificateFee f SET f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.CANCELLED, "
            + "f.activeKey = NULL, f.closedBy = :by, f.closedAt = :now, f.closeReason = :reason, f.version = f.version + 1 "
            + "WHERE f.feeId = :feeId AND f.inttCd = :inttCd AND f.version = :version "
            + "AND f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.UNPAID")
    int cancelUnpaid(@Param("feeId") Long feeId, @Param("inttCd") String inttCd, @Param("version") Long version,
                     @Param("by") Long by, @Param("now") LocalDateTime now, @Param("reason") String reason);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CertificateFee f SET f.refundRequired = true, f.refundRequiredAt = :now, f.refundRequiredReason = :reason "
            + "WHERE f.feeId = :feeId AND f.inttCd = :inttCd "
            + "AND f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.PAID AND f.refundRequired = false")
    int markRefundRequiredById(@Param("feeId") Long feeId, @Param("inttCd") String inttCd,
                               @Param("now") LocalDateTime now, @Param("reason") String reason);

    @Query("SELECT f.feeId FROM CertificateFee f WHERE f.inttCd = :inttCd AND f.docType = :docType "
            + "AND f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.PAID AND f.refundRequired = false "
            + "AND f.certificateId IN (SELECT d.certificateId FROM DiagnosisCertificateEntity d "
            + "WHERE d.inttCd = :inttCd AND d.status = :revoked)")
    java.util.List<Long> findPaidUnflaggedForRevoked(@Param("inttCd") String inttCd, @Param("docType") String docType,
            @Param("revoked") com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity.CertificateStatus revoked);

    org.springframework.data.domain.Page<CertificateFeeEntity> findByInttCdAndStatusAndRefundRequiredTrueOrderByFeeIdAsc(
            String inttCd, CertificateFeeStatus status, org.springframework.data.domain.Pageable pageable);

    @Query("SELECT DISTINCT f.inttCd FROM CertificateFee f WHERE f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.PAID "
            + "AND f.refundRequired = false AND f.certificateId IN (SELECT d.certificateId FROM DiagnosisCertificateEntity d "
            + "WHERE d.inttCd = f.inttCd AND d.status = :revoked)")
    java.util.List<String> findInstitutionsWithUnflaggedPaid(
            @Param("revoked") com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity.CertificateStatus revoked);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CertificateFee f SET f.status = :to, f.closedBy = :by, f.closedAt = :now, f.closeReason = :reason, "
            + "f.version = f.version + 1 "
            + "WHERE f.feeId = :feeId AND f.inttCd = :inttCd AND f.version = :version AND f.status IN :from")
    int close(@Param("feeId") Long feeId, @Param("inttCd") String inttCd, @Param("version") Long version,
              @Param("from") Collection<CertificateFeeStatus> from, @Param("to") CertificateFeeStatus to,
              @Param("by") Long by, @Param("now") LocalDateTime now, @Param("reason") String reason);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CertificateFee f SET f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.CANCELLED, "
            + "f.activeKey = NULL, f.closedBy = :by, f.closedAt = :now, f.closeReason = :reason, f.version = f.version + 1 "
            + "WHERE f.inttCd = :inttCd AND f.docType = :docType AND f.certificateId = :certificateId "
            + "AND f.status = com.sleekydz86.finance.certfee.CertificateFeeStatus.UNPAID")
    int cancelUnpaidByCertificate(@Param("inttCd") String inttCd, @Param("docType") String docType,
                                  @Param("certificateId") Long certificateId, @Param("by") Long by,
                                  @Param("now") LocalDateTime now, @Param("reason") String reason);
}
