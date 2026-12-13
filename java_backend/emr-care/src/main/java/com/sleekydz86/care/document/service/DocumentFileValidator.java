package com.sleekydz86.care.document.service;

import com.sleekydz86.core.common.exception.custom.ValidationException;

import java.util.Map;

public final class DocumentFileValidator {

    public static final long MAX_SIZE_BYTES = 20L * 1024 * 1024;

    private static final Map<String, byte[][]> SIGNATURES = Map.of(
            "application/pdf", new byte[][]{{0x25, 0x50, 0x44, 0x46}},
            "image/jpeg", new byte[][]{{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}},
            "image/tiff", new byte[][]{{0x49, 0x49, 0x2A, 0x00}, {0x4D, 0x4D, 0x00, 0x2A}}
    );

    private DocumentFileValidator() {
    }

    public static void validate(String contentType, byte[] content) {
        if (content == null || content.length == 0) {
            throw new ValidationException("문서 파일이 비어 있습니다.");
        }
        if (content.length > MAX_SIZE_BYTES) {
            throw new ValidationException("문서 파일은 20MB 이하여야 합니다.");
        }
        byte[][] signatures = contentType == null ? null : SIGNATURES.get(contentType);
        if (signatures == null) {
            throw new ValidationException("PDF와 TIFF와 JPEG 파일만 올릴 수 있습니다.");
        }
        for (byte[] signature : signatures) {
            if (startsWith(content, signature)) {
                return;
            }
        }
        throw new ValidationException("파일 내용이 선언한 종류와 다릅니다.");
    }

    private static boolean startsWith(byte[] content, byte[] signature) {
        if (content.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (content[i] != signature[i]) {
                return false;
            }
        }
        return true;
    }
}
