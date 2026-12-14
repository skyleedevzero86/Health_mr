package com.sleekydz86.core.ai;

import com.anthropic.models.messages.Model;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.EnumMap;
import java.util.Map;

@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiConfig {

    @Bean
    public AiPromptMasker aiPromptMasker() {
        return new AiPromptMasker();
    }

    @Bean
    public AiGateway aiGateway(AiProperties properties, AiPromptMasker masker) {
        Map<AiProvider, AiTextClient> clients = new EnumMap<>(AiProvider.class);
        if (properties.getAnthropic().isConfigured()) {
            clients.put(AiProvider.ANTHROPIC, new ChatModelTextClient(AiProvider.ANTHROPIC, anthropicModel(properties)));
        }
        if (properties.getOpenai().isConfigured()) {
            clients.put(AiProvider.OPENAI, new ChatModelTextClient(AiProvider.OPENAI, openAiModel(properties)));
        }
        return new AiGateway(clients, properties, masker);
    }

    private AnthropicChatModel anthropicModel(AiProperties properties) {
        AnthropicChatOptions options = AnthropicChatOptions.builder()
                .apiKey(properties.getAnthropic().getApiKey())
                .model(Model.of(properties.getAnthropic().getModel()))
                .maxTokens(properties.getMaxTokens())
                .timeout(properties.getTimeout())
                .build();
        return AnthropicChatModel.builder().options(options).build();
    }

    private OpenAiChatModel openAiModel(AiProperties properties) {
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .apiKey(properties.getOpenai().getApiKey())
                .model(properties.getOpenai().getModel())
                .maxCompletionTokens(properties.getMaxTokens())
                .timeout(properties.getTimeout())
                .build();
        return OpenAiChatModel.builder().options(options).build();
    }
}
