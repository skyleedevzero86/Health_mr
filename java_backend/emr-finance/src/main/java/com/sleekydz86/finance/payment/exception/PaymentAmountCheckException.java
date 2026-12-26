package com.sleekydz86.finance.payment.exception;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.type.PaymentStatus;
import lombok.Getter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
public class PaymentAmountCheckException extends BaseException {

    public static final String CODE = "PAYMENT_AMOUNT_CHECK_REQUIRED";

    private final Map<String, Object> amounts = new LinkedHashMap<>();

    public PaymentAmountCheckException(String reason, PaymentStatus status, Money total, Money selfPay, Money received, Money remain) {
        super(ErrorCode.DUPLICATE_ERROR, reason + " 본인부담은 " + selfPay + "이고 받을 금액은 " + remain
                + "입니다. 금액을 확인한 뒤 다시 수납해 주세요.");
        amounts.put("paymentStatus", status);
        amounts.put("paymentTotalAmount", valueOf(total));
        amounts.put("paymentSelfPay", valueOf(selfPay));
        amounts.put("paymentCurrentMoney", valueOf(received));
        amounts.put("paymentRemainMoney", valueOf(remain));
    }

    private static Long valueOf(Money money) {
        return money != null ? money.getValue() : null;
    }
}
