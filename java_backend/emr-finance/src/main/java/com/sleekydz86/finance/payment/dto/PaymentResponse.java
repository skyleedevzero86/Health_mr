package com.sleekydz86.finance.payment.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class PaymentResponse {

    private Long paymentId;
    private Long treatmentId;
    private Long patientNo;
    private PaymentStatus paymentStatus;
    private Long paymentTotalAmount;
    private Long paymentSelfPay;
    private Long paymentInsuranceMoney;
    private Long paymentCurrentMoney;
    private Long paymentAmount;
    private Long paymentRemainMoney;
    private PaymentMethod paymentMethod;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime paymentDate;

    private String approvalNumber;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime approvalDate;

    private String cardCompany;
    private boolean alreadyProcessed;
    private boolean amountCheckRequired;

    @Schema(description = "받은 금액이 확인되지 않은 채 환불되어 영수증이나 환불 내역서를 줄 수 없는 수납인지")
    private boolean refundCheckRequired;
    private long refundDueAmount;
    private long refundableAmount;

    public static PaymentResponse from(PaymentEntity entity) {
        return from(entity, false);
    }

    public static PaymentResponse from(PaymentEntity entity, boolean alreadyProcessed) {
        PaymentResponse response = new PaymentResponse();
        response.setPaymentId(entity.getPaymentId());
        response.setTreatmentId(entity.getTreatmentEntity().getTreatmentId());
        if (entity.getPatientEntity() != null) {
            response.setPatientNo(entity.getPatientEntity().getPatientNoValue());
        }
        response.setPaymentStatus(entity.getPaymentStatus());
        response.setPaymentTotalAmount(entity.getPaymentTotalAmountValue());
        response.setPaymentSelfPay(entity.getPaymentSelfPayValue());
        response.setPaymentInsuranceMoney(entity.getPaymentInsuranceMoneyValue());
        response.setPaymentCurrentMoney(entity.getPaymentCurrentMoneyValue());
        response.setPaymentAmount(entity.getPaymentAmountValue());
        response.setPaymentRemainMoney(entity.getPaymentRemainMoneyValue());
        response.setPaymentMethod(entity.getPaymentMethod());
        response.setPaymentDate(entity.getPaymentDate());
        response.setApprovalNumber(entity.getApprovalNumber());
        response.setApprovalDate(entity.getApprovalDate());
        response.setCardCompany(entity.getCardCompany());
        response.setAlreadyProcessed(alreadyProcessed);
        response.setAmountCheckRequired(entity.isAmountCheckRequired());
        response.setRefundCheckRequired(entity.isRefundCheckRequired());
        response.setRefundDueAmount(entity.getRefundDueAmount());
        response.setRefundableAmount(entity.getRefundableAmount());
        return response;
    }
}

