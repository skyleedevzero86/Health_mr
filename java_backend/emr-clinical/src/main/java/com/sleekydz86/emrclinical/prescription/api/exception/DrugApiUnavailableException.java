package com.sleekydz86.emrclinical.prescription.api.exception;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;

public class DrugApiUnavailableException extends BaseException {

    public DrugApiUnavailableException() {
        super(ErrorCode.DRUG_API_UNAVAILABLE);
    }
}
