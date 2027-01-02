package com.sleekydz86.finance.payment.exception;

import com.sleekydz86.core.common.exception.custom.BusinessException;

public class PaymentAmountOutdatedException extends BusinessException {

    public PaymentAmountOutdatedException() {
        super("진료비가 바뀌었는데 수납 금액에 아직 반영되지 않아 수납하지 않았습니다. 수납 번호를 시스템 관리자에게 알려 주세요.");
    }
}
