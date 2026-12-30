package com.sleekydz86.care.signeddocument.dto;

import java.util.List;

public record SignedPreviewResponse(
        String contentSha256,
        Long signatureId,
        List<String> problems,
        List<byte[]> pages
) {
}
