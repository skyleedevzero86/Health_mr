package com.sleekydz86.finance.certfee;

import java.util.Optional;

public interface FeeAmountProvider {

    Optional<FeeAmount> amountFor(String inttCd, String docType);

    record FeeAmount(long amount, String policyVersion) {
    }
}
