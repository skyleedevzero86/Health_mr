package com.sleekydz86.finance.certfee;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class ConfiguredFeeAmountProvider implements FeeAmountProvider {

    private final long diagnosisAmount;

    public ConfiguredFeeAmountProvider(@Value("${emr.certificate-fee.diagnosis-amount:0}") long diagnosisAmount) {
        this.diagnosisAmount = diagnosisAmount;
    }

    @Override
    public Optional<FeeAmount> amountFor(String inttCd, String docType) {
        if (CertificateFeeService.DOC_DIAGNOSIS.equals(docType) && diagnosisAmount > 0) {
            return Optional.of(new FeeAmount(diagnosisAmount, "DEFAULT:" + diagnosisAmount));
        }
        return Optional.empty();
    }
}
