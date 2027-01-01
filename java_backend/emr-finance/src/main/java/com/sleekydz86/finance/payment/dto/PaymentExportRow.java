package com.sleekydz86.finance.payment.dto;

import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.type.PaymentStatus;

import java.time.LocalDateTime;

public record PaymentExportRow(Long paymentId, PatientNumber patientNo, String patientName, Long treatmentId,
                               PaymentStatus status, Money totalAmount, Money selfPay, Money insuranceMoney,
                               Money currentMoney, Money remainMoney, PaymentMethod method, LocalDateTime paymentDate) {
}
