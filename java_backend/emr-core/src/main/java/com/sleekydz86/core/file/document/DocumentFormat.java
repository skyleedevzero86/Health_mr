package com.sleekydz86.core.file.document;

import com.sleekydz86.core.common.exception.custom.ValidationException;

import java.util.Arrays;

public enum DocumentFormat {
    XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    PDF("application/pdf"),
    HWP("application/x-hwp"),
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    private final String contentType;

    DocumentFormat(String contentType) {
        this.contentType = contentType;
    }

    public static DocumentFormat of(String value) {
        return Arrays.stream(values())
                .filter(format -> format.extension().equals(value))
                .findFirst()
                .orElseThrow(() -> new ValidationException("문서 형식은 xlsx, pdf, hwp, docx 가운데 하나로 골라 주세요."));
    }

    public String extension() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public String contentType() {
        return contentType;
    }
}
