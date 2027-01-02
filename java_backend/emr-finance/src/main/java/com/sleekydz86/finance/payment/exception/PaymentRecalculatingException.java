package com.sleekydz86.finance.payment.exception;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.finance.payment.entity.RecalculationIssueReason;

public class PaymentRecalculatingException extends BusinessException {

    public PaymentRecalculatingException(RecalculationIssueReason reason) {
        super(switch (reason) {
            case FEE_CHANGED -> "진료비가 바뀌어 수납 금액을 다시 계산하는 중이라 아직 환불하지 않았습니다. 잠시 뒤 금액을 확인하고 다시 시도해 주세요.";
            case COVERAGE_UNKNOWN -> "급여 구분이 정해지지 않은 진료비가 있어 금액을 다시 계산하지 못해 환불하지 않았습니다. "
                    + "수납 정책 관리 권한이 있는 담당자가 진료비 창에서 급여 구분을 확인하면 환불할 수 있습니다.";
            default -> "바뀐 진료비로 수납 금액을 다시 계산하지 못해 환불하지 않았습니다. 자동으로 다시 계산하며 계속 막히면 수납 번호를 시스템 관리자에게 알려 주세요.";
        });
    }
}
