package com.sleekydz86.core.ai;

import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.TimeoutException;

public final class AiErrorClassifier {

    static final String ANTHROPIC_SPEND_LIMIT_CODE = "enforced_spend_limit_reached";
    static final String OPENAI_QUOTA_CODE = "insufficient_quota";

    private AiErrorClassifier() {
    }

    public static Classified classify(Throwable error) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < 10) {
            if (current instanceof AiCallException call) {
                return new Classified(call.kind(), call.statusCode());
            }
            if (current instanceof AnthropicServiceException service) {
                String body = String.valueOf(service.body());
                return byStatus(service.statusCode(), body.contains(ANTHROPIC_SPEND_LIMIT_CODE));
            }
            if (current instanceof OpenAIServiceException service) {
                boolean quota = service.code().map(OPENAI_QUOTA_CODE::equals).orElse(false);
                return byStatus(service.statusCode(), quota);
            }
            if (current instanceof TimeoutException || current instanceof InterruptedIOException) {
                return new Classified(AiErrorKind.TIMEOUT, 0);
            }
            if (current instanceof AnthropicIoException || current instanceof OpenAIIoException
                    || current instanceof IOException) {
                return new Classified(AiErrorKind.IO_ERROR, 0);
            }
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
            depth++;
        }
        return new Classified(AiErrorKind.UNKNOWN, 0);
    }

    static Classified byStatus(int status, boolean spendLimit) {
        if (status == 429) {
            return new Classified(spendLimit ? AiErrorKind.SPEND_LIMIT : AiErrorKind.RATE_LIMITED, status);
        }
        if (status == 408) {
            return new Classified(AiErrorKind.TIMEOUT, status);
        }
        if (status >= 500) {
            return new Classified(AiErrorKind.SERVER_ERROR, status);
        }
        if (status >= 400) {
            return new Classified(AiErrorKind.CLIENT_ERROR, status);
        }
        return new Classified(AiErrorKind.UNKNOWN, status);
    }

    public record Classified(AiErrorKind kind, int statusCode) {
    }
}
