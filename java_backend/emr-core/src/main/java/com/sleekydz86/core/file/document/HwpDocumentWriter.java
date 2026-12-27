package com.sleekydz86.core.file.document;

import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.object.bodytext.Section;
import kr.dogfoot.hwplib.object.bodytext.control.ControlPageNumberPosition;
import kr.dogfoot.hwplib.object.bodytext.control.ControlSectionDefine;
import kr.dogfoot.hwplib.object.bodytext.control.ControlTable;
import kr.dogfoot.hwplib.object.bodytext.control.ControlType;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.CtrlHeaderGso;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.GsoHeaderProperty;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.HeightCriterion;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.HorzRelTo;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.ObjectNumberSort;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.TextFlowMethod;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.VertRelTo;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.gso.WidthCriterion;
import kr.dogfoot.hwplib.object.bodytext.control.ctrlheader.pagenumberposition.NumberPosition;
import kr.dogfoot.hwplib.object.bodytext.control.gso.textbox.TextVerticalAlignment;
import kr.dogfoot.hwplib.object.bodytext.control.sectiondefine.PageDef;
import kr.dogfoot.hwplib.object.bodytext.control.sectiondefine.PaperDirection;
import kr.dogfoot.hwplib.object.bodytext.control.table.Cell;
import kr.dogfoot.hwplib.object.bodytext.control.table.DivideAtPageBoundary;
import kr.dogfoot.hwplib.object.bodytext.control.table.ListHeaderForCell;
import kr.dogfoot.hwplib.object.bodytext.control.table.Row;
import kr.dogfoot.hwplib.object.bodytext.control.table.Table;
import kr.dogfoot.hwplib.object.bodytext.paragraph.Paragraph;
import kr.dogfoot.hwplib.object.bodytext.paragraph.text.HWPCharControlExtend;
import kr.dogfoot.hwplib.object.docinfo.BinData;
import kr.dogfoot.hwplib.object.docinfo.BorderFill;
import kr.dogfoot.hwplib.object.docinfo.CharShape;
import kr.dogfoot.hwplib.object.docinfo.DocInfo;
import kr.dogfoot.hwplib.object.docinfo.FaceName;
import kr.dogfoot.hwplib.object.docinfo.ParaShape;
import kr.dogfoot.hwplib.object.docinfo.bindata.BinDataCompress;
import kr.dogfoot.hwplib.object.docinfo.bindata.BinDataState;
import kr.dogfoot.hwplib.object.docinfo.bindata.BinDataType;
import kr.dogfoot.hwplib.object.docinfo.borderfill.BorderThickness;
import kr.dogfoot.hwplib.object.docinfo.borderfill.BorderType;
import kr.dogfoot.hwplib.object.docinfo.borderfill.EachBorder;
import kr.dogfoot.hwplib.object.docinfo.borderfill.fillinfo.ImageFill;
import kr.dogfoot.hwplib.object.docinfo.borderfill.fillinfo.ImageFillType;
import kr.dogfoot.hwplib.object.docinfo.borderfill.fillinfo.PictureEffect;
import kr.dogfoot.hwplib.object.docinfo.parashape.Alignment;
import kr.dogfoot.hwplib.tool.blankfilemaker.BlankFileMaker;
import kr.dogfoot.hwplib.writer.HWPWriter;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.stream.Stream;

final class HwpDocumentWriter {

    private static final String FONT_NAME = "굴림";
    private static final int CELL_SIDE = units(0.88);
    private static final int CELL_TOP = units(0.2);

    private final DocumentReport report;
    private final double width;
    private final double scale;
    private final HWPFile file = BlankFileMaker.make();
    private final int font = addFont();
    private final int titleText;
    private final int sectionText;
    private final int headText;
    private final int smallHeadText;
    private final int bodyText;
    private final int anchorText;
    private final int left = addParaShape(Alignment.Left);
    private final int center = addParaShape(Alignment.Center);
    private final int right = addParaShape(Alignment.Right);
    private final int lined = addBorder(BorderType.Solid);
    private final int bare = addBorder(BorderType.None);
    private int order;

    private HwpDocumentWriter(DocumentReport report) {
        this.report = report;
        this.width = report.width();
        this.scale = report.scale();
        this.titleText = addCharShape(2300 * scale, true);
        this.sectionText = addCharShape(1100 * scale, true);
        this.headText = addCharShape(1000 * scale, true);
        this.smallHeadText = addCharShape(900 * scale, true);
        this.bodyText = addCharShape(900 * scale, false);
        this.anchorText = addCharShape(100, false);
    }

    static void write(DocumentReport report, OutputStream out) throws IOException {
        try {
            HWPWriter.toStream(new HwpDocumentWriter(report).build(), out);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("한글 문서를 만들지 못했습니다.", e);
        }
    }

    private HWPFile build() throws IOException {
        Section section = file.getBodyText().getSectionList().get(0);
        Paragraph first = section.getParagraph(0);
        first.deleteLineSeg();
        setShape(first, left, anchorText);
        setPage(((ControlSectionDefine) first.getControlList().get(0)).getPageDef(), report.portrait());
        addPageNumber(first);

        ControlTable title = addTable(first, new double[]{width}, DocumentReport.TITLE, true);
        addCell(title.addNewRow(), 0, 0, 1, 1, width, DocumentReport.TITLE, report.title(), titleText, center, lined);
        if (report.condition() != null) {
            addLine(section, 5.5, "", bodyText, report.condition(), width * 0.7);
        }
        for (DocumentPart part : report.parts()) {
            switch (part) {
                case DocumentTable table -> addBody(section, table);
                case DocumentChart chart -> addChart(section, chart);
            }
        }
        return file;
    }

    private void addLine(Section section, double height, String text, int charShape, String unit, double unitWidth) {
        ControlTable table = addTable(addParagraph(section, left, bodyText), new double[]{width - unitWidth, unitWidth}, height, true);
        Row row = table.addNewRow();
        addCell(row, 0, 0, 1, 1, width - unitWidth, height, text, charShape, left, bare);
        addCell(row, 0, 1, 1, 1, unitWidth, height, unit, bodyText, right, bare);
    }

    private void addChart(Section section, DocumentChart chart) throws IOException {
        int index = file.getBinData().getEmbeddedBinaryDataList().size() + 1;
        file.getBinData().addNewEmbeddedBinaryData(String.format("BIN%04X.png", index), chart.png(report.fullWidth()), BinDataCompress.ByStorageDefault);
        BinData data = file.getDocInfo().addNewBinData();
        data.getProperty().setType(BinDataType.Embedding);
        data.getProperty().setCompress(BinDataCompress.ByStorageDefault);
        data.getProperty().setState(BinDataState.NotAccess);
        data.setBinDataID(index);
        data.setExtensionForEmbedding("png");

        BorderFill fill = file.getDocInfo().getBorderFillList().get(bare - 1).clone();
        fill.getFillInfo().deletePatternFill();
        fill.getFillInfo().getType().setPatternFill(false);
        fill.getFillInfo().getType().setImageFill(true);
        fill.getFillInfo().createImageFill();
        ImageFill image = fill.getFillInfo().getImageFill();
        image.setImageFillType(ImageFillType.FitSize);
        image.getPictureInfo().setEffect(PictureEffect.RealPicture);
        image.getPictureInfo().setBinItemID(file.getDocInfo().getBinDataList().size());
        file.getDocInfo().getBorderFillList().add(fill);

        addText(addParagraph(section, left, bodyText), "");
        ControlTable frame = addTable(addParagraph(section, left, anchorText), new double[]{width}, DocumentChart.HEIGHT, true);
        addCell(frame.addNewRow(), 0, 0, 1, 1, width, DocumentChart.HEIGHT, "", bodyText, left, file.getDocInfo().getBorderFillList().size());
    }

    private void addBody(Section section, DocumentTable source) {
        if (source.isSection()) {
            addText(addParagraph(section, left, anchorText), "");
            addLine(section, 6.5, source.title(), sectionText, source.unit(), 50);
        } else {
            addLine(section, 5.5, source.condition(), bodyText, source.unit(), 50);
        }

        double[] widths = source.columnWidths(width);
        ControlTable body = addTable(addParagraph(section, left, anchorText), widths, 6.5, false);
        int rowIndex = addHeader(body, source, widths);
        for (List<DocumentCell> cells : source.rows()) {
            addRow(body, rowIndex++, source.columns(), cells, widths, DocumentTable.ROW, bodyText);
        }
        if (source.rows().isEmpty()) {
            addCell(body.addNewRow(), rowIndex++, 0, widths.length, 1, width, DocumentTable.EMPTY, DocumentTable.NO_ROWS, bodyText, center, lined);
        }
        if (source.total() != null) {
            addRow(body, rowIndex, source.columns(), source.total(), widths, DocumentTable.TOTAL, headText);
        }
        if (source.note() != null) {
            body.getHeader().setOutterMarginBottom(units(1.5 * scale));
            addText(addParagraph(section, left, bodyText), source.note());
        }
    }

    private int addHeader(ControlTable body, DocumentTable source, double[] widths) {
        boolean grouped = source.hasGroups();
        double height = grouped ? DocumentTable.GROUPED_HEAD : DocumentTable.HEAD;
        int text = source.headSize(report.fullWidth()) == 10 ? headText : smallHeadText;
        Row upper = body.addNewRow();
        for (int i = 0; i < widths.length; i++) {
            DocumentColumn column = source.columns().get(i);
            int span = source.groupSpan(i);
            if (column.group() == null) {
                addHeadCell(upper, 0, i, 1, grouped ? 2 : 1, widths[i], grouped ? height * 2 : height, column.title(), text);
            } else if (span > 0) {
                addHeadCell(upper, 0, i, span, 1, Stream.iterate(i, k -> k + 1).limit(span).mapToDouble(k -> widths[k]).sum(),
                        height, column.group(), text);
            }
        }
        if (!grouped) {
            return 1;
        }
        Row lower = body.addNewRow();
        for (int i = 0; i < widths.length; i++) {
            if (source.columns().get(i).group() != null) {
                addHeadCell(lower, 1, i, 1, 1, widths[i], height, source.columns().get(i).title(), text);
            }
        }
        return 2;
    }

    private void addHeadCell(Row row, int rowIndex, int column, int columnSpan, int rowSpan, double cellWidth, double height,
                             String title, int charShape) {
        addCell(row, rowIndex, column, columnSpan, rowSpan, cellWidth, height, title, charShape, center, lined)
                .getProperty().setTitleCell(true);
    }

    private void addRow(ControlTable body, int rowIndex, List<DocumentColumn> columns, List<DocumentCell> cells,
                        double[] widths, double height, int charShape) {
        Row row = body.addNewRow();
        for (int i = 0; i < widths.length; i++) {
            int align = switch (columns.get(i).align()) {
                case LEFT -> left;
                case CENTER -> center;
                case RIGHT -> right;
            };
            addCell(row, rowIndex, i, 1, 1, widths[i], height, cells.get(i).text(), charShape, align, lined);
        }
    }

    private ListHeaderForCell addCell(Row row, int rowIndex, int column, int columnSpan, int rowSpan, double cellWidth,
                                      double height, String text, int charShape, int paraShape, int border) {
        Cell cell = row.addNewCell();
        ListHeaderForCell header = cell.getListHeader();
        header.getProperty().setTextVerticalAlignment(TextVerticalAlignment.Center);
        header.setColIndex(column);
        header.setRowIndex(rowIndex);
        header.setColSpan(columnSpan);
        header.setRowSpan(rowSpan);
        header.setWidth(units(cellWidth));
        header.setHeight(units(height * scale));
        header.setLeftMargin(CELL_SIDE);
        header.setRightMargin(CELL_SIDE);
        header.setTopMargin(CELL_TOP);
        header.setBottomMargin(CELL_TOP);
        header.setTextWidth(units(cellWidth) - CELL_SIDE * 2);
        header.setBorderFillId(border);
        header.setFieldName("");
        Paragraph paragraph = cell.getParagraphList().addNewParagraph();
        setShape(paragraph, paraShape, charShape);
        addText(paragraph, text);
        return header;
    }

    private static void addText(Paragraph paragraph, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        paragraph.createText();
        try {
            paragraph.getText().addString(text.replaceAll("[\\x{10000}-\\x{10FFFF}]", "□"));
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Paragraph addParagraph(Section section, int paraShape, int charShape) {
        Paragraph paragraph = section.addNewParagraph();
        setShape(paragraph, paraShape, charShape);
        return paragraph;
    }

    private static void setShape(Paragraph paragraph, int paraShape, int charShape) {
        paragraph.getHeader().setParaShapeId(paraShape);
        paragraph.getHeader().setStyleId((short) 0);
        paragraph.createCharShape();
        paragraph.getCharShape().addParaCharShape(0, charShape);
    }

    private ControlTable addTable(Paragraph paragraph, double[] widths, double height, boolean likeWord) {
        if (paragraph.getText() == null) {
            paragraph.createText();
        }
        paragraph.getText().addExtendCharForTable();
        ControlTable table = (ControlTable) paragraph.addNewControl(ControlType.Table);
        CtrlHeaderGso header = table.getHeader();
        GsoHeaderProperty property = header.getProperty();
        property.setLikeWord(likeWord);
        property.setVertRelTo(VertRelTo.Para);
        property.setHorzRelTo(HorzRelTo.Column);
        property.setWidthCriterion(WidthCriterion.Absolute);
        property.setHeightCriterion(HeightCriterion.Absolute);
        property.setTextFlowMethod(TextFlowMethod.TakePlace);
        property.setObjectNumberSort(ObjectNumberSort.Table);
        header.setWidth(units(java.util.Arrays.stream(widths).sum()));
        header.setHeight(units(height * scale));
        header.setzOrder(order++);
        Table record = table.getTable();
        record.getProperty().setDivideAtPageBoundary(DivideAtPageBoundary.DivideByCell);
        record.getProperty().setAutoRepeatTitleRow(true);
        record.setColumnCount(widths.length);
        record.setLeftInnerMargin(CELL_SIDE);
        record.setRightInnerMargin(CELL_SIDE);
        record.setTopInnerMargin(CELL_TOP);
        record.setBottomInnerMargin(CELL_TOP);
        record.setBorderFillId(bare);
        return table;
    }

    private static void setPage(PageDef page, boolean portrait) {
        page.getProperty().setPaperDirection(portrait ? PaperDirection.Portrait : PaperDirection.Landscape);
        page.setLeftMargin(units(DocumentReport.SIDE));
        page.setRightMargin(units(DocumentReport.SIDE));
        page.setTopMargin(units(DocumentReport.TOP));
        page.setBottomMargin(units(8));
        page.setHeaderMargin(0);
        page.setFooterMargin(units(6));
    }

    private static void addPageNumber(Paragraph paragraph) {
        HWPCharControlExtend mark = paragraph.getText().addNewExtendControlChar();
        mark.setCode((short) 21);
        byte[] id = new byte[12];
        id[0] = 'p';
        id[1] = 'n';
        id[2] = 'g';
        id[3] = 'p';
        try {
            mark.setAddition(id);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        ControlPageNumberPosition number = (ControlPageNumberPosition) paragraph.addNewControl(ControlType.PageNumberPosition);
        number.getHeader().getProperty().setNumberPosition(NumberPosition.CenterBottom);
    }

    private int addFont() {
        DocInfo info = file.getDocInfo();
        Stream.of(info.addNewHangulFaceName(), info.addNewEnglishFaceName(), info.addNewHanjaFaceName(),
                        info.addNewJapaneseFaceName(), info.addNewEtcFaceName(), info.addNewSymbolFaceName(),
                        info.addNewUserFaceName())
                .forEach(HwpDocumentWriter::nameFont);
        return info.getHangulFaceNameList().size() - 1;
    }

    private static void nameFont(FaceName face) {
        face.getProperty().setValue((short) 1);
        face.setName(FONT_NAME);
    }

    private int addCharShape(double size, boolean bold) {
        List<CharShape> shapes = file.getDocInfo().getCharShapeList();
        CharShape shape = shapes.get(0).clone();
        shape.getFaceNameIds().setForAll(font);
        shape.setBaseSize((int) Math.round(size));
        shape.getProperty().setBold(bold);
        shapes.add(shape);
        return shapes.size() - 1;
    }

    private int addParaShape(Alignment alignment) {
        List<ParaShape> shapes = file.getDocInfo().getParaShapeList();
        ParaShape shape = shapes.get(3).clone();
        shape.getProperty1().setAlignment(alignment);
        shape.setIndent(0);
        shape.setLineSpace(110);
        shape.setLineSpace2(110);
        shapes.add(shape);
        return shapes.size() - 1;
    }

    private int addBorder(BorderType type) {
        List<BorderFill> fills = file.getDocInfo().getBorderFillList();
        BorderFill fill = fills.get(0).clone();
        for (EachBorder border : List.of(fill.getLeftBorder(), fill.getRightBorder(), fill.getTopBorder(), fill.getBottomBorder())) {
            border.setType(type);
            border.setThickness(BorderThickness.MM0_12);
            border.getColor().setValue(0);
        }
        fills.add(fill);
        return fills.size();
    }

    private static int units(double millimeters) {
        return (int) Math.round(millimeters * 7200 / 25.4);
    }
}
