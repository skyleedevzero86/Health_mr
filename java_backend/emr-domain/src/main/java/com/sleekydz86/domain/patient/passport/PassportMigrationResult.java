package com.sleekydz86.domain.patient.passport;

public record PassportMigrationResult(
        Outcome outcome,
        long plaintextFound,
        long alreadyEncrypted,
        long migrated,
        long skippedChanged,
        long unhealthyPersonalData,
        long damaged,
        long unsupportedVersion,
        long contradictions,
        long unexpectedCiphertext,
        long invalidPlaintext,
        long hashMismatchBefore,
        long hashMissingBefore,
        long remainingPlaintext,
        long undecryptableAfter,
        long hashMismatchAfter,
        long hashMissingAfter) {

    public enum Outcome {
        NOT_STARTED_BACKUP_NOT_CONFIRMED,
        NOT_STARTED_KEYS_NOT_VERIFIED,
        NOT_STARTED_SCHEMA_NOT_READY,
        NOT_STARTED_SCHEDULING_ENABLED,
        PRECHECK_FAILED,
        BATCH_FAILED,
        VERIFICATION_FAILED,
        COMPLETED
    }

    public boolean isSuccess() {
        return outcome == Outcome.COMPLETED;
    }

    static PassportMigrationResult stopped(Outcome outcome) {
        return new PassportMigrationResult(outcome, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }
}
