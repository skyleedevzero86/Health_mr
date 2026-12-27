package com.sleekydz86.core.file.document;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.util.Matrix;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import static com.sleekydz86.core.file.document.PdfPen.MILLIMETER;
import static com.sleekydz86.core.file.document.PdfPen.PADDING;

final class PdfDocumentWriter {

    private static final float SIDE = (float) DocumentReport.SIDE * MILLIMETER;
    private static final float LINE = (float) DocumentTable.LINE * MILLIMETER;
    private static final float ROW = (float) DocumentTable.ROW * MILLIMETER;

    private final PDDocument document;
    private final DocumentReport report;
    private final PdfPen pen;
    private final float scale;
    private final float side;
    private final float width;
    private PDPageContentStream canvas;
    private int headSize;
    private float y;

    private PdfDocumentWriter(PDDocument document, DocumentReport report) throws IOException {
        this.document = document;
        this.report = report;
        this.pen = new PdfPen(document);
        this.scale = (float) report.scale();
        this.side = SIDE / scale;
        this.width = (float) report.width() * MILLIMETER / scale;
    }

    static void write(DocumentReport report, OutputStream out) throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle(report.title());
            new PdfDocumentWriter(document, report).build();
            document.save(out);
        }
    }

    private void build() throws IOException {
        addPage();
        try {
            float titleHeight = (float) DocumentReport.TITLE * MILLIMETER;
            pen.box(side, y, width, titleHeight);
            pen.text(List.of(report.title()), side, y, width, titleHeight, 23, true, DocumentColumn.Align.CENTER);
            y -= titleHeight;
            if (report.condition() != null) {
                pen.text(List.of(report.condition()), side, y, width, LINE, 9, false, DocumentColumn.Align.RIGHT);
                y -= LINE;
            }
            for (DocumentPart part : report.parts()) {
                switch (part) {
                    case DocumentTable table -> addTable(table);
                    case DocumentChart chart -> addChart(chart);
                }
            }
        } finally {
            canvas.close();
        }
        addPageNumbers();
    }

    private void addPage() throws IOException {
        if (canvas != null) {
            canvas.close();
        }
        PDPage page = new PDPage(report.portrait() ? PDRectangle.A4
                : new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()));
        document.addPage(page);
        canvas = new PDPageContentStream(document, page);
        canvas.transform(Matrix.getScaleInstance(scale, scale));
        pen.use(canvas);
        y = (page.getMediaBox().getHeight() - (float) DocumentReport.TOP * MILLIMETER) / scale;
    }

    private boolean turnPage(float height) throws IOException {
        if (y - height >= (float) DocumentReport.BOTTOM * MILLIMETER / scale) {
            return false;
        }
        addPage();
        return true;
    }

    private void addTable(DocumentTable table) throws IOException {
        headSize = table.headSize(report.fullWidth());
        double[] measured = table.columnWidths(width);
        float[] widths = new float[measured.length];
        for (int i = 0; i < measured.length; i++) {
            widths[i] = (float) measured[i];
        }
        if (table.isSection()) {
            y -= (float) DocumentTable.GAP * MILLIMETER;
            turnPage(LINE + 13 * MILLIMETER + ROW);
            pen.text(List.of(table.title()), side - PADDING, y, width, LINE, 11, true, DocumentColumn.Align.LEFT);
        } else {
            pen.text(List.of(table.condition()), side, y, width, LINE, 9, false, DocumentColumn.Align.LEFT);
        }
        pen.text(List.of(table.unit()), side, y, width, LINE, 9, false, DocumentColumn.Align.RIGHT);
        y -= LINE;
        addHeader(table, widths);
        for (List<DocumentCell> cells : table.rows()) {
            addRow(table, widths, cells, 9, false, ROW);
        }
        if (table.rows().isEmpty()) {
            float height = (float) DocumentTable.EMPTY * MILLIMETER;
            pen.box(side, y, width, height);
            pen.text(List.of(DocumentTable.NO_ROWS), side, y, width, height, 9, false, DocumentColumn.Align.CENTER);
            y -= height;
        }
        if (table.total() != null) {
            addRow(table, widths, table.total(), 10, true, (float) DocumentTable.TOTAL * MILLIMETER);
        }
        if (table.note() != null) {
            turnPage(LINE);
            pen.text(List.of(table.note()), side, y, width, LINE, 9, false, DocumentColumn.Align.LEFT);
            y -= LINE;
        }
    }

    private void addChart(DocumentChart chart) throws IOException {
        float height = (float) DocumentChart.HEIGHT * MILLIMETER;
        y -= (float) DocumentChart.GAP * MILLIMETER;
        turnPage(height);
        ChartPainter.paint(pen, chart, side, y, width, height);
        y -= height;
    }

    private void addHeader(DocumentTable table, float[] widths) throws IOException {
        boolean grouped = table.hasGroups();
        float height = grouped ? (float) DocumentTable.GROUPED_HEAD * MILLIMETER : headHeight(table, widths);
        float x = side;
        for (int i = 0; i < widths.length; i++) {
            DocumentColumn column = table.columns().get(i);
            int span = table.groupSpan(i);
            if (column.group() == null) {
                headCell(column.title(), x, y, widths[i], grouped ? height * 2 : height);
            } else {
                if (span > 0) {
                    float sum = 0;
                    for (int k = i; k < i + span; k++) {
                        sum += widths[k];
                    }
                    headCell(column.group(), x, y, sum, height);
                }
                headCell(column.title(), x, y - height, widths[i], height);
            }
            x += widths[i];
        }
        y -= grouped ? height * 2 : height;
    }

    private float headHeight(DocumentTable table, float[] widths) throws IOException {
        float height = (float) DocumentTable.HEAD * MILLIMETER;
        for (int i = 0; i < widths.length; i++) {
            int lines = pen.wrap(table.columns().get(i).title(), headSize, widths[i] - PADDING * 2).size();
            height = Math.max(height, lines * headSize * PdfPen.LEADING + 2);
        }
        return height;
    }

    private void headCell(String title, float x, float top, float cellWidth, float height) throws IOException {
        List<String> lines = pen.wrap(title, headSize, cellWidth - PADDING * 2);
        float size = lines.size() * headSize * PdfPen.LEADING > height ? 8 : headSize;
        pen.box(x, top, cellWidth, height);
        pen.text(size == headSize ? lines : pen.wrap(title, size, cellWidth - PADDING * 2), x, top, cellWidth, height, size, true,
                DocumentColumn.Align.CENTER);
    }

    private void addRow(DocumentTable table, float[] widths, List<DocumentCell> cells, float size, boolean bold, float minimum)
            throws IOException {
        List<List<String>> lines = new ArrayList<>();
        float height = minimum;
        for (int i = 0; i < widths.length; i++) {
            List<String> wrapped = pen.wrap(cells.get(i).text(), size, widths[i] - PADDING * 2);
            lines.add(wrapped);
            height = Math.max(height, wrapped.size() * size * PdfPen.LEADING + 2);
        }
        if (turnPage(height)) {
            addHeader(table, widths);
        }
        float x = side;
        for (int i = 0; i < widths.length; i++) {
            pen.box(x, y, widths[i], height);
            pen.text(lines.get(i), x, y, widths[i], height, size, bold, table.columns().get(i).align());
            x += widths[i];
        }
        y -= height;
    }

    private void addPageNumbers() throws IOException {
        int total = document.getNumberOfPages();
        for (int i = 0; i < total; i++) {
            try (PDPageContentStream footer = new PDPageContentStream(document, document.getPage(i), AppendMode.APPEND, true, true)) {
                pen.use(footer);
                pen.text(List.of((i + 1) + " / " + total), SIDE, 11 * MILLIMETER, width * scale, 5 * MILLIMETER, 9, false,
                        DocumentColumn.Align.CENTER);
            }
        }
    }
}
