package com.sleekydz86.core.file.document;

public record DocumentColumn(String group, String title, int width, Align align) {

    public enum Align { LEFT, CENTER, RIGHT }

    public static DocumentColumn center(String title, int width) {
        return new DocumentColumn(null, title, width, Align.CENTER);
    }

    public static DocumentColumn left(String title, int width) {
        return new DocumentColumn(null, title, width, Align.LEFT);
    }

    public static DocumentColumn right(String title, int width) {
        return new DocumentColumn(null, title, width, Align.RIGHT);
    }

    public DocumentColumn under(String upperTitle) {
        return new DocumentColumn(upperTitle, title, width, align);
    }
}
