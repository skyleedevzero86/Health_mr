package com.sleekydz86.core.file.document;

import java.util.List;
import java.util.stream.IntStream;

public record DocumentTable(String title, String condition, String unit, List<DocumentColumn> columns,
                            List<List<DocumentCell>> rows, List<DocumentCell> total, String note)
        implements DocumentPart {

    static final String NO_ROWS = "조회된 내용이 없습니다.";
    static final double GAP = 2;
    static final double LINE = 6;
    static final double HEAD = 8;
    static final double GROUPED_HEAD = 6.5;
    static final double ROW = 4.5;
    static final double TOTAL = 6.3;
    static final double EMPTY = 8;

    public DocumentTable {
        columns = List.copyOf(columns);
        rows = List.copyOf(rows);
        int size = columns.size();
        if (size == 0 || rows.stream().anyMatch(row -> row.size() != size) || total != null && total.size() != size) {
            throw new IllegalArgumentException("머리글과 칸의 수가 다릅니다.");
        }
    }

    @Override
    public double height(double width) {
        double[] widths = columnWidths(width);
        double body = rows.isEmpty() ? EMPTY : rows.stream().mapToDouble(row -> Math.max(ROW, textHeight(9,
                IntStream.range(0, widths.length).map(i -> lines(row.get(i).text(), 9, widths[i])).max().orElse(1)))).sum();
        return (isSection() ? GAP : 0) + LINE + (hasGroups() ? GROUPED_HEAD * 2 : Math.max(HEAD, textHeight(headSize(width), headLines(width))))
                + body + (total == null ? 0 : TOTAL) + (note == null ? 0 : LINE);
    }

    int headSize(double width) {
        return headLines(10, width).sum() > headLines(9, width).sum() ? 9 : 10;
    }

    int headLines(double width) {
        return headLines(headSize(width), width).max().orElse(1);
    }

    private IntStream headLines(int size, double width) {
        double[] widths = columnWidths(width);
        return IntStream.range(0, widths.length).map(i -> lines(columns.get(i).title(), size, widths[i]));
    }

    private static double textHeight(int size, int lines) {
        return (lines * size * PdfPen.LEADING + 2) / PdfPen.MILLIMETER;
    }

    private static int lines(String text, int size, double millimeters) {
        double limit = millimeters * PdfPen.MILLIMETER - PdfPen.PADDING * 2;
        double used = 0;
        int lines = 1;
        for (int point : text.codePoints().toArray()) {
            double letter = point > 0x7F ? size : size * 0.55;
            if (used > 0 && used + letter > limit) {
                lines++;
                used = 0;
            }
            used += letter;
        }
        return lines;
    }

    boolean isSection() {
        return condition == null;
    }

    boolean hasGroups() {
        return columns.stream().anyMatch(column -> column.group() != null);
    }

    int groupSpan(int index) {
        String group = columns.get(index).group();
        if (group == null) {
            return 1;
        }
        if (index > 0 && group.equals(columns.get(index - 1).group())) {
            return 0;
        }
        int end = index + 1;
        while (end < columns.size() && group.equals(columns.get(end).group())) {
            end++;
        }
        return end - index;
    }

    double[] columnWidths(double available) {
        double sum = columns.stream().mapToInt(DocumentColumn::width).sum();
        return columns.stream().mapToDouble(column -> available * column.width() / sum).toArray();
    }
}
