package com.sleekydz86.core.ai;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

public class ChatModelTextClient implements AiTextClient {

    private final AiProvider provider;
    private final ChatModel chatModel;

    public ChatModelTextClient(AiProvider provider, ChatModel chatModel) {
        this.provider = provider;
        this.chatModel = chatModel;
    }

    @Override
    public AiProvider provider() {
        return provider;
    }

    @Override
    public AiResult complete(String systemPrompt, String userPrompt) {
        long started = System.nanoTime();
        ChatResponse response = chatModel.call(new Prompt(List.of(
                new SystemMessage(systemPrompt),
                new UserMessage(userPrompt))));
        long millis = (System.nanoTime() - started) / 1_000_000;
        String text = response.getResult().getOutput().getText();
        Usage usage = response.getMetadata().getUsage();
        int tokens = usage == null || usage.getTotalTokens() == null ? 0 : usage.getTotalTokens();
        int inputTokens = usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        int outputTokens = usage == null || usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        return new AiResult(provider, text, tokens, millis, inputTokens, outputTokens);
    }
}
