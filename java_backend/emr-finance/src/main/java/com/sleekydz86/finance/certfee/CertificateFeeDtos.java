package com.sleekydz86.finance.certfee;

import com.sleekydz86.finance.type.PaymentMethod;

import java.time.LocalDateTime;

public final class CertificateFeeDtos {

    private CertificateFeeDtos() {
    }

    public record BillRequest(Long certificateId) {
    }

    public record PayRequest(Long version, PaymentMethod paymentMethod, String approvalNumber, Long paidAmount) {
    }

    public record CloseRequest(Long version, String reason) {
    }

    public record FeeResponse(Long feeId, Long certificateId, String certificateNumber, Long patientNo,
                              Long billedAmount, String policyVersion, CertificateFeeStatus status,
                              PaymentMethod paymentMethod, Long paidAmount, String paymentSource,
                              String verificationStatus, boolean refundRequired, LocalDateTime refundRequiredAt,
                              Long version, LocalDateTime createdAt, LocalDateTime paidAt, LocalDateTime closedAt) {

        public static FeeResponse of(CertificateFeeEntity fee) {
            return new FeeResponse(fee.getFeeId(), fee.getCertificateId(), fee.getCertificateNumber(),
                    fee.getPatientNo(), fee.getBilledAmount(), fee.getPolicyVersion(), fee.getStatus(),
                    fee.getPaymentMethod(), fee.getPaidAmount(), fee.getPaymentSource(), fee.getVerificationStatus(),
                    fee.isRefundRequired(), fee.getRefundRequiredAt(), fee.getVersion(), fee.getCreatedAt(),
                    fee.getPaidAt(), fee.getClosedAt());
        }
    }
}
