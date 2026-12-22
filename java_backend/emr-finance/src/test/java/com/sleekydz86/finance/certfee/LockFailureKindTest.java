package com.sleekydz86.finance.certfee;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class LockFailureKindTest {

    @Test
    @DisplayName("원인 사슬에 MySQL 교착 코드가 있으면 교착이다")
    void classifiesMysqlDeadlockCodeInCauseChain() {
        // given
        Throwable failure = new CannotAcquireLockException("wrapped",
                new RuntimeException("mid", new SQLException("Deadlock found", "40001", 1213)));

        // when
        LockFailureKind kind = LockFailureKind.of(failure);

        // then
        assertThat(kind).isEqualTo(LockFailureKind.DEADLOCK);
    }

    @Test
    @DisplayName("원인 사슬에 MySQL 잠금 대기 초과 코드가 있으면 대기 초과다")
    void classifiesMysqlLockWaitTimeoutCode() {
        // given
        Throwable failure = new CannotAcquireLockException("wrapped", new SQLException("Lock wait timeout", "HY000", 1205));

        // when
        LockFailureKind kind = LockFailureKind.of(failure);

        // then
        assertThat(kind).isEqualTo(LockFailureKind.LOCK_WAIT_TIMEOUT);
    }

    @Test
    @DisplayName("스프링 교착 예외 타입은 코드가 없어도 교착이다")
    void classifiesSpringDeadlockTypeWithoutSqlCause() {
        // given
        Throwable failure = new DeadlockLoserDataAccessException("deadlock", null);

        // when
        LockFailureKind kind = LockFailureKind.of(failure);

        // then
        assertThat(kind).isEqualTo(LockFailureKind.DEADLOCK);
    }

    @Test
    @DisplayName("근거가 없으면 대기 초과로 추정하지 않고 기타 잠금 실패로 둔다")
    void classifiesUnknownLockFailureAsOther() {
        // given
        Throwable failure = new CannotAcquireLockException("no sql cause");

        // when
        LockFailureKind kind = LockFailureKind.of(failure);

        // then
        assertThat(kind).isEqualTo(LockFailureKind.OTHER_LOCK);
    }

    @Test
    @DisplayName("자기 자신을 원인으로 가진 예외에서도 끝난다")
    void terminatesOnSelfReferencingCause() {
        // given
        Throwable failure = new RuntimeException("loop") {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };

        // when
        LockFailureKind kind = LockFailureKind.of(failure);

        // then
        assertThat(kind).isEqualTo(LockFailureKind.OTHER_LOCK);
    }

    @Test
    @DisplayName("상태 값이 40001 이어도 오류 코드가 대기 초과면 대기 초과다")
    void doesNotTrustSqlStateOverErrorCode() {
        // given
        Throwable failure = new CannotAcquireLockException("wrapped", new SQLException("Lock wait timeout", "40001", 1205));

        // when
        LockFailureKind kind = LockFailureKind.of(failure);

        // then
        assertThat(kind).isEqualTo(LockFailureKind.LOCK_WAIT_TIMEOUT);
    }

    @Test
    @DisplayName("상태 값만 40001 이고 오류 코드가 없으면 추정하지 않고 기타 잠금 실패다")
    void doesNotGuessFromSqlStateAlone() {
        // given
        Throwable failure = new CannotAcquireLockException("wrapped", new SQLException("unknown", "40001", 0));

        // when
        LockFailureKind kind = LockFailureKind.of(failure);

        // then
        assertThat(kind).isEqualTo(LockFailureKind.OTHER_LOCK);
    }
}
