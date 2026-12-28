package com.sleekydz86.core.file.document.print;

public enum PaperKind {
    RECEIPT("진료비 영수증"),
    PRESCRIPTION("처방전"),
    CERTIFICATE("진단서");

    private final String title;

    PaperKind(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
