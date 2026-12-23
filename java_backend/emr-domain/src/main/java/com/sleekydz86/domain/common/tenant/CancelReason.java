package com.sleekydz86.domain.common.tenant;

import com.sleekydz86.core.common.exception.custom.BusinessException;

public final class CancelReason {

    private CancelReason() {
    }

    public static String require(String reason) {
        if (reason == null || reason.isBlank() || reason.strip().length() > 200) {
            throw new BusinessException("취소 사유를 1자에서 200자로 입력해 주세요.");
        }
        return reason.strip();
    }
}
