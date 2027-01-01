package com.sleekydz86.core.file.document;

import org.apache.pdfbox.multipdf.PDFMergerUtility;
import com.sleekydz86.core.file.document.DocumentColumn.Align;
import com.sleekydz86.core.file.document.PaperSheet.Cell;
import com.sleekydz86.core.file.document.PaperSheet.Kind;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class PaperPdf {

    private static final float SIDE = 15 * PdfPen.MILLIMETER;
    private static final float BOTTOM = 18 * PdfPen.MILLIMETER;
    private static final float TEXT = 9.5f;
    private static final float LINE = TEXT * PdfPen.LEADING;
    private static final float TITLE = 22;
    private static final float ROW = 20;
    private static final float GAP = 6;
    private static final float RECEIPT_ROW = 16;
    private static final float SPACE = 6;
    private static final float RECEIPT_SPACE = 4;
    private static final float BESIDE = 0.145f;
    private static final float SIGNATURE_WIDTH = 40 * PdfPen.MILLIMETER;
    private static final float SIGNATURE_HEIGHT = 34;
    private static final float SCREEN_DPI = 110;

    private record Look(Color line, Color label, Color head, boolean sides, float row, float space) {
    }

    private record Placed(Cell cell, int row, int column, List<String> lines) {
    }

    private final PDDocument document;
    private final PdfPen pen;
    private final PDRectangle size;
    private final float full;
    private final Look look;
    private final byte[] signature;
    private final String issued;
    private float y;
    private List<String> heading;
    private float[] headingShares;

    private PaperPdf(PDDocument document, PaperSheet.Style style, byte[] signature, String issued) throws IOException {
        this.document = document;
        this.pen = new PdfPen(document);
        this.signature = signature;
        this.issued = issued;
        this.size = style == PaperSheet.Style.STATEMENT
                ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()) : PDRectangle.A4;
        this.full = size.getWidth() - SIDE * 2;
        this.look = switch (style) {
            case PRESCRIPTION -> new Look(new Color(74, 121, 186), Color.WHITE, new Color(190, 215, 243), true, ROW, SPACE);
            case STATEMENT -> new Look(new Color(110, 110, 110), new Color(240, 240, 240), new Color(226, 226, 226), true, ROW, SPACE);
            case OPINION -> new Look(new Color(200, 198, 170), new Color(245, 245, 236), new Color(224, 222, 200), false, ROW, SPACE);
            case RECEIPT -> new Look(new Color(110, 110, 110), new Color(240, 240, 240), new Color(226, 226, 226), true, RECEIPT_ROW, RECEIPT_SPACE);
        };
        newPage();
    }

    public static byte[] write(PaperSheet sheet, byte[] signature, String issued, String mark) throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle(sheet.title());
            PaperPdf paper = new PaperPdf(document, sheet.style(), signature, issued);
            paper.draw(sheet);
            paper.pen.canvas().close();
            number(document, paper.pen, sheet);
            stamp(document, paper.pen, mark);
            return bytes(document);
        }
    }

    public static byte[] merge(List<byte[]> files) throws IOException {
        try (PDDocument merged = new PDDocument()) {
            PDFMergerUtility merger = new PDFMergerUtility();
            for (byte[] file : files) {
                try (PDDocument document = Loader.loadPDF(file)) {
                    merger.appendDocument(merged, document);
                }
            }
            return bytes(merged);
        }
    }

    public static List<byte[]> pages(byte[] pdf, String mark) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            if (mark != null) {
                stamp(document, new PdfPen(document), mark);
                return pages(bytes(document), null);
            }
            PDFRenderer renderer = new PDFRenderer(document);
            List<byte[]> pages = new ArrayList<>();
            for (int i = 0; i < document.getNumberOfPages(); i++) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(renderer.renderImageWithDPI(i, SCREEN_DPI, ImageType.RGB), "png", out);
                pages.add(out.toByteArray());
            }
            return pages;
        }
    }

    private void draw(PaperSheet sheet) throws IOException {
        String title = String.join(" ", sheet.title().split(""));
        pen.text(List.of(title), SIDE, y, full, TITLE * 2, TITLE, true, Align.CENTER);
        y -= TITLE * 2 + GAP;
        for (PaperSheet.Block block : sheet.blocks()) {
            switch (block) {
                case PaperSheet.Grid grid -> grid(grid);
                case PaperSheet.Table table -> table(table);
                case PaperSheet.Section section -> section(section);
            }
        }
        if (signature != null) {
            need(ROW);
            pen.text(List.of(PaperSheet.IMAGE_SIGNATURE_NOTE), SIDE, y, full, ROW, 8, false, Align.LEFT);
        }
    }

    private void grid(PaperSheet.Grid grid) throws IOException {
        float[] left = edges(grid.widths());
        int rows = grid.rows().size();
        boolean[][] taken = new boolean[rows][grid.widths().size()];
        List<Placed> cells = new ArrayList<>();
        float[] heights = new float[rows];
        for (int row = 0; row < rows; row++) {
            heights[row] = look.row();
            int column = 0;
            for (Cell cell : grid.rows().get(row)) {
                while (taken[row][column]) {
                    column++;
                }
                for (int r = row; r < row + cell.rows(); r++) {
                    for (int c = column; c < column + cell.columns(); c++) {
                        taken[r][c] = true;
                    }
                }
                String text = cell.kind() == Kind.ISSUED ? issued : cell.text();
                cells.add(new Placed(cell, row, column, lines(text, left[column + cell.columns()] - left[column])));
                column += cell.columns();
            }
        }
        for (Placed placed : cells) {
            int last = placed.row() + placed.cell().rows() - 1;
            float wanted = placed.lines().size() * LINE + look.space();
            if (placed.cell().kind() == Kind.SIGNATURE) {
                wanted = Math.max(wanted, SIGNATURE_HEIGHT + 4);
            }
            heights[last] += Math.max(0, wanted - sum(heights, placed.row(), last + 1));
        }
        need(sum(heights, 0, rows));
        for (Placed placed : cells) {
            Cell cell = placed.cell();
            float x = SIDE + left[placed.column()];
            float width = left[placed.column() + cell.columns()] - left[placed.column()];
            float top = y - sum(heights, 0, placed.row());
            float height = sum(heights, placed.row(), placed.row() + cell.rows());
            if (cell.kind() == Kind.LABEL) {
                frame(x, top, width, height, look.label());
            } else if (cell.kind() == Kind.VALUE || cell.kind() == Kind.SIGNATURE && look.sides()) {
                frame(x, top, width, height, null);
            }
            pen.text(placed.lines(), x, top, width, height, TEXT, cell.kind() == Kind.LABEL, cell.align());
            if (cell.kind() == Kind.SIGNATURE) {
                signature(x, top, width, height);
            }
        }
        y -= sum(heights, 0, rows);
    }

    private void signature(float x, float top, float width, float height) throws IOException {
        if (signature == null) {
            pen.text(List.of("(서명 또는 날인)"), x, top, width, height, 8, false, Align.RIGHT);
            return;
        }
        PDImageXObject image = PDImageXObject.createFromByteArray(document, signature, "signature");
        float scale = Math.min(Math.min(SIGNATURE_WIDTH, width * 0.6f) / image.getWidth(), SIGNATURE_HEIGHT / image.getHeight());
        float wide = image.getWidth() * scale;
        float tall = image.getHeight() * scale;
        pen.canvas().drawImage(image, x + width - wide - 6, top - height + (height - tall) / 2, wide, tall);
    }

    private void table(PaperSheet.Table table) throws IOException {
        float[] shares = new float[table.columns().size()];
        for (int i = 0; i < shares.length; i++) {
            shares[i] = table.columns().get(i).width();
        }
        need(ROW * 4);
        headingShares = shares;
        heading = table.columns().stream().map(DocumentColumn::title).toList();
        repeatHeading();
        for (List<String> row : table.rows()) {
            row(row, shares, table.columns());
        }
        heading = null;
        for (int i = table.rows().size(); i < table.leastRows() && y - ROW >= BOTTOM; i++) {
            row(table.columns().stream().map(column -> "").toList(), shares, table.columns());
        }
    }

    private void row(List<String> texts, float[] shares, List<DocumentColumn> columns) throws IOException {
        float sum = sum(shares, 0, shares.length);
        List<List<String>> wrapped = new ArrayList<>();
        int most = 1;
        for (int i = 0; i < shares.length; i++) {
            List<String> lines = lines(texts.get(i), full * shares[i] / sum);
            wrapped.add(lines);
            most = Math.max(most, lines.size());
        }
        float whole = most * LINE + 6;
        need(whole <= size.getHeight() - SIDE - BOTTOM - ROW * 3 ? Math.max(ROW, whole) : ROW * 3);
        for (int from = 0; from < most; ) {
            int count = Math.min(most - from, Math.max(1, (int) ((y - BOTTOM - 6) / LINE)));
            float height = Math.max(ROW, count * LINE + 6);
            float x = SIDE;
            for (int i = 0; i < shares.length; i++) {
                List<String> lines = wrapped.get(i);
                float width = full * shares[i] / sum;
                frame(x, y, width, height, columns == null ? look.head() : null);
                pen.text(lines.subList(Math.min(from, lines.size()), Math.min(from + count, lines.size())), x, y, width, height,
                        TEXT, columns == null, columns == null ? Align.CENTER : columns.get(i).align());
                x += width;
            }
            y -= height;
            from += count;
            if (from < most) {
                newPage();
            }
        }
    }

    private void section(PaperSheet.Section section) throws IOException {
        float label = section.beside() ? full * BESIDE : 0;
        need(Math.max(ROW * 3, section.leastHeight()));
        if (!section.beside()) {
            frame(SIDE, y, full, ROW, look.head());
            pen.text(List.of(section.label()), SIDE, y, full, ROW, TEXT, true, Align.LEFT);
            y -= ROW;
        }
        List<String> left = lines(section.value(), full - label);
        float least = section.leastHeight();
        do {
            int fit = Math.max(1, (int) ((y - BOTTOM - 8) / LINE));
            List<String> part = left.subList(0, Math.min(fit, left.size()));
            left = left.subList(part.size(), left.size());
            float height = Math.max(part.size() * LINE + 8, least);
            least = 0;
            if (section.beside()) {
                frame(SIDE, y, label, height, look.label());
                pen.text(lines(section.label(), label), SIDE, y, label, height, TEXT, true, Align.CENTER);
            }
            frame(SIDE + label, y, full - label, height, null);
            pen.text(part, SIDE + label, y, full - label, part.size() * LINE + 8, TEXT, false, Align.LEFT);
            y -= height;
            if (!left.isEmpty()) {
                newPage();
            }
        } while (!left.isEmpty());
    }

    private void frame(float x, float top, float width, float height, Color fill) throws IOException {
        PDPageContentStream canvas = pen.canvas();
        canvas.saveGraphicsState();
        if (fill != null) {
            canvas.setNonStrokingColor(fill);
            canvas.addRect(x, top - height, width, height);
            canvas.fill();
        }
        canvas.setStrokingColor(look.line());
        if (look.sides()) {
            canvas.addRect(x, top - height, width, height);
        } else {
            canvas.moveTo(x, top);
            canvas.lineTo(x + width, top);
            canvas.moveTo(x, top - height);
            canvas.lineTo(x + width, top - height);
        }
        canvas.stroke();
        canvas.restoreGraphicsState();
    }

    private float[] edges(List<Integer> widths) {
        float sum = widths.stream().mapToInt(Integer::intValue).sum();
        float[] left = new float[widths.size() + 1];
        for (int i = 0; i < widths.size(); i++) {
            left[i + 1] = left[i] + full * widths.get(i) / sum;
        }
        return left;
    }

    private static float sum(float[] values, int from, int to) {
        float sum = 0;
        for (int i = from; i < to; i++) {
            sum += values[i];
        }
        return sum;
    }

    private List<String> lines(String text, float width) throws IOException {
        List<String> lines = new ArrayList<>();
        for (String line : text.replace('\t', ' ').split("\\R", -1)) {
            lines.addAll(pen.wrap(line, TEXT, width - PdfPen.PADDING * 2));
        }
        return lines;
    }

    private void need(float height) throws IOException {
        if (y - height < BOTTOM) {
            newPage();
        }
    }

    private void newPage() throws IOException {
        if (pen.canvas() != null) {
            pen.canvas().close();
        }
        PDPage page = new PDPage(size);
        document.addPage(page);
        pen.use(new PDPageContentStream(document, page));
        y = size.getHeight() - SIDE;
        repeatHeading();
    }

    private void repeatHeading() throws IOException {
        if (heading == null) {
            return;
        }
        List<String> titles = heading;
        heading = null;
        row(titles, headingShares, null);
        heading = titles;
    }

    private static void number(PDDocument document, PdfPen pen, PaperSheet sheet) throws IOException {
        int pages = document.getNumberOfPages();
        for (int i = 0; i < pages; i++) {
            try (PDPageContentStream canvas = new PDPageContentStream(document, document.getPage(i),
                    PDPageContentStream.AppendMode.APPEND, true, true)) {
                pen.use(canvas);
                pen.text(List.of(sheet.title() + " " + sheet.number() + "   " + (i + 1) + " / " + pages + " 쪽"),
                        SIDE, BOTTOM - 8, document.getPage(i).getMediaBox().getWidth() - SIDE * 2, ROW, 8, false, Align.CENTER);
            }
        }
    }

    private static void stamp(PDDocument document, PdfPen pen, String mark) throws IOException {
        if (mark == null) {
            return;
        }
        for (PDPage page : document.getPages()) {
            try (PDPageContentStream canvas = new PDPageContentStream(document, page,
                    PDPageContentStream.AppendMode.APPEND, true, true)) {
                pen.stamp(canvas, mark, page.getMediaBox());
            }
        }
    }

    private static byte[] bytes(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }
}
