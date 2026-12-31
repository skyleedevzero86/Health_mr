package com.sleekydz86.care.signeddocument.entity;

public enum SignedDocumentStatus {
    ISSUED(null),
    SUPERSEDED("변경 전 문서"),
    CANCELLED("취소된 문서");

    private final String mark;

    SignedDocumentStatus(String mark) {
        this.mark = mark;
    }

    public String mark() {
        return mark;
    }
}
