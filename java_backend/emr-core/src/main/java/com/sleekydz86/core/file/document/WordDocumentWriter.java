package com.sleekydz86.core.file.document;

import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.util.Units;
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.TableRowHeightRule;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDocDefaults;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTFonts;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPBdr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSpacing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTStyles;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTabStop;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblWidth;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblBorders;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STPageOrientation;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTabJc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblLayoutType;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.util.List;

final class WordDocumentWriter {

    private static final String FONT_NAME = "굴림";
    private static final int BODY_SIZE = 9;
    private static final int BORDER = 4;
    private static final double ROW = 4.2;
    private static final int LONG_SIDE = 16838;
    private static final int SHORT_SIDE = 11906;
    private static final int SIDE = twips(DocumentReport.SIDE);

    private final XWPFDocument document;
    private final DocumentReport report;
    private final int width;
    private final double scale;
    private DocumentTable source;
    private int headSize;
    private int[] widths;

    private WordDocumentWriter(XWPFDocument document, DocumentReport report) {
        this.document = document;
        this.report = report;
        this.width = (report.portrait() ? SHORT_SIDE : LONG_SIDE) - SIDE * 2;
        this.scale = report.scale();
    }

    static void write(DocumentReport report, OutputStream out) throws IOException {
        try (XWPFDocument document = new XWPFDocument()) {
            new WordDocumentWriter(document, report).build();
            document.write(out);
        }
    }

    private void build() throws IOException {
        setDefaults();
        setPage();
        addTitle();
        if (report.condition() != null) {
            write(document.createParagraph(), report.condition(), 9, false, ParagraphAlignment.RIGHT);
        }
        for (DocumentPart part : report.parts()) {
            switch (part) {
                case DocumentTable table -> {
                    source = table;
                    headSize = table.headSize(report.fullWidth());
                    double[] measured = table.columnWidths(width);
                    widths = new int[measured.length];
                    for (int i = 0; i < measured.length; i++) {
                        widths[i] = (int) Math.round(measured[i]);
                    }
                    addCaption();
                    addTable();
                    addNote();
                }
                case DocumentChart chart -> addChart(chart);
            }
        }
        addPageNumber();
    }

    private void addNote() {
        XWPFParagraph note = document.createParagraph();
        if (source.note() == null) {
            write(note, "", 1, false, ParagraphAlignment.LEFT);
        } else {
            write(note, source.note(), 9, false, ParagraphAlignment.LEFT);
            note.setSpacingBefore(scaled(60));
        }
    }

    private void addChart(DocumentChart chart) throws IOException {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setSpacingBetween(1, LineSpacingRule.AUTO);
        paragraph.setSpacingBefore(scaled(120));
        try {
            paragraph.createRun().addPicture(new ByteArrayInputStream(chart.png(report.fullWidth())), XWPFDocument.PICTURE_TYPE_PNG,
                    chart.barTitle() + ".png", Units.toEMU(width / 20.0), Units.toEMU(DocumentChart.HEIGHT * scale * 72 / 25.4));
        } catch (InvalidFormatException e) {
            throw new IOException("워드 문서에 그래프를 넣지 못했습니다.", e);
        }
    }

    private void setDefaults() {
        CTStyles styles = CTStyles.Factory.newInstance();
        CTDocDefaults defaults = styles.addNewDocDefaults();
        CTRPr run = defaults.addNewRPrDefault().addNewRPr();
        CTFonts fonts = run.addNewRFonts();
        fonts.setAscii(FONT_NAME);
        fonts.setHAnsi(FONT_NAME);
        fonts.setEastAsia(FONT_NAME);
        run.addNewSz().setVal(BigInteger.valueOf(Math.round(size(BODY_SIZE) * 2)));
        CTSpacing spacing = defaults.addNewPPrDefault().addNewPPr().addNewSpacing();
        spacing.setAfter(BigInteger.ZERO);
        spacing.setLine(BigInteger.valueOf(scaled((BODY_SIZE + 2) * 20)));
        spacing.setLineRule(STLineSpacingRule.EXACT);
        document.createStyles().setStyles(styles);
    }

    private void setPage() {
        CTSectPr section = document.getDocument().getBody().addNewSectPr();
        CTPageSz size = section.addNewPgSz();
        size.setW(BigInteger.valueOf(report.portrait() ? SHORT_SIDE : LONG_SIDE));
        size.setH(BigInteger.valueOf(report.portrait() ? LONG_SIDE : SHORT_SIDE));
        size.setOrient(report.portrait() ? STPageOrientation.PORTRAIT : STPageOrientation.LANDSCAPE);
        CTPageMar margin = section.addNewPgMar();
        margin.setLeft(BigInteger.valueOf(SIDE));
        margin.setRight(BigInteger.valueOf(SIDE));
        margin.setTop(BigInteger.valueOf(twips(DocumentReport.TOP)));
        margin.setBottom(BigInteger.valueOf(twips(DocumentReport.BOTTOM)));
        margin.setHeader(BigInteger.valueOf(twips(6)));
        margin.setFooter(BigInteger.valueOf(twips(6)));
        margin.setGutter(BigInteger.ZERO);
    }

    private void addTitle() {
        XWPFParagraph title = document.createParagraph();
        write(title, report.title(), 23, true, ParagraphAlignment.CENTER);
        title.setSpacingBetween(26 * scale, LineSpacingRule.EXACT);
        CTPBdr box = title.getCTP().getPPr().addNewPBdr();
        for (CTBorder side : List.of(box.addNewTop(), box.addNewLeft(), box.addNewBottom(), box.addNewRight())) {
            side.setVal(STBorder.SINGLE);
            side.setSz(BigInteger.valueOf(BORDER));
            side.setSpace(BigInteger.valueOf(Math.round(6 * scale)));
        }
        title.setIndentationLeft(scaled(120) + 40);
        title.setIndentationRight(scaled(120) + 40);
        title.setSpacingBefore(scaled(120));
        title.setSpacingAfter(scaled(160));
    }

    private void addCaption() {
        XWPFParagraph caption = document.createParagraph();
        if (source.isSection()) {
            write(caption, source.title(), 11, true, ParagraphAlignment.LEFT);
            caption.setSpacingBefore(scaled(120));
            caption.setKeepNext(true);
        } else {
            write(caption, source.condition(), 9, false, ParagraphAlignment.LEFT);
        }
        CTTabStop stop = caption.getCTP().getPPr().addNewTabs().addNewTab();
        stop.setVal(STTabJc.RIGHT);
        stop.setPos(BigInteger.valueOf(width));
        XWPFRun unit = caption.createRun();
        unit.addTab();
        format(unit, 9, false);
        unit.setText(source.unit());
        caption.setSpacingAfter(scaled(40));
    }

    private void addTable() {
        boolean grouped = source.hasGroups();
        XWPFTable table = document.createTable(1, widths.length);
        CTTblPr properties = table.getCTTbl().getTblPr();
        CTTblWidth tableWidth = properties.isSetTblW() ? properties.getTblW() : properties.addNewTblW();
        tableWidth.setType(STTblWidth.DXA);
        tableWidth.setW(BigInteger.valueOf(width));
        properties.addNewTblLayout().setType(STTblLayoutType.FIXED);
        table.setCellMargins(0, 50, 0, 50);
        CTTblBorders borders = properties.getTblBorders();
        for (CTBorder side : List.of(borders.getTop(), borders.getLeft(), borders.getBottom(), borders.getRight(),
                borders.getInsideH(), borders.getInsideV())) {
            side.setSz(BigInteger.valueOf(BORDER));
        }
        var grid = table.getCTTbl().getTblGrid() == null ? table.getCTTbl().addNewTblGrid() : table.getCTTbl().getTblGrid();
        for (int i = grid.sizeOfGridColArray(); i > 0; i--) {
            grid.removeGridCol(i - 1);
        }
        for (int columnWidth : widths) {
            grid.addNewGridCol().setW(BigInteger.valueOf(columnWidth));
        }

        addHeader(table.getRow(0), grouped);
        if (grouped) {
            addLowerHeader(table.insertNewTableRow(1));
        }
        for (List<DocumentCell> cells : source.rows()) {
            addRow(table.insertNewTableRow(table.getNumberOfRows()), cells, ROW, 9, false);
        }
        if (source.rows().isEmpty()) {
            XWPFTableRow empty = table.insertNewTableRow(table.getNumberOfRows());
            setHeight(empty, 8);
            XWPFTableCell cell = empty.addNewTableCell();
            fill(cell, DocumentTable.NO_ROWS, width, 9, false, ParagraphAlignment.CENTER);
            cell.getCTTc().getTcPr().addNewGridSpan().setVal(BigInteger.valueOf(widths.length));
        }
        if (source.total() != null) {
            addRow(table.insertNewTableRow(table.getNumberOfRows()), source.total(), 6.3, 10, true);
        }
    }

    private void addHeader(XWPFTableRow row, boolean grouped) {
        for (int i = widths.length - 1; i >= 0; i--) {
            row.removeCell(i);
        }
        setHeight(row, grouped ? 6.5 : 8);
        row.setRepeatHeader(true);
        for (int i = 0; i < widths.length; i++) {
            DocumentColumn column = source.columns().get(i);
            int span = source.groupSpan(i);
            if (span == 0) {
                continue;
            }
            int cellWidth = 0;
            for (int k = i; k < i + span; k++) {
                cellWidth += widths[k];
            }
            XWPFTableCell cell = row.addNewTableCell();
            fill(cell, column.group() == null ? column.title() : column.group(), cellWidth, headSize, true, ParagraphAlignment.CENTER);
            CTTcPr properties = cell.getCTTc().getTcPr();
            if (span > 1) {
                properties.addNewGridSpan().setVal(BigInteger.valueOf(span));
            }
            if (grouped && column.group() == null) {
                properties.addNewVMerge().setVal(STMerge.RESTART);
            }
        }
    }

    private void addLowerHeader(XWPFTableRow row) {
        setHeight(row, 6.5);
        row.setRepeatHeader(true);
        for (int i = 0; i < widths.length; i++) {
            DocumentColumn column = source.columns().get(i);
            boolean merged = column.group() == null;
            XWPFTableCell cell = row.addNewTableCell();
            fill(cell, merged ? "" : column.title(), widths[i], headSize, true, ParagraphAlignment.CENTER);
            if (merged) {
                cell.getCTTc().getTcPr().addNewVMerge().setVal(STMerge.CONTINUE);
            }
        }
    }

    private void addRow(XWPFTableRow row, List<DocumentCell> cells, double height, int size, boolean bold) {
        setHeight(row, height);
        row.setCantSplitRow(true);
        for (int i = 0; i < widths.length; i++) {
            ParagraphAlignment align = switch (source.columns().get(i).align()) {
                case LEFT -> ParagraphAlignment.LEFT;
                case CENTER -> ParagraphAlignment.CENTER;
                case RIGHT -> ParagraphAlignment.RIGHT;
            };
            fill(row.addNewTableCell(), cells.get(i).text(), widths[i], size, bold, align);
        }
    }

    private void setHeight(XWPFTableRow row, double millimeters) {
        row.setHeight(twips(millimeters * scale));
        row.setHeightRule(TableRowHeightRule.AT_LEAST);
    }

    private void fill(XWPFTableCell cell, String text, int width, int size, boolean bold, ParagraphAlignment align) {
        CTTblWidth cellWidth = cell.getCTTc().addNewTcPr().addNewTcW();
        cellWidth.setType(STTblWidth.DXA);
        cellWidth.setW(BigInteger.valueOf(width));
        cell.setVerticalAlignment(XWPFTableCell.XWPFVertAlign.CENTER);
        write(cell.getParagraphArray(0), text, size, bold, align);
    }

    private void write(XWPFParagraph paragraph, String text, int size, boolean bold, ParagraphAlignment align) {
        paragraph.setAlignment(align);
        if (size != BODY_SIZE) {
            paragraph.setSpacingBetween((size + 2) * scale, LineSpacingRule.EXACT);
        }
        XWPFRun run = paragraph.createRun();
        format(run, size, bold);
        run.setText(text);
    }

    private void format(XWPFRun run, int size, boolean bold) {
        if (size != BODY_SIZE) {
            run.setFontSize(size(size));
        }
        if (bold) {
            run.setBold(true);
        }
    }

    private void addPageNumber() {
        XWPFParagraph footer = document.createFooter(HeaderFooterType.DEFAULT).createParagraph();
        write(footer, "", 9, false, ParagraphAlignment.CENTER);
        addField(footer, "PAGE");
        XWPFRun slash = footer.createRun();
        format(slash, 9, false);
        slash.setText(" / ");
        addField(footer, "NUMPAGES");
    }

    private static void addField(XWPFParagraph paragraph, String instruction) {
        var field = paragraph.getCTP().addNewFldSimple();
        field.setInstr(instruction);
        field.addNewR().addNewT().setStringValue("1");
    }

    private double size(int points) {
        return Math.max(1, Math.floor(points * scale * 2) / 2);
    }

    private int scaled(int twips) {
        return (int) Math.round(twips * scale);
    }

    private static int twips(double millimeters) {
        return (int) Math.round(millimeters * 1440 / 25.4);
    }
}
