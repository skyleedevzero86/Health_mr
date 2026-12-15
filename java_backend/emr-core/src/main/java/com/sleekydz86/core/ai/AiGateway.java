package com.sleekydz86.core.ai;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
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
        List<String> attempted = new ArrayList<>();
        for (AiProvider provider : properties.order(task)) {
            AiTextClient client = clients.get(provider);
            if (client == null) {
                log.warn("AI 제공사 설정이 없어 건너뜁니다. task={} provider={} 조치=application-secret.yml의 API 키와 모델 설정 확인",
                        task, provider);
                continue;
            }
            attempted.add(provider.name());
            long started = System.nanoTime();
            try {
                AiResult result = client.complete(systemPrompt, safeUserPrompt);
                if (result == null || result.text() == null || result.text().isBlank()) {
                    log.warn("AI 응답이 비어 있어 다음 모델로 넘어갑니다. task={} provider={} millis={}",
                            task, provider, elapsedMillis(started));
                    continue;
                }
                log.info("AI 호출 성공 task={} provider={} tokens={} millis={}", task, provider,
                        result.totalTokens(), result.millis());
                return Optional.of(result);
            } catch (RuntimeException e) {
                log.error("AI 호출 실패 task={} provider={} millis={} 예외={} 원인={} 메시지={} "
                                + "조치=외부 모델 상태와 API 키와 네트워크 확인",
                        task, provider, elapsedMillis(started), e.getClass().getName(),
                        rootCauseName(e), shortMessage(e), e);
            }
        }
        log.error("모든 AI 모델이 응답하지 못했습니다. task={} 시도={} 결과=규칙 문구만 반환 "
                        + "조치=사용자에게 기존 데이터로 진행하거나 관리자에게 문의하라고 안내 필요",
                task, attempted.isEmpty() ? "없음(설정된 모델 없음)" : attempted);
        return Optional.empty();
    }

    private static long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    private static String rootCauseName(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getName();
    }

    private static String shortMessage(Throwable e) {
        String message = e.getMessage();
        if (message == null) {
            return "없음";
        }
        String oneLine = message.replaceAll("\\s+", " ").trim();
        return oneLine.length() > 300 ? oneLine.substring(0, 300) + "..." : oneLine;
    }
}
