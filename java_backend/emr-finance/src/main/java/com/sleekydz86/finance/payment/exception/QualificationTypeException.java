package com.sleekydz86.finance.payment.exception;

import com.sleekydz86.core.common.exception.custom.BusinessException;

public class QualificationTypeException extends BusinessException {

    public QualificationTypeException(String qualification, String type, String supportedTypes) {
        super(qualification + " 자격은 있지만 " + (type == null || type.isBlank() ? "종류가 비어 있어" : "지원하지 않는 종류로 조회되어")
                + " 본인부담금을 계산할 수 없고 수납도 할 수 없습니다. 다시 시도해도 풀리지 않습니다. 공단 자격 조회에서 이 환자의 " + qualification
                + " 종류를 확인한 뒤 환자번호와 함께 시스템 관리자에게 알려 주세요. 종류가 바로잡히면 다시 수납할 수 있습니다. 계산할 수 있는 종류는 "
                + supportedTypes + "입니다.");
    }
}
