package com.sleekydz86.finance.payment.dto;

import com.sleekydz86.finance.type.PaymentStatus;

public record CoverageConfirmResponse(Long paymentId, boolean amountDecided, String message, PaymentStatus paymentStatus,
                                      Long paymentTotalAmount, Long paymentSelfPay, Long paymentCurrentMoney, Long paymentRemainMoney) {
}
