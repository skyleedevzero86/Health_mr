package com.sleekydz86.core.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiPropertiesAndConfigTest {

    @Test
    @DisplayName("키나 모델이 비어 있으면 설정되지 않은 것으로 본다")
    void blankCredentialIsNotConfigured() {
        // given
        AiProperties.Credential empty = new AiProperties.Credential();
        AiProperties.Credential keyOnly = new AiProperties.Credential();
        keyOnly.setApiKey("키");
        AiProperties.Credential full = new AiProperties.Credential();
        full.setApiKey("키");
        full.setModel("모델");

        // when
        boolean emptyConfigured = empty.isConfigured();
        boolean keyOnlyConfigured = keyOnly.isConfigured();
        boolean fullConfigured = full.isConfigured();

        // then
        assertThat(emptyConfigured).isFalse();
        assertThat(keyOnlyConfigured).isFalse();
        assertThat(fullConfigured).isTrue();
    }

    @Test
    @DisplayName("업무 설정이 없으면 Anthropic을 1차 OpenAI를 대체로 쓴다")
    void defaultOrder() {
        // given
        AiProperties properties = new AiProperties();

        // when
        List<AiProvider> order = properties.order(AiTask.PRESCRIPTION_EXPLANATION);

        // then
        assertThat(order).containsExactly(AiProvider.ANTHROPIC, AiProvider.OPENAI);
    }

    @Test
    @DisplayName("업무별 1차와 대체 순서를 바꿀 수 있고 같은 제공사는 한 번만 나온다")
    void customOrderWithoutDuplicates() {
        // given
        AiProperties properties = new AiProperties();
        AiProperties.Route route = new AiProperties.Route();
        route.setPrimary(AiProvider.OPENAI);
        route.setFallback(AiProvider.OPENAI);
        properties.getRoutes().put(AiTask.PRESCRIPTION_EXPLANATION.key(), route);

        // when
        List<AiProvider> order = properties.order(AiTask.PRESCRIPTION_EXPLANATION);

        // then
        assertThat(order).containsExactly(AiProvider.OPENAI);
    }

    @Test
    @DisplayName("두 제공사 설정이 있으면 호출 없이 모델 객체가 오류 없이 만들어진다")
    void modelsAreBuiltWithoutNetworkCall() {
        // given
        AiProperties properties = new AiProperties();
        properties.getAnthropic().setApiKey("dummy-anthropic");
        properties.getAnthropic().setModel("dummy-model");
        properties.getOpenai().setApiKey("dummy-openai");
        properties.getOpenai().setModel("dummy-model");
        AiConfig config = new AiConfig();

        // when
        java.util.Map<AiProvider, AiTextClient> clients = config.clients(properties);

        // then
        assertThat(clients).containsOnlyKeys(AiProvider.ANTHROPIC, AiProvider.OPENAI);
    }

    @Test
    @DisplayName("키가 하나도 없으면 모델 객체를 만들지 않는다")
    void noKeysMeansNoModelClients() {
        // given
        AiProperties properties = new AiProperties();
        AiConfig config = new AiConfig();

        // when
        java.util.Map<AiProvider, AiTextClient> clients = config.clients(properties);

        // then
        assertThat(clients).isEmpty();
    }

    @Test
    @DisplayName("기본 운영 값은 승인된 값과 같다")
    void defaultOperatingValues() {
        // given
        AiProperties properties = new AiProperties();

        // when
        AiProperties.Budget budget = properties.getBudget();
        AiProperties.Resilience resilience = properties.getResilience();

        // then
        assertThat(budget.getDailyLimitWon()).isEqualByComparingTo("1000");
        assertThat(budget.getMonthlyLimitWon()).isEqualByComparingTo("20000");
        assertThat(budget.getWarnRatio()).isEqualTo(0.8);
        assertThat(resilience.getMaxConcurrentCalls()).isEqualTo(3);
        assertThat(properties.getTimeout()).isEqualTo(java.time.Duration.ofSeconds(20));
        assertThat(resilience.getSameModelRetries()).isEqualTo(1);
        assertThat(resilience.getMaxFallbackSwitches()).isEqualTo(1);
        assertThat(resilience.getCircuitOpenWait()).isEqualTo(java.time.Duration.ofSeconds(60));
        assertThat(properties.getHealth().getInterval()).isEqualTo(java.time.Duration.ofMinutes(5));
        assertThat(properties.getMinAggregateCount()).isEqualTo(20);
    }
}
