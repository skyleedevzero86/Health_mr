package com.sleekydz86.core.common.exception;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public record ConstraintViolationDiagnostics(
        String constraintName,
        List<String> exceptionChain,
        String sqlState,
        Integer vendorCode
) {

    private static final int MAX_CHAIN = 10;

    public static ConstraintViolationDiagnostics from(Throwable error) {
        String constraintName = null;
        String sqlState = null;
        Integer vendorCode = null;
        List<String> chain = new ArrayList<>();
        Throwable cause = error;
        while (cause != null && chain.size() < MAX_CHAIN) {
            chain.add(cause.getClass().getName());
            if (constraintName == null
                    && cause instanceof org.hibernate.exception.ConstraintViolationException violation) {
                constraintName = violation.getConstraintName();
            }
            if (sqlState == null && cause instanceof SQLException sql) {
                sqlState = sql.getSQLState();
                vendorCode = sql.getErrorCode();
            }
            if (cause.getCause() == cause) {
                break;
            }
            cause = cause.getCause();
        }
        return new ConstraintViolationDiagnostics(constraintName, List.copyOf(chain), sqlState, vendorCode);
    }

    public String describe() {
        return "constraint=" + constraintName
                + " sqlState=" + sqlState
                + " vendorCode=" + vendorCode
                + " exceptions=" + String.join(" > ", exceptionChain);
    }
}
