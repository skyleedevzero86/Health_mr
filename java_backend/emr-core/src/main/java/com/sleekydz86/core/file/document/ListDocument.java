package com.sleekydz86.core.file.document;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public record ListDocument(String title, String entityType, String query, List<DocumentColumn> columns,
                           Map<Enum<?>, String> labels) {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public String label(Enum<?> code) {
        return code == null ? "전체" : labels.getOrDefault(code, code.name());
    }

    List<DocumentCell> cells(Object[] values) {
        List<DocumentCell> cells = new ArrayList<>(columns.size());
        for (int i = 0; i < columns.size(); i++) {
            cells.add(cell(values[i], columns.get(i).align() == DocumentColumn.Align.RIGHT));
        }
        return cells;
    }

    private DocumentCell cell(Object value, boolean amount) {
        return switch (value) {
            case null -> DocumentCell.EMPTY;
            case LocalDateTime time -> DocumentCell.text(time.format(TIME));
            case Enum<?> code -> DocumentCell.text(label(code));
            case Number number -> amount ? DocumentCell.number(number) : DocumentCell.id(number);
            default -> DocumentCell.text(value.toString());
        };
    }
}
