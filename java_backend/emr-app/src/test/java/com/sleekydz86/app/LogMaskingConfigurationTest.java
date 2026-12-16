package com.sleekydz86.app;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.OutputStreamAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class LogMaskingConfigurationTest {

    private static final String HASH = "2b48a055e266a5e32ec39da191abcc2aaac4d82753bd15f3d85b4f0257325e27";
    private static final String RRN = "900101-1234567";

    private final LoggingSystem loggingSystem = LoggingSystem.get(getClass().getClassLoader());

    @AfterEach
    void reset() {
        loggingSystem.cleanUp();
    }

    @Test
    @DisplayName("앱 로그 설정은 콘솔 출력의 메시지와 예외 메시지에서 해시와 주민번호를 가리고 파일 출력은 만들지 않는다")
    void consoleOutputMasksHashAndRrn() {
        // given
        loggingSystem.beforeInitialize();
        loggingSystem.initialize(new LoggingInitializationContext(new MockEnvironment()), "classpath:logback-spring.xml", null);
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        @SuppressWarnings("unchecked")
        OutputStreamAppender<ILoggingEvent> console = (OutputStreamAppender<ILoggingEvent>) root.getAppender("CONSOLE");
        LoggingEvent event = new LoggingEvent(Logger.class.getName(), context.getLogger("org.hibernate.orm.jdbc.error"),
                Level.WARN, "Duplicate entry '" + HASH + "' for key 'patient.uk_patient_rrn_hmac'",
                new IllegalStateException("rrn " + RRN + " hash " + HASH), null);

        // when
        String written = new String(console.getEncoder().encode(event), StandardCharsets.UTF_8);

        // then
        assertThat(written)
                .contains("Duplicate entry '[MASKED_HASH]'")
                .contains("patient.uk_patient_rrn_hmac")
                .contains("IllegalStateException")
                .doesNotContain(HASH)
                .doesNotContain(RRN);
        assertThat(root.getAppender("FILE")).isNull();
    }
}
