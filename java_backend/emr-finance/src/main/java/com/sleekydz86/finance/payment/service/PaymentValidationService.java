package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.exception.PaymentAmountCheckException;
import com.sleekydz86.finance.type.PaymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PaymentValidationService {

    public void validatePaymentAmount(Long paymentAmount, Long totalAmount) {
        if (paymentAmount == null || paymentAmount < 0) {
            throw new ValidationException("결제 금액은 0 이상이어야 합니다.");
        }

        if (paymentAmount > totalAmount) {
            throw new ValidationException("결제 금액은 총 금액을 초과할 수 없습니다.");
        }
    }

    public void validatePaymentStatus(PaymentEntity payment, PaymentStatus... allowedStatuses) {
        PaymentStatus currentStatus = payment.getPaymentStatus();

        for (PaymentStatus allowedStatus : allowedStatuses) {
            if (currentStatus == allowedStatus) {
                return;
            }
        }

        throw new BusinessException("결제 상태가 올바르지 않습니다. 현재 상태: " + currentStatus);
    }

    public void validateTreatmentStatus(TreatmentEntity treatment) {
        if (treatment.getTreatmentStatus() != TreatmentStatus.COMPLETED) {
            throw new BusinessException("진료 완료된 경우에만 결제할 수 있습니다. 현재 상태: " + treatment.getTreatmentStatus());
        }
    }

    public void validateNotPaid(PaymentEntity payment) {
        if (payment.getPaymentStatus() == PaymentStatus.PAID) {
            throw new BusinessException("완납된 결제는 수정할 수 없습니다.");
        }
    }

    public void validateConfirmedAmount(PaymentEntity payment, Long confirmedSelfPay, Long confirmedRemainMoney) {
        if (!payment.isUnpaid() && !payment.isPartial()) {
            return;
        }
        Long selfPay = payment.getPaymentSelfPayValue();
        Long remainMoney = payment.getPaymentRemainMoneyValue();
        if (selfPay == null || remainMoney == null) {
            throw new BusinessException("본인부담금이 정해지지 않아 수납할 수 없습니다. 자격 확인을 기다리는 기록이 없어 다시 시도해도 풀리지 않습니다. "
                    + "수납 번호를 시스템 관리자에게 알려 주세요.");
        }
        if (selfPay.equals(confirmedSelfPay) && remainMoney.equals(confirmedRemainMoney)) {
            return;
        }
        String reason = confirmedSelfPay == null || confirmedRemainMoney == null
                ? "화면에서 확인한 금액이 없어 수납하지 않았습니다."
                : "화면에서 확인한 금액과 지금 금액이 달라 수납하지 않았습니다.";
        throw new PaymentAmountCheckException(reason, payment.getPaymentStatus(), payment.getPaymentTotalAmount(),
                payment.getPaymentSelfPay(), payment.getPaymentCurrentMoney(), payment.getPaymentRemainMoney());
    }

    public void validatePartialAmount(PaymentEntity payment, Long paymentAmount) {
        if ((payment.isUnpaid() || payment.isPartial())
                && (paymentAmount <= 0 || paymentAmount >= payment.getPaymentRemainMoneyValue())) {
            throw new ValidationException("이번에 받을 금액은 0원보다 크고 남은 금액 " + payment.getPaymentRemainMoney()
                    + "보다 작아야 합니다. 남은 금액을 모두 받으려면 수납 완료로 처리해 주세요.");
        }
    }

    public void validateRefundAmount(Long refundAmount, Long paidAmount) {
        if (refundAmount == null || refundAmount <= 0) {
            throw new ValidationException("환불 금액은 0 이상이어야 합니다.");
        }

        if (refundAmount > paidAmount) {
            throw new ValidationException("환불 금액은 결제 금액을 초과할 수 없습니다.");
        }
    }
}

