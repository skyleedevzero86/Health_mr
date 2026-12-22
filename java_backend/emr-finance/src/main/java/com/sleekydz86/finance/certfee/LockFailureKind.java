package com.sleekydz86.finance.certfee;

import org.springframework.dao.DeadlockLoserDataAccessException;

import java.sql.SQLException;

public enum LockFailureKind {

    DEADLOCK("deadlock"),
    LOCK_WAIT_TIMEOUT("lock_wait_timeout"),
    OTHER_LOCK("other_lock");

    private static final int MYSQL_DEADLOCK = 1213;
    private static final int MYSQL_LOCK_WAIT_TIMEOUT = 1205;
    private static final int MAX_DEPTH = 10;

    private final String metricValue;

    LockFailureKind(String metricValue) {
        this.metricValue = metricValue;
    }

    public String metricValue() {
        return metricValue;
    }

    public static LockFailureKind of(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_DEPTH; depth++) {
            if (current instanceof SQLException sql) {
                if (sql.getErrorCode() == MYSQL_DEADLOCK) {
                    return DEADLOCK;
                }
                if (sql.getErrorCode() == MYSQL_LOCK_WAIT_TIMEOUT) {
                    return LOCK_WAIT_TIMEOUT;
                }
            }
            if (current instanceof DeadlockLoserDataAccessException) {
                return DEADLOCK;
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        return OTHER_LOCK;
    }
}
