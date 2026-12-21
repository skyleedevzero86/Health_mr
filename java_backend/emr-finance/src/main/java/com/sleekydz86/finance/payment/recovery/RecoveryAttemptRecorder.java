package com.sleekydz86.finance.payment.recovery;

public interface RecoveryAttemptRecorder {

    void recordFailure(Long treatmentId, String institutionCode, String errorType);
}
