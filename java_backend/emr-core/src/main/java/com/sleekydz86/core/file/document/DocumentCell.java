package com.sleekydz86.core.file.document;

import java.util.Locale;

public record DocumentCell(String text, Number number, String pattern) {

    public static final DocumentCell EMPTY = new DocumentCell("", null, null);
    public static final DocumentCell TOTAL_LABEL = new DocumentCell("합  계", null, null);

    public static DocumentCell text(String value) {
        return value == null || value.isBlank() ? EMPTY : new DocumentCell(clean(value), null, null);
    }

    public static DocumentCell number(Number value) {
        return value == null ? EMPTY : new DocumentCell(String.format(Locale.KOREA, "%,d", value.longValue()), value, "#,##0");
    }

    public static DocumentCell id(Number value) {
        return value == null ? EMPTY : new DocumentCell(String.valueOf(value), value, "0");
    }

    public static DocumentCell percent(Double value) {
        return value == null ? text("-") : new DocumentCell(String.format(Locale.KOREA, "%.1f%%", value), value / 100, "0.0%");
    }

    public static DocumentCell minutes(Long value) {
        return value == null ? text("-") : new DocumentCell(String.format(Locale.KOREA, "%,d분", value), value, "#,##0\"분\"");
    }

    static String clean(String value) {
        StringBuilder cleaned = new StringBuilder(value.length());
        value.codePoints()
                .map(point -> Character.isWhitespace(point) || Character.isISOControl(point) ? ' ' : point)
                .filter(point -> point < 0xD800 || point > 0xDFFF && point != 0xFFFE && point != 0xFFFF)
                .forEach(cleaned::appendCodePoint);
        return cleaned.toString().trim().replaceAll(" {2,}", " ");
    }
}
