package com.sleekydz86.finance.payment.exception;

import com.sleekydz86.core.common.exception.custom.BusinessException;

public class PaymentCoverageUnknownException extends BusinessException {

    public static final String MESSAGE = "급여 구분이 정해지지 않은 진료비가 있어 본인부담금을 정하지 못했습니다. "
            + "수납 정책 관리 권한이 있는 담당자가 진료비 창에서 급여 구분을 확인하면 금액이 정해집니다.";
    public static final String WITHOUT_RATE = "예전에 계산한 수납이라 본인부담률 기록이 없고 급여가 아닌 진료비가 있어 금액이 맞는지 확인할 수 없습니다. "
            + "수납하지 않았습니다. 수납 번호를 시스템 관리자에게 알려 주세요.";

    public PaymentCoverageUnknownException() {
        super(MESSAGE);
    }
}
