package com.sleekydz86.core.security.jwt;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TokenBlacklistServiceLogTest {

    private JwtUtil jwtUtil;
    private TokenRevocationStore store;
    private TokenBlacklistService service;
    private ListAppender<ILoggingEvent> appender;
    private Logger logger;
    private Level previousLevel;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        byte[] secret = new byte[64];
        new SecureRandom().nextBytes(secret);
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", Base64.getEncoder().encodeToString(secret));
        jwtUtil.init();
        store = mock(TokenRevocationStore.class);
        service = new TokenBlacklistService(store, Duration.ofSeconds(1));
        logger = (Logger) LoggerFactory.getLogger(TokenBlacklistService.class);
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
    }

    @Test
    @DisplayName("폐기 확인에 실패한 로그에는 토큰과 로그인 번호의 어떤 부분도 남지 않는다")
    void checkFailureLogHasNoTokenFragment() {
        // given
        var token = jwtUtil.generateAccessToken(7L, "STAFF", "T001");
        when(store.find(any(), any())).thenThrow(new IllegalStateException("실패 " + token.getValue() + token.getSessionId()));

        // when
        assertThatThrownBy(() -> service.requireActive(token)).isInstanceOf(CustomAuthenticationException.class);

        // then
        assertThat(appender.list).isNotEmpty();
        assertNoFragment(token.getValue());
        assertThat(appender.list).noneMatch(event -> event.getFormattedMessage().contains(token.getSessionId()));
    }

    @Test
    @DisplayName("저장 뒤 폐기를 다시 적지 못한 로그에는 원인 문구가 그대로 남지 않는다")
    void repeatFailureLogHasNoCauseMessage() throws InterruptedException {
        // given
        String token = jwtUtil.generateAccessToken(7L, "STAFF", "T001").getValue();
        TransactionSynchronizationManager.initSynchronization();

        // when
        try {
            service.revokeUserTokens(7L);
            doThrow(new IllegalStateException(token)).when(store).revokeUsers(any(), any());
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clear();
        }

        // then
        for (int i = 0; i < 100 && appender.list.isEmpty(); i++) {
            Thread.sleep(50);
        }
        assertThat(appender.list).isNotEmpty();
        assertNoFragment(token);
    }

    private void assertNoFragment(String token) {
        List<String> texts = new ArrayList<>();
        for (ILoggingEvent event : appender.list) {
            texts.add(event.getFormattedMessage());
            for (IThrowableProxy t = event.getThrowableProxy(); t != null; t = t.getCause()) {
                texts.add(String.valueOf(t.getMessage()));
            }
        }
        String all = String.join("\n", texts);
        String[] parts = token.split("\\.");
        assertThat(all).doesNotContain(token);
        assertThat(all).doesNotContain(token.substring(0, 20));
        for (String part : parts) {
            if (part.length() >= 8) {
                assertThat(all).doesNotContain(part.substring(0, 8));
            }
        }
    }
}
