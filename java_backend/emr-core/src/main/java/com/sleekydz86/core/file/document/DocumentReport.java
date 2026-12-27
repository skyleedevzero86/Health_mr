package com.sleekydz86.core.file.document;

import java.util.List;

public record DocumentReport(String title, String condition, boolean portrait, boolean singlePage, List<DocumentPart> parts) {

    static final double SIDE = 15;
    static final double TOP = 12;
    static final double BOTTOM = 14;
    static final double TITLE = 13.5;
    private static final double SPARE = 3;
    private static final double SMALLEST = 2.0 / 3;

    public DocumentReport {
        parts = List.copyOf(parts);
        if (tables(parts).stream().map(table -> table.columns().size()).distinct().count() != 1) {
            throw new IllegalArgumentException("한 문서의 표는 칸의 수가 모두 같아야 합니다.");
        }
        portrait = portrait || singlePage && height(condition, parts, false) > room(false);
    }

    public static DocumentReport of(DocumentTable table) {
        return new DocumentReport(table.title(), null, false, false, List.of(table));
    }

    public static DocumentReport onePage(DocumentTable table) {
        return new DocumentReport(table.title(), null, false, true, List.of(table));
    }

    List<DocumentTable> tables() {
        return tables(parts);
    }

    double width() {
        return width(portrait);
    }

    double fullWidth() {
        return width() / scale();
    }

    double scale() {
        return singlePage ? Math.clamp(fit(), SMALLEST, 1) : 1;
    }

    boolean fitsOnePage() {
        return singlePage && fit() >= SMALLEST;
    }

    private double fit() {
        return room(portrait) / height(condition, parts, portrait);
    }

    private static double room(boolean portrait) {
        return (portrait ? 297 : 210) - TOP - BOTTOM - SPARE;
    }

    private static double width(boolean portrait) {
        return (portrait ? 210 : 297) - SIDE * 2;
    }

    private static double height(String condition, List<DocumentPart> parts, boolean portrait) {
        return TITLE + (condition == null ? 0 : DocumentTable.LINE)
                + parts.stream().mapToDouble(part -> part.height(width(portrait))).sum();
    }

    private static List<DocumentTable> tables(List<DocumentPart> parts) {
        return parts.stream().filter(DocumentTable.class::isInstance).map(DocumentTable.class::cast).toList();
    }
}
