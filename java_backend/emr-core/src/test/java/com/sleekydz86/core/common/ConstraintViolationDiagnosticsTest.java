package com.sleekydz86.core.common;

import com.sleekydz86.core.common.exception.ConstraintViolationDiagnostics;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class ConstraintViolationDiagnosticsTest {

    private static final String HASH = "2b48a055e266a5e32ec39da191abcc2aaac4d82753bd15f3d85b4f0257325e27";

    private static DataIntegrityViolationException uniqueViolation() {
        SQLException sql = new SQLException(
                "Duplicate entry '" + HASH + "' for key 'patient.uk_patient_rrn_hmac'", "23000", 1062);
        ConstraintViolationException hibernate = new ConstraintViolationException(
                "could not execute statement [Duplicate entry '" + HASH + "']", sql, "patient.uk_patient_rrn_hmac");
        return new DataIntegrityViolationException("could not execute statement " + HASH, hibernate);
    }

    @Test
    @DisplayName("제약 이름과 예외 종류와 SQLState와 오류 번호만 꺼내고 메시지 안의 값은 꺼내지 않는다")
    void describesWithoutValues() {
        // given
        DataIntegrityViolationException error = uniqueViolation();

        // when
        ConstraintViolationDiagnostics diagnostics = ConstraintViolationDiagnostics.from(error);
        String described = diagnostics.describe();

        // then
        assertThat(diagnostics.constraintName()).isEqualTo("patient.uk_patient_rrn_hmac");
        assertThat(diagnostics.sqlState()).isEqualTo("23000");
        assertThat(diagnostics.vendorCode()).isEqualTo(1062);
        assertThat(described)
                .contains("patient.uk_patient_rrn_hmac")
                .contains("DataIntegrityViolationException")
                .contains("ConstraintViolationException")
                .contains("SQLException")
                .contains("23000")
                .contains("1062")
                .doesNotContain(HASH)
                .doesNotContain("Duplicate entry");
    }

    @Test
    @DisplayName("원인 체인에 제약 정보가 없으면 빈 값으로 표시하고 예외 종류만 남긴다")
    void describesUnknownViolation() {
        // given
        DataIntegrityViolationException error = new DataIntegrityViolationException("value 900101-1234567 too long");

        // when
        ConstraintViolationDiagnostics diagnostics = ConstraintViolationDiagnostics.from(error);

        // then
        assertThat(diagnostics.constraintName()).isNull();
        assertThat(diagnostics.sqlState()).isNull();
        assertThat(diagnostics.vendorCode()).isNull();
        assertThat(diagnostics.describe())
                .contains("DataIntegrityViolationException")
                .doesNotContain("900101");
    }
}
