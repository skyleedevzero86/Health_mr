package com.sleekydz86.core.file.excel.export;

import com.sleekydz86.core.file.document.print.DocumentPrintLog;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Service
public class ExcelExportService {

    private final DocumentPrintLog documentPrintLog;

    public ExcelExportService() {
        this(null);
    }

    @Autowired
    public ExcelExportService(DocumentPrintLog documentPrintLog) {
        this.documentPrintLog = documentPrintLog;
    }

    public void exportToExcel(List<String> headers, List<Map<String, Object>> data, String filename, HttpServletResponse response) throws IOException {
        exportRows(headers, sink -> data.forEach(sink), filename, response);
    }

    public void exportRows(List<String> headers, Consumer<Consumer<Map<String, Object>>> source, String filename, HttpServletResponse response) throws IOException {
        SXSSFWorkbook workbook = new SXSSFWorkbook(100);

        try {
            fill(workbook, headers, source);
            describe(filename, response);

            try (OutputStream outputStream = response.getOutputStream()) {
                workbook.write(outputStream);
                outputStream.flush();
            }
        } finally {
            workbook.dispose();
        }
    }

    public byte[] createExcel(List<String> headers, List<Map<String, Object>> data) {
        SXSSFWorkbook workbook = new SXSSFWorkbook(100);

        try {
            fill(workbook, headers, sink -> data.forEach(sink));
            ByteArrayOutputStream file = new ByteArrayOutputStream();
            workbook.write(file);
            return file.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            workbook.dispose();
        }
    }

    public void sendExcel(byte[] file, String filename, HttpServletResponse response) throws IOException {
        describe(filename, response);
        response.setContentLength(file.length);

        try (OutputStream outputStream = response.getOutputStream()) {
            outputStream.write(file);
            outputStream.flush();
        }
    }

    private void fill(SXSSFWorkbook workbook, List<String> headers, Consumer<Consumer<Map<String, Object>>> source) {
        SXSSFSheet sheet = workbook.createSheet("Sheet1");
        sheet.trackAllColumnsForAutoSizing();
        CellStyle headerStyle = createHeaderStyle(workbook);
        CellStyle dataStyle = createDataStyle(workbook);

        Row headerRow = sheet.createRow(0);
        for (int i = 0; i < headers.size(); i++) {
            Cell cell = headerRow.createCell(i);
            cell.setCellValue(headers.get(i));
            cell.setCellStyle(headerStyle);
        }

        source.accept(rowData -> {
            Row row = sheet.createRow(sheet.getLastRowNum() + 1);
            int colNum = 0;
            for (String header : headers) {
                Cell cell = row.createCell(colNum++);
                Object value = rowData.get(header);
                setCellValue(cell, value);
                cell.setCellStyle(dataStyle);
            }
        });

        for (int i = 0; i < headers.size(); i++) {
            sheet.autoSizeColumn(i);
        }
    }

    private void describe(String filename, HttpServletResponse response) {
        if (documentPrintLog != null) {
            documentPrintLog.recordFile(filename, "xlsx");
        }
        String encodedFilename = URLEncoder.encode(filename, StandardCharsets.UTF_8)
                .replaceAll("\\+", "%20");

        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + encodedFilename + "\"");
    }

    private CellStyle createHeaderStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 12);
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        return style;
    }

    private CellStyle createDataStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        return style;
    }

    private void setCellValue(Cell cell, Object value) {
        if (value == null) {
            cell.setCellValue("");
        } else if (value instanceof Number) {
            cell.setCellValue(((Number) value).doubleValue());
        } else if (value instanceof Boolean) {
            cell.setCellValue((Boolean) value);
        } else {
            cell.setCellValue(value.toString());
        }
    }
}

