package com.sleekydz86.core.file.document;

import com.sleekydz86.core.file.document.print.DocumentPrintLog;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Service
public class DocumentExporter {

    private final DocumentPrintLog documentPrintLog;

    public DocumentExporter() {
        this(null);
    }

    @Autowired
    public DocumentExporter(DocumentPrintLog documentPrintLog) {
        this.documentPrintLog = documentPrintLog;
    }

    public void send(DocumentTable table, DocumentFormat format, String fileName, HttpServletResponse response)
            throws IOException {
        send(DocumentReport.of(table), format, fileName, response);
    }

    public void send(DocumentReport report, DocumentFormat format, String fileName, HttpServletResponse response)
            throws IOException {
        send(write(report, format), format, fileName, response);
    }

    public void send(byte[] content, DocumentFormat format, String fileName, HttpServletResponse response)
            throws IOException {
        if (documentPrintLog != null) {
            documentPrintLog.recordFile(fileName, format.extension());
        }
        response.setContentType(format.contentType());
        response.setContentLength(content.length);
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Content-Disposition", ContentDisposition.attachment()
                .filename(fileName + "." + format.extension(), StandardCharsets.UTF_8).build().toString());
        response.getOutputStream().write(content);
    }

    public byte[] write(DocumentTable table, DocumentFormat format) throws IOException {
        return write(DocumentReport.of(table), format);
    }

    public byte[] write(DocumentReport report, DocumentFormat format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        switch (format) {
            case XLSX -> ExcelDocumentWriter.write(report, out);
            case PDF -> PdfDocumentWriter.write(report, out);
            case HWP -> HwpDocumentWriter.write(report, out);
            case DOCX -> WordDocumentWriter.write(report, out);
        }
        return out.toByteArray();
    }
}
