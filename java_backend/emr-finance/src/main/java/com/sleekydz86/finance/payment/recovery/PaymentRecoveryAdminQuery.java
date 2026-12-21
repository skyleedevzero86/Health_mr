package com.sleekydz86.finance.payment.recovery;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentRecoveryAdminQuery {

    List<RecoveryCase> list(String institutionCode, RecoveryCaseState state, int maxAttempts, int lookbackDays, int limit, int offset);

    long count(String institutionCode, RecoveryCaseState state, int maxAttempts, int lookbackDays);

    Optional<RecoveryCase> findOne(String institutionCode, Long treatmentId, int maxAttempts, int lookbackDays);

    record RecoveryCase(Long treatmentId, LocalDateTime treatmentEndTime, int attempts,
                        String lastErrorType, LocalDateTime lastAttemptAt, RecoveryCaseState state) {
    }
}
