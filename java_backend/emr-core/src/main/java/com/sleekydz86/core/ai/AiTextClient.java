package com.sleekydz86.core.ai;

public interface AiTextClient {

    AiProvider provider();

    AiResult complete(String systemPrompt, String userPrompt);
}
