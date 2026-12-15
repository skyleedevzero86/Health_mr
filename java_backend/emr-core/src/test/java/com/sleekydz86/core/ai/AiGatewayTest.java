package com.sleekydz86.core.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AiGatewayTest {

    private final AiProperties properties = new AiProperties();
    private final AiPromptMasker masker = new AiPromptMasker();

    private AiTextClient success(AiProvider provider, String text, AtomicInteger calls) {
        return new AiTextClient() {
            @Override
            public AiProvider provider() {
                return provider;
            }

            @Override
            public AiResult complete(String systemPrompt, String userPrompt) {
                calls.incrementAndGet();
                return new AiResult(provider, text, 10, 5);
            }
        };
    }

    private AiTextClient failure(AiProvider provider, AtomicInteger calls) {
        return new AiTextClient() {
            @Override
            public AiProvider provider() {
                return provider;
            }

            @Override
            public AiResult complete(String systemPrompt, String userPrompt) {
                calls.incrementAndGet();
                throw new IllegalStateException("시간 초과");
            }
        };
    }

    private Map<AiProvider, AiTextClient> clients(AiTextClient... clients) {
        Map<AiProvider, AiTextClient> map = new EnumMap<>(AiProvider.class);
        for (AiTextClient client : clients) {
            map.put(client.provider(), client);
        }
        return map;
    }

    @Test
    @DisplayName("1차 모델이 성공하면 대체 모델은 호출하지 않는다")
    void primarySuccessSkipsFallback() {
        // given
        AtomicInteger primaryCalls = new AtomicInteger();
        AtomicInteger fallbackCalls = new AtomicInteger();
        AiGateway gateway = new AiGateway(clients(
                success(AiProvider.ANTHROPIC, "1차 응답", primaryCalls),
                success(AiProvider.OPENAI, "대체 응답", fallbackCalls)), properties, masker);

        // when
        Optional<AiResult> result = gateway.complete(AiTask.PRESCRIPTION_EXPLANATION, "시스템", "사용자");

        // then
        assertThat(result).isPresent();
        assertThat(result.get().text()).isEqualTo("1차 응답");
        assertThat(result.get().provider()).isEqualTo(AiProvider.ANTHROPIC);
        assertThat(primaryCalls.get()).isEqualTo(1);
        assertThat(fallbackCalls.get()).isZero();
    }

    @Test
    @DisplayName("1차 모델이 예외를 내면 대체 모델이 응답한다")
    void fallbackAnswersWhenPrimaryFails() {
        // given
        AtomicInteger primaryCalls = new AtomicInteger();
        AtomicInteger fallbackCalls = new AtomicInteger();
        AiGateway gateway = new AiGateway(clients(
                failure(AiProvider.ANTHROPIC, primaryCalls),
                success(AiProvider.OPENAI, "대체 응답", fallbackCalls)), properties, masker);

        // when
        Optional<AiResult> result = gateway.complete(AiTask.PRESCRIPTION_EXPLANATION, "시스템", "사용자");

        // then
        assertThat(result).isPresent();
        assertThat(result.get().provider()).isEqualTo(AiProvider.OPENAI);
        assertThat(primaryCalls.get()).isEqualTo(1);
        assertThat(fallbackCalls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("두 모델이 모두 실패하면 빈 값을 돌려주고 예외는 밖으로 나가지 않는다")
    void bothFailReturnsEmpty() {
        // given
        AiGateway gateway = new AiGateway(clients(
                failure(AiProvider.ANTHROPIC, new AtomicInteger()),
                failure(AiProvider.OPENAI, new AtomicInteger())), properties, masker);

        // when
        Optional<AiResult> result = gateway.complete(AiTask.PRESCRIPTION_EXPLANATION, "시스템", "사용자");

        // then
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("모델이 모두 실패하면 제공사와 예외 종류와 조치 안내가 로그에 남고 프롬프트 원문은 남지 않는다")
    void allFailLogsDetailWithoutPromptText() {
        // given
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(AiGateway.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        AiGateway gateway = new AiGateway(clients(
                failure(AiProvider.ANTHROPIC, new AtomicInteger()),
                failure(AiProvider.OPENAI, new AtomicInteger())), properties, masker);

        try {
            // when
            gateway.complete(AiTask.PRESCRIPTION_EXPLANATION, "시스템", "홍길동 010-1234-5678 처방");
        } finally {
            logger.detachAppender(appender);
        }

        // then
        String logs = appender.list.stream()
                .map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .reduce("", (a, b) -> a + "\n" + b);
        assertThat(logs).contains("provider=ANTHROPIC", "provider=OPENAI", "예외=java.lang.IllegalStateException",
                "모든 AI 모델이 응답하지 못했습니다", "관리자에게 문의");
        assertThat(logs).doesNotContain("홍길동", "010-1234-5678");
    }

    @Test
    @DisplayName("설정이 없는 제공사는 건너뛰고 남은 모델로 응답한다")
    void missingProviderIsSkipped() {
        // given
        AtomicInteger fallbackCalls = new AtomicInteger();
        AiGateway gateway = new AiGateway(clients(
                success(AiProvider.OPENAI, "대체 응답", fallbackCalls)), properties, masker);

        // when
        Optional<AiResult> result = gateway.complete(AiTask.PRESCRIPTION_EXPLANATION, "시스템", "사용자");

        // then
        assertThat(result).isPresent();
        assertThat(result.get().provider()).isEqualTo(AiProvider.OPENAI);
    }

    @Test
    @DisplayName("사용 가능한 모델이 하나도 없으면 빈 값을 돌려준다")
    void noClientsReturnsEmpty() {
        // given
        AiGateway gateway = new AiGateway(clients(), properties, masker);

        // when
        Optional<AiResult> result = gateway.complete(AiTask.PRESCRIPTION_EXPLANATION, "시스템", "사용자");

        // then
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("응답이 비어 있으면 대체 모델로 넘어간다")
    void blankAnswerMovesToFallback() {
        // given
        AtomicInteger fallbackCalls = new AtomicInteger();
        AiGateway gateway = new AiGateway(clients(
                success(AiProvider.ANTHROPIC, "  ", new AtomicInteger()),
                success(AiProvider.OPENAI, "대체 응답", fallbackCalls)), properties, masker);

        // when
        Optional<AiResult> result = gateway.complete(AiTask.PRESCRIPTION_EXPLANATION, "시스템", "사용자");

        // then
        assertThat(result).isPresent();
        assertThat(result.get().text()).isEqualTo("대체 응답");
    }

    @Test
    @DisplayName("모델에 전달되는 사용자 문장에서 주민번호와 연락처와 환자 이름이 가려진다")
    void promptIsMaskedBeforeSending() {
        // given
        List<String> received = new java.util.ArrayList<>();
        AiTextClient capturing = new AiTextClient() {
            @Override
            public AiProvider provider() {
                return AiProvider.ANTHROPIC;
            }

            @Override
            public AiResult complete(String systemPrompt, String userPrompt) {
                received.add(userPrompt);
                return new AiResult(AiProvider.ANTHROPIC, "응답", 1, 1);
            }
        };
        AiGateway gateway = new AiGateway(clients(capturing), properties, masker);

        // when
        gateway.complete(AiTask.PRESCRIPTION_EXPLANATION, "시스템",
                "홍길동 환자 900101-1234567 연락처 010-1234-5678 와파린 처방", List.of("홍길동"));

        // then
        assertThat(received).hasSize(1);
        assertThat(received.get(0))
                .doesNotContain("홍길동")
                .doesNotContain("900101-1234567")
                .doesNotContain("010-1234-5678")
                .contains("와파린");
    }
}
