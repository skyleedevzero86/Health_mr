package com.sleekydz86.core.ai.ops;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AiControlUpdateRequest(
        @NotBlank @Size(max = 64) String scope,
        @NotNull Boolean enabled,
        @NotBlank @Size(max = 200) String reason) {
}
