package com.sleekydz86.core.file.document;

import org.apache.pdfbox.pdmodel.PDPageContentStream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ChartPainter {

    private static final String BLACK = "000000";
    private static final String WHITE = "ffffff";
    private static final String GRID = "e7e7e7";
    private static final String AXIS = "c2c2c2";
    private static final String NO_DATA = "자료가 없습니다.";
    private static final float GAP = 2 * PdfPen.MILLIMETER;
    private static final float TITLE = 20;
    private static final float SMALL = 7.5f;
    private static final float ROUND = 2;
    private static final int LABEL_LINES = 3;

    private final PdfPen pen;
    private final PDPageContentStream canvas;

    private ChartPainter(PdfPen pen) {
        this.pen = pen;
        this.canvas = pen.canvas();
    }

    static void paint(PdfPen pen, DocumentChart chart, float x, float top, float width, float height) throws IOException {
        ChartPainter painter = new ChartPainter(pen);
        float left = (width - GAP) * 0.6f;
        painter.bars(chart, x, top, left, height);
        painter.shares(chart, x + left + GAP, top, width - GAP - left, height);
    }

    private void bars(DocumentChart chart, float x, float top, float width, float height) throws IOException {
        frame(chart.barTitle(), x, top, width, height);
        long max = chart.bars().stream().mapToLong(DocumentChart.Bar::total).max().orElse(0);
        if (max == 0) {
            pen.text(List.of(NO_DATA), x, top, width, height, 9, false, DocumentColumn.Align.CENTER);
            return;
        }
        legend(chart.bars().getFirst().segments(), x, top, width);

        long step = step(max);
        long ceiling = (max + step - 1) / step * step;
        float axis = pen.width(number(ceiling), SMALL) + PdfPen.PADDING * 2 + 4;
        float plotLeft = x + axis;
        float plotWidth = width - axis - 8;
        float slot = plotWidth / chart.bars().size();
        List<List<String>> labels = new ArrayList<>();
        for (DocumentChart.Bar bar : chart.bars()) {
            labels.add(label(bar.label(), slot - 2));
        }
        float bottom = top - height + SMALL * PdfPen.LEADING * Math.max(2, labels.stream().mapToInt(List::size).max().orElse(1)) + 5;
        float plotHeight = top - TITLE - 12 - bottom;
        for (long tick = 0; tick <= ceiling; tick += step) {
            float level = bottom + plotHeight * tick / ceiling;
            stroke(tick == 0 ? AXIS : GRID);
            canvas.moveTo(plotLeft, level);
            canvas.lineTo(plotLeft + plotWidth, level);
            canvas.stroke();
            pen.text(List.of(number(tick)), x, level + 5, axis, 10, SMALL, false, DocumentColumn.Align.RIGHT);
        }
        stroke(BLACK);

        float barWidth = Math.min(slot * 0.6f, 24);
        for (int i = 0; i < chart.bars().size(); i++) {
            DocumentChart.Bar bar = chart.bars().get(i);
            float slotLeft = plotLeft + slot * i;
            float end = stack(bar, slotLeft + (slot - barWidth) / 2, bottom, barWidth, plotHeight / ceiling);
            pen.text(List.of(number(bar.total())), slotLeft - 10, end + 11, slot + 20, 10, 8, false, DocumentColumn.Align.CENTER);
            pen.text(labels.get(i), slotLeft - PdfPen.PADDING, bottom - 2, slot + PdfPen.PADDING * 2,
                    labels.get(i).size() * SMALL * PdfPen.LEADING, SMALL, false, DocumentColumn.Align.CENTER);
        }
    }

    private float stack(DocumentChart.Bar bar, float left, float bottom, float width, float scale) throws IOException {
        List<DocumentChart.Segment> filled = bar.segments().stream().filter(segment -> segment.value() > 0).toList();
        float level = bottom;
        for (int i = 0; i < filled.size(); i++) {
            float height = filled.get(i).value() * scale;
            boolean last = i == filled.size() - 1;
            float drawn = last || height < 2 ? height : height - 1;
            fill(filled.get(i).color());
            if (last && drawn > ROUND) {
                float right = left + width;
                float end = level + drawn;
                canvas.moveTo(left, level);
                canvas.lineTo(left, end - ROUND);
                canvas.curveTo(left, end - ROUND / 2, left + ROUND / 2, end, left + ROUND, end);
                canvas.lineTo(right - ROUND, end);
                canvas.curveTo(right - ROUND / 2, end, right, end - ROUND / 2, right, end - ROUND);
                canvas.lineTo(right, level);
                canvas.closePath();
            } else {
                canvas.addRect(left, level, width, drawn);
            }
            canvas.fill();
            level += height;
        }
        fill(BLACK);
        return level;
    }

    private void legend(List<DocumentChart.Segment> segments, float x, float top, float width) throws IOException {
        if (segments.size() < 2) {
            return;
        }
        float right = x + width - 6;
        for (int i = segments.size() - 1; i >= 0; i--) {
            DocumentChart.Segment segment = segments.get(i);
            float text = pen.width(segment.name(), 8);
            right -= text;
            pen.text(List.of(segment.name()), right - PdfPen.PADDING, top, text + PdfPen.PADDING * 2, TITLE, 8, false,
                    DocumentColumn.Align.LEFT);
            right -= 9;
            swatch(segment.color(), right, top - TITLE / 2 + 3);
            right -= 8;
        }
    }

    private void shares(DocumentChart chart, float x, float top, float width, float height) throws IOException {
        frame(chart.shareTitle(), x, top, width, height);
        long total = chart.shares().stream().mapToLong(DocumentChart.Segment::value).sum();
        if (total == 0) {
            pen.text(List.of(NO_DATA), x, top, width, height, 9, false, DocumentColumn.Align.CENTER);
            return;
        }
        float words = 0;
        for (DocumentChart.Segment segment : chart.shares()) {
            words = Math.max(words, pen.width(segment.name(), 8) + pen.width(share(segment, total), 8));
        }
        float radius = Math.min((height - TITLE - 16) / 2, Math.clamp((width - 40 - words) / 2, width * 0.14f, width * 0.21f));
        float centerX = x + 8 + radius;
        float centerY = top - TITLE - (height - TITLE) / 2 + 2;
        List<DocumentChart.Segment> filled = chart.shares().stream().filter(segment -> segment.value() > 0).toList();
        double from = Math.PI / 2;
        for (DocumentChart.Segment segment : filled) {
            double to = from - Math.PI * 2 * segment.value() / total;
            fill(segment.color());
            wedge(centerX, centerY, radius, from, to);
            canvas.fill();
            from = to;
        }
        if (filled.size() > 1) {
            stroke(WHITE);
            canvas.setLineWidth(1.2f);
            for (DocumentChart.Segment segment : filled) {
                canvas.moveTo(centerX, centerY);
                canvas.lineTo(centerX + radius * (float) Math.cos(from), centerY + radius * (float) Math.sin(from));
                canvas.stroke();
                from -= Math.PI * 2 * segment.value() / total;
            }
            canvas.setLineWidth(PdfPen.LINE);
            stroke(BLACK);
        }
        fill(BLACK);

        float line = 13;
        float textLeft = centerX + radius + 10;
        float textWidth = x + width - 6 - textLeft;
        float y = centerY + chart.shares().size() * line / 2;
        for (DocumentChart.Segment segment : chart.shares()) {
            String value = share(segment, total);
            float valueWidth = pen.width(value, 8);
            swatch(segment.color(), textLeft, y - line / 2 + 3);
            pen.text(List.of(shorten(segment.name(), textWidth - valueWidth - 14)), textLeft + 9 - PdfPen.PADDING, y,
                    textWidth, line, 8, false, DocumentColumn.Align.LEFT);
            pen.text(List.of(value), textLeft, y, textWidth + PdfPen.PADDING, line, 8, false, DocumentColumn.Align.RIGHT);
            y -= line;
        }
    }

    private void wedge(float centerX, float centerY, float radius, double from, double to) throws IOException {
        canvas.moveTo(centerX, centerY);
        canvas.lineTo(centerX + radius * (float) Math.cos(from), centerY + radius * (float) Math.sin(from));
        int parts = Math.max(1, (int) Math.ceil(Math.abs(to - from) / (Math.PI / 2)));
        double angle = (to - from) / parts;
        double reach = 4.0 / 3 * Math.tan(angle / 4) * radius;
        for (int i = 0; i < parts; i++) {
            double start = from + angle * i;
            double end = start + angle;
            canvas.curveTo(
                    (float) (centerX + radius * Math.cos(start) - reach * Math.sin(start)),
                    (float) (centerY + radius * Math.sin(start) + reach * Math.cos(start)),
                    (float) (centerX + radius * Math.cos(end) + reach * Math.sin(end)),
                    (float) (centerY + radius * Math.sin(end) - reach * Math.cos(end)),
                    (float) (centerX + radius * Math.cos(end)),
                    (float) (centerY + radius * Math.sin(end)));
        }
        canvas.closePath();
    }

    private void frame(String title, float x, float top, float width, float height) throws IOException {
        stroke(AXIS);
        pen.box(x, top, width, height);
        stroke(BLACK);
        pen.text(List.of(title), x + 3, top, width, TITLE, 9.5f, true, DocumentColumn.Align.LEFT);
    }

    private void swatch(String color, float x, float top) throws IOException {
        fill(color);
        canvas.addRect(x, top - 6, 6, 6);
        canvas.fill();
        fill(BLACK);
    }

    private List<String> label(String text, float limit) throws IOException {
        List<String> lines = pen.wrap(text, SMALL, limit);
        if (lines.size() <= LABEL_LINES) {
            return lines;
        }
        List<String> cut = new ArrayList<>(lines.subList(0, LABEL_LINES - 1));
        cut.add(pen.wrap(lines.get(LABEL_LINES - 1), SMALL, limit - pen.width("..", SMALL)).getFirst() + "..");
        return cut;
    }

    private String shorten(String text, float limit) throws IOException {
        List<String> lines = pen.wrap(text, 8, limit);
        return lines.size() == 1 ? text : pen.wrap(text, 8, limit - pen.width("...", 8)).getFirst() + "...";
    }

    private void fill(String color) throws IOException {
        List<Float> parts = parts(color);
        canvas.setNonStrokingColor(parts.get(0), parts.get(1), parts.get(2));
    }

    private void stroke(String color) throws IOException {
        List<Float> parts = parts(color);
        canvas.setStrokingColor(parts.get(0), parts.get(1), parts.get(2));
    }

    private static List<Float> parts(String color) {
        List<Float> parts = new ArrayList<>();
        for (int i = 0; i < 6; i += 2) {
            parts.add(Integer.parseInt(color.substring(i, i + 2), 16) / 255f);
        }
        return parts;
    }

    static long step(long max) {
        long unit = 1;
        while (unit * 50 < max) {
            unit *= 10;
        }
        for (long step : new long[]{unit, unit * 2, unit * 5}) {
            if (step * 5 >= max) {
                return step;
            }
        }
        return unit * 10;
    }

    private static String share(DocumentChart.Segment segment, long total) {
        return String.format(Locale.KOREA, "%,d (%.1f%%)", segment.value(), segment.value() * 100.0 / total);
    }

    private static String number(long value) {
        return String.format(Locale.KOREA, "%,d", value);
    }
}
