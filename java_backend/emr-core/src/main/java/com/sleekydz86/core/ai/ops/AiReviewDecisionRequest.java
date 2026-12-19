package com.sleekydz86.core.ai.ops;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AiReviewDecisionRequest(@NotNull Boolean approve, @Size(max = 200) String note) {
}
