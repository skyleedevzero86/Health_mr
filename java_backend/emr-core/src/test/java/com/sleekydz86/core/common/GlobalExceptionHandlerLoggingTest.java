package com.sleekydz86.core.common;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerLoggingTest {

    private static final String HASH = "2b48a055e266a5e32ec39da191abcc2aaac4d82753bd15f3d85b4f0257325e27";
    private static final String MALFORMED_RRN = "900101-12345";

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(new MockEnvironment());
    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/patient/register");
    private Logger logger;
    private ListAppender<ILoggingEvent> logs;

    public static class RegisterForm {
        private final String patientRrn;

        public RegisterForm(String patientRrn) {
            this.patientRrn = patientRrn;
        }

        public String getPatientRrn() {
            return patientRrn;
        }
    }

    @SuppressWarnings("unused")
    private void register(RegisterForm form) {
    }

    @BeforeEach
    void capture() {
        logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void release() {
        logger.detachAppender(logs);
    }

    private List<String> rendered() {
        return logs.list.stream().map(event -> {
            StringBuilder text = new StringBuilder(event.getFormattedMessage());
            for (var cause = event.getThrowableProxy(); cause != null; cause = cause.getCause()) {
                text.append(' ').append(cause.getMessage());
            }
            return text.toString();
        }).toList();
    }

    @Test
    @DisplayName("제약 위반 로그는 진단 정보만 남기고 원인 메시지 안의 해시와 예외 본문은 남기지 않으며 응답은 409로 같다")
    void dataIntegrityViolationLogsDiagnosticsOnly() {
        // given
        SQLException sql = new SQLException(
                "Duplicate entry '" + HASH + "' for key 'patient.uk_patient_rrn_hmac'", "23000", 1062);
        DataIntegrityViolationException error = new DataIntegrityViolationException("could not execute " + HASH,
                new ConstraintViolationException("could not execute " + HASH, sql, "patient.uk_patient_rrn_hmac"));

        // when
        int status = handler.handleDataIntegrityViolationException(error, request).getStatusCode().value();

        // then
        assertThat(status).isEqualTo(409);
        assertThat(rendered()).hasSize(1);
        assertThat(rendered().get(0)).contains("patient.uk_patient_rrn_hmac").contains("23000").doesNotContain(HASH);
        assertThat(logs.list.get(0).getThrowableProxy()).isNull();
    }

    @Test
    @DisplayName("검증 실패 로그는 필드 이름과 오류 코드만 남기고 거부된 입력값은 남기지 않으며 응답은 400으로 같다")
    void validationFailureLogsFieldsWithoutRejectedValue() throws Exception {
        // given
        RegisterForm form = new RegisterForm(MALFORMED_RRN);
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(form, "request");
        binding.rejectValue("patientRrn", "Pattern", "주민등록번호 형식이 올바르지 않습니다.");
        MethodParameter parameter = new MethodParameter(
                GlobalExceptionHandlerLoggingTest.class.getDeclaredMethod("register", RegisterForm.class), 0);
        MethodArgumentNotValidException error = new MethodArgumentNotValidException(parameter, binding);

        // when
        int status = handler.handleMethodArgumentNotValidException(error, request).getStatusCode().value();

        // then
        assertThat(status).isEqualTo(400);
        assertThat(rendered()).hasSize(1);
        assertThat(rendered().get(0)).contains("patientRrn").contains("Pattern").doesNotContain(MALFORMED_RRN);
        assertThat(logs.list.get(0).getThrowableProxy()).isNull();
    }
}
