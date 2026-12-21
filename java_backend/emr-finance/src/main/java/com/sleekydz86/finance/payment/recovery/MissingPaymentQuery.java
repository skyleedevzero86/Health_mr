package com.sleekydz86.finance.payment.recovery;

import java.util.List;

public interface MissingPaymentQuery {

    List<MissingPayment> find(int limit, int graceMinutes, int maxAttempts, int lookbackDays);

    record MissingPayment(Long treatmentId, String institutionCode) {
    }
}
