package com.sleekydz86.core.ai;

import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
public class AiGateway {

    private final Map<AiProvider, AiTextClient> clients;
    private final AiProperties properties;
    private final AiPromptMasker masker;

    public AiGateway(Map<AiProvider, AiTextClient> clients, AiProperties properties, AiPromptMasker masker) {
        this.clients = clients;
        this.properties = properties;
        this.masker = masker;
    }

    public Optional<AiResult> complete(AiTask task, String systemPrompt, String userPrompt) {
        return complete(task, systemPrompt, userPrompt, List.of());
    }

    public Optional<AiResult> complete(AiTask task, String systemPrompt, String userPrompt,
            Collection<String> knownTerms) {
        String safeUserPrompt = masker.mask(userPrompt, knownTerms);
        for (AiProvider provider : properties.order(task)) {
            AiTextClient client = clients.get(provider);
            if (client == null) {
                continue;
            }
            try {
                AiResult result = client.complete(systemPrompt, safeUserPrompt);
                if (result == null || result.text() == null || result.text().isBlank()) {
                    log.warn("AI 응답이 비어 있어 다음 모델로 넘어갑니다. task={} provider={}", task, provider);
                    continue;
                }
                log.info("AI 호출 성공 task={} provider={} tokens={} millis={}", task, provider,
                        result.totalTokens(), result.millis());
                return Optional.of(result);
            } catch (RuntimeException e) {
                log.warn("AI 호출 실패 task={} provider={} reason={}", task, provider, e.getClass().getSimpleName());
            }
        }
        log.warn("사용 가능한 AI 모델이 없어 규칙 문구만 사용합니다. task={}", task);
        return Optional.empty();
    }
}
