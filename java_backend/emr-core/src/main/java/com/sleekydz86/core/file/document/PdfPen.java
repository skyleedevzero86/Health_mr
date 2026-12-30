package com.sleekydz86.core.file.document;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.util.Matrix;
import org.springframework.core.io.ClassPathResource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class PdfPen {

    static final float MILLIMETER = 72 / 25.4f;
    static final float PADDING = 2.5f;
    static final float LEADING = 1.2f;
    static final float LINE = 0.5f;

    private static final String FONT_RESOURCE = "fonts/NanumGothic-Regular.ttf";
    private static final String FONT_PATH_PROPERTY = "consent.pdf.font-path";
    private static final String FONT_PATH_VARIABLE = "CONSENT_PDF_FONT_PATH";
    private static final List<String> SYSTEM_FONTS = List.of(
            "C:/Windows/Fonts/malgun.ttf",
            "C:/Windows/Fonts/NanumGothic.ttf",
            "/usr/share/fonts/truetype/nanum/NanumGothic.ttf",
            "/usr/share/fonts/nanum/NanumGothic.ttf",
            "/Library/Fonts/NanumGothic.ttf",
            "/System/Library/Fonts/Supplemental/AppleGothic.ttf");

    private final PDType0Font font;
    private final Map<Integer, Float> glyphWidths = new HashMap<>();
    private PDPageContentStream canvas;

    PdfPen(PDDocument document) throws IOException {
        this.font = loadFont(document);
    }

    void use(PDPageContentStream next) throws IOException {
        canvas = next;
        canvas.setLineWidth(LINE);
    }

    PDPageContentStream canvas() {
        return canvas;
    }

    void box(float x, float top, float width, float height) throws IOException {
        canvas.addRect(x, top - height, width, height);
        canvas.stroke();
    }

    void text(List<String> lines, float x, float top, float width, float height, float size, boolean bold,
              DocumentColumn.Align align) throws IOException {
        float baseline = top - (height - lines.size() * size * LEADING) / 2 - size * 0.97f;
        for (String raw : lines) {
            String line = printable(raw);
            if (!line.isEmpty()) {
                float free = width - PADDING * 2 - width(line, size);
                float offset = switch (align) {
                    case LEFT -> 0;
                    case CENTER -> free / 2;
                    case RIGHT -> free;
                };
                canvas.beginText();
                canvas.setFont(font, size);
                canvas.setRenderingMode(bold ? RenderingMode.FILL_STROKE : RenderingMode.FILL);
                canvas.setLineWidth(bold ? size * 0.03f : LINE);
                canvas.newLineAtOffset(x + PADDING + offset, baseline);
                canvas.showText(line);
                canvas.endText();
                canvas.setLineWidth(LINE);
            }
            baseline -= size * LEADING;
        }
    }

    void stamp(PDPageContentStream target, String mark, PDRectangle page) throws IOException {
        float size = Math.min(44, page.getWidth() * 0.85f / width(mark, 1));
        PDExtendedGraphicsState faint = new PDExtendedGraphicsState();
        faint.setNonStrokingAlphaConstant(0.28f);
        target.saveGraphicsState();
        target.setGraphicsStateParameters(faint);
        target.setNonStrokingColor(0.8f, 0.1f, 0.1f);
        for (float height : new float[]{0.72f, 0.4f}) {
            target.beginText();
            target.setFont(font, size);
            target.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(20),
                    (page.getWidth() - width(mark, size) * 0.94f) / 2, page.getHeight() * height - size));
            target.showText(mark);
            target.endText();
        }
        target.restoreGraphicsState();
    }

    List<String> wrap(String text, float size, float limit) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        float used = 0;
        for (int point : printable(text).codePoints().toArray()) {
            float width = glyphWidth(point) * size / 1000;
            if (used + width > limit && !line.isEmpty()) {
                lines.add(line.toString());
                line.setLength(0);
                used = 0;
            }
            line.appendCodePoint(point);
            used += width;
        }
        lines.add(line.toString());
        return lines;
    }

    float width(String text, float size) throws IOException {
        float sum = 0;
        for (int point : printable(text).codePoints().toArray()) {
            sum += glyphWidth(point);
        }
        return sum * size / 1000;
    }

    private String printable(String text) throws IOException {
        StringBuilder result = new StringBuilder(text.length());
        for (int point : text.codePoints().toArray()) {
            result.appendCodePoint(glyphWidth(point) < 0 ? '?' : point);
        }
        return result.toString();
    }

    private float glyphWidth(int point) throws IOException {
        Float known = glyphWidths.get(point);
        if (known == null) {
            try {
                known = font.getStringWidth(Character.toString(point));
            } catch (IllegalArgumentException e) {
                known = -1f;
            }
            glyphWidths.put(point, known);
        }
        return known;
    }

    private static PDType0Font loadFont(PDDocument document) throws IOException {
        String configured = System.getProperty(FONT_PATH_PROPERTY);
        if (configured == null || configured.isBlank()) {
            configured = System.getenv(FONT_PATH_VARIABLE);
        }
        if (configured != null && !configured.isBlank()) {
            File file = new File(configured);
            if (!file.isFile()) {
                throw new IOException("설정한 글꼴 파일이 없습니다: " + configured);
            }
            return PDType0Font.load(document, file);
        }
        ClassPathResource bundled = new ClassPathResource(FONT_RESOURCE);
        if (bundled.exists()) {
            try (InputStream in = bundled.getInputStream()) {
                return PDType0Font.load(document, in);
            }
        }
        for (String candidate : SYSTEM_FONTS) {
            File file = new File(candidate);
            if (file.isFile()) {
                return PDType0Font.load(document, file);
            }
        }
        throw new IOException("한글 글꼴을 찾지 못했습니다. " + FONT_PATH_VARIABLE + "에 글꼴 파일 경로를 지정하세요.");
    }
}
