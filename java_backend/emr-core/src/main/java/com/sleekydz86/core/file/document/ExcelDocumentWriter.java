package com.sleekydz86.core.file.document;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.FontScheme;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.RegionUtil;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

final class ExcelDocumentWriter {

    private static final String FONT_NAME = "굴림";
    private static final String WIDTH_FONT_NAME = "굴림체";
    private static final int DIGIT_PIXELS = 6;
    private static final double PIXELS_PER_MILLIMETER = 1.03 * 96 / 25.4;
    private static final double INCH = 25.4;

    private final Workbook workbook;
    private final Sheet sheet;
    private final Map<String, CellStyle> styles = new HashMap<>();

    private ExcelDocumentWriter(XSSFWorkbook workbook) {
        XSSFFont normal = workbook.getFontAt(0);
        normal.setScheme(FontScheme.NONE);
        normal.setFontName(WIDTH_FONT_NAME);
        normal.setFontHeightInPoints((short) 9);
        this.workbook = workbook;
        this.sheet = workbook.createSheet("Sheet1");
    }

    static void write(DocumentReport report, OutputStream out) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            new ExcelDocumentWriter(workbook).build(report);
            workbook.write(out);
        }
    }

    private void build(DocumentReport report) throws IOException {
        DocumentTable first = report.tables().getFirst();
        int last = first.columns().size() - 1;
        double width = report.fullWidth();
        double[] widths = first.columnWidths(width * PIXELS_PER_MILLIMETER);
        for (int i = 0; i <= last; i++) {
            sheet.setColumnWidth(i, (int) Math.min(255 * 256, Math.round(Math.round(widths[i]) * 256.0 / DIGIT_PIXELS)));
        }

        addRow(0, 38);
        merge(0, 0, 0, last, report.title(), style("title", 23, true, HorizontalAlignment.CENTER, true, null), true);
        int index = 1;
        if (report.condition() != null) {
            addRow(index, 17);
            merge(index, index, 0, last, report.condition(), style("unit", 9, false, HorizontalAlignment.RIGHT, false, null), false);
            index++;
        }
        for (DocumentPart part : report.parts()) {
            index = switch (part) {
                case DocumentTable table -> addTable(table, index, width);
                case DocumentChart chart -> addChart(chart, index, last, width);
            };
        }
        setPage(report);
        if (report.parts().size() == 1 && !first.isSection()) {
            repeatHeader(first, report.condition() == null ? 2 : 3);
        }
    }

    private int addTable(DocumentTable source, int top, double width) {
        List<DocumentColumn> columns = source.columns();
        int last = columns.size() - 1;
        int index = top;
        if (source.isSection()) {
            addRow(index++, 6);
        }
        addRow(index, 17);
        CellStyle caption = source.isSection() ? style("section", 11, true, HorizontalAlignment.LEFT, false, null)
                : style("condition", 9, false, HorizontalAlignment.LEFT, false, null);
        if (last > 0) {
            merge(index, index, 0, last - 1, source.isSection() ? source.title() : source.condition(), caption, false);
        }
        put(index, last, source.unit(), style("unit", 9, false, HorizontalAlignment.RIGHT, false, null));

        index = addHeader(source, index + 1, width);
        for (List<DocumentCell> cells : source.rows()) {
            addCells(index++, 13.5f, columns, cells, false);
        }
        if (source.rows().isEmpty()) {
            addRow(index, 22);
            merge(index, index, 0, last, DocumentTable.NO_ROWS, style("empty", 9, false, HorizontalAlignment.CENTER, true, null), true);
            index++;
        }
        if (source.total() != null) {
            addCells(index++, 18, columns, source.total(), true);
        }
        if (source.note() != null) {
            addRow(index, 17);
            put(index++, 0, source.note(), style("condition", 9, false, HorizontalAlignment.LEFT, false, null));
        }
        return index;
    }

    private int addChart(DocumentChart chart, int top, int last, double width) throws IOException {
        int pixels = IntStream.rangeClosed(0, last).map(this::pixels).sum();
        double height = pixels * 0.75 * DocumentChart.HEIGHT / width;
        addRow(top, 8);
        addRow(top + 1, (float) height);
        ClientAnchor anchor = workbook.getCreationHelper().createClientAnchor();
        anchor.setCol1(0);
        anchor.setRow1(top + 1);
        anchor.setCol2(last);
        anchor.setRow2(top + 1);
        anchor.setDx2(Units.pixelToEMU(pixels(last) - 1));
        anchor.setDy2(Units.toEMU(height - 1));
        sheet.createDrawingPatriarch().createPicture(anchor, workbook.addPicture(chart.png(width), Workbook.PICTURE_TYPE_PNG));
        return top + 2;
    }

    private int pixels(int column) {
        return Math.round(sheet.getColumnWidth(column) / 256f * DIGIT_PIXELS);
    }

    private int addHeader(DocumentTable source, int top, double width) {
        CellStyle head = style("head", source.headSize(width), true, HorizontalAlignment.CENTER, true, null);
        List<DocumentColumn> columns = source.columns();
        boolean grouped = source.hasGroups();
        addRow(top, grouped ? 18 : Math.max(22, source.headLines(width) * 13 + 4));
        if (grouped) {
            addRow(top + 1, 18);
        }
        for (int i = 0; i < columns.size(); i++) {
            DocumentColumn column = columns.get(i);
            if (column.group() == null) {
                merge(top, grouped ? top + 1 : top, i, i, column.title(), head, true);
                continue;
            }
            if (source.groupSpan(i) > 0) {
                merge(top, top, i, i + source.groupSpan(i) - 1, column.group(), head, true);
            }
            put(top + 1, i, column.title(), head);
        }
        return grouped ? top + 2 : top + 1;
    }

    private void addCells(int index, float height, List<DocumentColumn> columns, List<DocumentCell> cells, boolean bold) {
        Row row = addRow(index, height);
        for (int i = 0; i < columns.size(); i++) {
            DocumentCell value = cells.get(i);
            HorizontalAlignment align = switch (columns.get(i).align()) {
                case LEFT -> HorizontalAlignment.LEFT;
                case CENTER -> HorizontalAlignment.CENTER;
                case RIGHT -> HorizontalAlignment.RIGHT;
            };
            Cell cell = row.createCell(i);
            cell.setCellStyle(style("cell", bold ? 10 : 9, bold, align, true, value.pattern()));
            if (value.number() != null) {
                cell.setCellValue(value.number().doubleValue());
            } else {
                cell.setCellValue(value.text());
            }
        }
    }

    private void repeatHeader(DocumentTable table, int top) {
        int bottom = table.hasGroups() ? top + 1 : top;
        sheet.setRepeatingRows(new CellRangeAddress(top, bottom, -1, -1));
        sheet.createFreezePane(0, bottom + 1);
    }

    private void setPage(DocumentReport report) {
        sheet.setFitToPage(true);
        sheet.setHorizontallyCenter(report.singlePage());
        PrintSetup print = sheet.getPrintSetup();
        print.setPaperSize(PrintSetup.A4_PAPERSIZE);
        print.setLandscape(!report.portrait());
        print.setFitWidth((short) 1);
        print.setFitHeight((short) (report.fitsOnePage() ? 1 : 0));
        sheet.setMargin(PageMargin.LEFT, DocumentReport.SIDE / INCH);
        sheet.setMargin(PageMargin.RIGHT, DocumentReport.SIDE / INCH);
        sheet.setMargin(PageMargin.TOP, DocumentReport.TOP / INCH);
        sheet.setMargin(PageMargin.BOTTOM, DocumentReport.BOTTOM / INCH);
        sheet.setMargin(PageMargin.FOOTER, 6 / INCH);
        sheet.getFooter().setCenter("&P / &N");
    }

    private Row addRow(int index, float height) {
        Row row = sheet.createRow(index);
        row.setHeightInPoints(height);
        return row;
    }

    private void merge(int top, int bottom, int left, int right, String text, CellStyle style, boolean lined) {
        put(top, left, text, style);
        if (top == bottom && left == right) {
            return;
        }
        CellRangeAddress region = new CellRangeAddress(top, bottom, left, right);
        sheet.addMergedRegion(region);
        if (lined) {
            RegionUtil.setBorderTop(BorderStyle.THIN, region, sheet);
            RegionUtil.setBorderBottom(BorderStyle.THIN, region, sheet);
            RegionUtil.setBorderLeft(BorderStyle.THIN, region, sheet);
            RegionUtil.setBorderRight(BorderStyle.THIN, region, sheet);
        }
    }

    private void put(int row, int column, String text, CellStyle style) {
        Cell cell = sheet.getRow(row).createCell(column);
        cell.setCellValue(text == null ? "" : text);
        cell.setCellStyle(style);
    }

    private CellStyle style(String name, int size, boolean bold, HorizontalAlignment align, boolean lined, String pattern) {
        return styles.computeIfAbsent(name + size + bold + align + lined + pattern, key -> {
            Font font = workbook.createFont();
            font.setFontName(FONT_NAME);
            font.setFontHeightInPoints((short) size);
            font.setBold(bold);
            CellStyle style = workbook.createCellStyle();
            style.setFont(font);
            style.setAlignment(align);
            style.setVerticalAlignment(VerticalAlignment.CENTER);
            style.setShrinkToFit(name.equals("cell"));
            style.setWrapText(name.equals("head"));
            if (lined) {
                style.setBorderTop(BorderStyle.THIN);
                style.setBorderBottom(BorderStyle.THIN);
                style.setBorderLeft(BorderStyle.THIN);
                style.setBorderRight(BorderStyle.THIN);
            }
            if (pattern != null) {
                style.setDataFormat(workbook.createDataFormat().getFormat(pattern));
            }
            return style;
        });
    }
}
