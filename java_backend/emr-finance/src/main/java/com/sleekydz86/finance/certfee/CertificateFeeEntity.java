package com.sleekydz86.finance.certfee;

import com.sleekydz86.finance.type.PaymentMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "CertificateFee")
@Table(name = "certificate_fee", uniqueConstraints = {
        @UniqueConstraint(name = "uk_certificate_fee_active", columnNames = {"active_key"}),
        @UniqueConstraint(name = "uk_certificate_fee_approval", columnNames = {"approval_key"})},
        indexes = {
                @Index(name = "idx_certificate_fee_certificate", columnList = "intt_cd, doc_type, certificate_id"),
                @Index(name = "idx_certificate_fee_patient", columnList = "intt_cd, patient_no"),
                @Index(name = "idx_certificate_fee_refund", columnList = "intt_cd, status, refund_required")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CertificateFeeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "fee_id")
    private Long feeId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "doc_type", nullable = false, length = 30)
    private String docType;

    @Column(name = "certificate_id", nullable = false)
    private Long certificateId;

    @Column(name = "certificate_number", nullable = false, length = 40)
    private String certificateNumber;

    @Column(name = "patient_no", nullable = false)
    private Long patientNo;

    @Column(name = "billed_amount", nullable = false)
    private Long billedAmount;

    @Column(name = "policy_version", nullable = false, length = 40)
    private String policyVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CertificateFeeStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 20)
    private PaymentMethod paymentMethod;

    @Column(name = "approval_number", length = 40)
    private String approvalNumber;

    @Column(name = "active_key", length = 80)
    private String activeKey;

    @Column(name = "paid_amount")
    private Long paidAmount;

    @Column(name = "payment_source", length = 20)
    private String paymentSource;

    @Column(name = "verification_status", length = 30)
    private String verificationStatus;

    @Column(name = "approval_key", length = 120)
    private String approvalKey;

    @Column(name = "refund_required", nullable = false)
    private boolean refundRequired;

    @Column(name = "refund_required_at")
    private LocalDateTime refundRequiredAt;

    @Column(name = "refund_required_reason", length = 200)
    private String refundRequiredReason;

    @Column(name = "paid_by")
    private Long paidBy;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "closed_by")
    private Long closedBy;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Column(name = "close_reason", length = 200)
    private String closeReason;

    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public static CertificateFeeEntity bill(String inttCd, String docType, Long certificateId, String certificateNumber,
                                            Long patientNo, long billedAmount, String policyVersion, Long createdBy,
                                            LocalDateTime now) {
        if (inttCd == null || inttCd.isBlank()) {
            throw new IllegalArgumentException("기관 정보 없이는 수수료를 청구할 수 없습니다.");
        }
        if (billedAmount <= 0) {
            throw new IllegalArgumentException("청구 금액은 0보다 커야 합니다.");
        }
        CertificateFeeEntity fee = new CertificateFeeEntity();
        fee.inttCd = inttCd;
        fee.docType = docType;
        fee.certificateId = certificateId;
        fee.certificateNumber = certificateNumber;
        fee.patientNo = patientNo;
        fee.billedAmount = billedAmount;
        fee.policyVersion = policyVersion;
        fee.status = CertificateFeeStatus.UNPAID;
        fee.activeKey = inttCd + ":" + docType + ":" + certificateId;
        fee.version = 0L;
        fee.createdBy = createdBy;
        fee.createdAt = now;
        return fee;
    }

    public static final String SOURCE_MANUAL_ENTRY = "MANUAL_ENTRY";
    public static final String VERIFICATION_EXTERNAL_NOT_LINKED = "EXTERNAL_NOT_LINKED";

    public boolean isSettled() {
        return status == CertificateFeeStatus.PAID || status == CertificateFeeStatus.WAIVED;
    }
}
