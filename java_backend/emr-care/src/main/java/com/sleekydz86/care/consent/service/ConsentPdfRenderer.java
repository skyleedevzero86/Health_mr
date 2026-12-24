package com.sleekydz86.care.consent.service;

import com.sleekydz86.care.consent.dto.StaffEntry;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.List;

@Component
public class ConsentPdfRenderer {

    private static final String FONT_RESOURCE = "fonts/NanumGothic-Regular.ttf";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final float MARGIN = 50f;
    private static final float BODY_SIZE = 10f;
    private static final float LEADING = 15f;
    private static final String DISCLAIMER = "이 문서는 가상 데이터로 만든 시연용 문서이며 법적 검토를 하지 않았습니다.";

    public byte[] render(ConsentPdfModel model) {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle(model.title());
            document.getDocumentInformation().setProducer("Health_mr consent");
            if (model.confirmedAt() != null) {
                document.getDocumentInformation().setCreationDate(
                        GregorianCalendar.from(model.confirmedAt().atZone(ZoneId.of("Asia/Seoul"))));
            }
            PDType0Font font = loadFont(document);
            boolean bodyOnForm = false;
            if (model.form() != null) {
                bodyOnForm = ConsentFormPage.bodyFits(font, model.bodyText(), text -> clean(font, text));
                try (ConsentFormPage form = new ConsentFormPage(document, font, text -> clean(font, text))) {
                    form.write(model);
                }
            }
            try (Layout layout = new Layout(document, font, model.form() == null ? "" : "동의서 번호 " + model.consentId() + "   ")) {
                write(layout, model, bodyOnForm);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("동의서 문서를 만들지 못했습니다", e);
        }
    }

    static final String FONT_PATH_PROPERTY = "consent.pdf.font-path";

    private static final List<String> SYSTEM_FONTS = List.of(
            "C:/Windows/Fonts/malgun.ttf",
            "C:/Windows/Fonts/NanumGothic.ttf",
            "/usr/share/fonts/truetype/nanum/NanumGothic.ttf",
            "/usr/share/fonts/nanum/NanumGothic.ttf",
            "/Library/Fonts/NanumGothic.ttf",
            "/System/Library/Fonts/Supplemental/AppleGothic.ttf");

    private static PDType0Font loadFont(PDDocument document) throws IOException {
        String configured = System.getProperty(FONT_PATH_PROPERTY);
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("CONSENT_PDF_FONT_PATH");
        }
        if (configured != null && !configured.isBlank()) {
            java.io.File file = new java.io.File(configured);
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
            java.io.File file = new java.io.File(candidate);
            if (file.isFile()) {
                return PDType0Font.load(document, file);
            }
        }
        throw new IOException("한글 글꼴을 찾지 못했습니다. CONSENT_PDF_FONT_PATH에 글꼴 파일 경로를 지정하세요.");
    }

    private void write(Layout l, ConsentPdfModel m, boolean bodyOnForm) throws IOException {
        l.line(m.form() == null ? m.title() : m.title() + " 설명 기록", 18f);
        l.gap(4);
        l.line("양식 " + m.templateCode() + " 버전 " + m.templateVersion() + "    동의서 번호 " + m.consentId(), 9f);
        if (m.correctsConsentId() != null) {
            l.line("정정본: 동의서 번호 " + m.correctsConsentId() + " 를 정정함. 사유: " + m.correctionReason(), 9f);
        }
        l.gap(8);
        l.heading("환자 정보");
        l.line("환자 이름 " + m.patientName() + "    환자 번호 " + m.patientNo()
                + (m.treatmentId() == null ? "" : "    진료 번호 " + m.treatmentId()), BODY_SIZE);
        l.gap(8);
        if (!bodyOnForm) {
            l.heading("안내문");
            l.paragraph(m.bodyText());
            l.gap(8);
        }
        l.heading("의사 설명 내용");
        for (ConsentPdfModel.Line line : m.explanation()) {
            l.line(line.label(), BODY_SIZE);
            l.indented(line.value());
            l.gap(3);
        }
        if (m.form() != null) {
            l.gap(8);
            l.heading("환자가 알린 병력");
            for (ConsentPdfModel.Line line : m.form().history()) {
                l.line(line.label() + "  " + line.value(), BODY_SIZE);
            }
            l.gap(8);
        }
        l.heading("참여 의료진");
        if (m.staff().isEmpty()) {
            l.line("기재된 의료진 없음", BODY_SIZE);
        }
        for (StaffEntry staff : m.staff()) {
            l.line("- " + staff.name() + " " + staff.role() + " " + (staff.specialist() ? "전문의" : "전문의 아님"),
                    BODY_SIZE);
        }
        l.line("설명한 의사 " + m.doctorName() + "    설명 시각 " + format(m.explainedAt()), BODY_SIZE);
        l.gap(8);
        l.heading("환자 확인 사항");
        for (ConsentPdfModel.CheckLine check : m.checks()) {
            l.indentedMarked((check.answered() ? "[v] " : "[ ] ") + check.text()
                    + (check.required() ? "" : " (선택)"));
        }
        l.gap(8);
        l.heading("서명");
        l.line("서명한 사람 " + m.signerName() + "    구분 " + ("PROXY".equals(m.signerType()) ? "대리인" : "본인")
                + (m.signerRelation() == null ? "" : "    환자와의 관계 " + m.signerRelation()), BODY_SIZE);
        l.line("서명 시각 " + format(m.signedAt()), BODY_SIZE);
        l.image(m.signaturePng(), 180f, 70f);
        l.gap(8);
        l.line("확정 시각 " + format(m.confirmedAt()), BODY_SIZE);
        l.gap(10);
        l.line(DISCLAIMER, 8f);
    }

    private static String clean(PDType0Font font, String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        text.codePoints().forEach(cp -> {
            if (cp == '\n' || cp == '\t') {
                out.append(' ');
            } else if (cp < 32 || !supported(font, cp)) {
                out.append('?');
            } else {
                out.appendCodePoint(cp);
            }
        });
        return out.toString();
    }

    private static boolean supported(PDType0Font font, int codePoint) {
        try {
            font.getStringWidth(new String(Character.toChars(codePoint)));
            return true;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    private static String format(LocalDateTime time) {
        return time == null ? "-" : TIME.format(time);
    }

    private static final class Layout implements AutoCloseable {

        private final PDDocument document;
        private final PDType0Font font;
        private final float width = PDRectangle.A4.getWidth();
        private final float height = PDRectangle.A4.getHeight();
        private PDPageContentStream stream;
        private float y;
        private int pageNo;
        private final String footer;

        Layout(PDDocument document, PDType0Font font, String footer) throws IOException {
            this.document = document;
            this.font = font;
            this.footer = footer;
            this.pageNo = document.getNumberOfPages();
            newPage();
        }

        private void newPage() throws IOException {
            finishPage();
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            pageNo++;
            y = height - MARGIN;
        }

        private void finishPage() throws IOException {
            if (stream == null) {
                return;
            }
            stream.beginText();
            stream.setFont(font, 8f);
            String text = footer + "- " + pageNo + " -";
            stream.newLineAtOffset((width - font.getStringWidth(text) / 1000f * 8f) / 2, 28);
            stream.showText(text);
            stream.endText();
            stream.close();
            stream = null;
        }

        private void ensure(float needed) throws IOException {
            if (y - needed < MARGIN + 20) {
                newPage();
            }
        }

        void gap(float amount) {
            y -= amount;
        }

        void heading(String text) throws IOException {
            ensure(30);
            draw(text, 12f, MARGIN, y);
            y -= 6;
            stream.moveTo(MARGIN, y);
            stream.lineTo(width - MARGIN, y);
            stream.stroke();
            y -= LEADING;
        }

        void line(String text, float size) throws IOException {
            for (String wrapped : wrap(clean(text), size, width - 2 * MARGIN)) {
                ensure(LEADING);
                draw(wrapped, size, MARGIN, y);
                y -= size + 5;
            }
        }

        void paragraph(String text) throws IOException {
            line(text, BODY_SIZE);
        }

        void indented(String text) throws IOException {
            for (String wrapped : wrap(clean(text), BODY_SIZE, width - 2 * MARGIN - 16)) {
                ensure(LEADING);
                draw(wrapped, BODY_SIZE, MARGIN + 16, y);
                y -= LEADING - 2;
            }
        }

        void indentedMarked(String text) throws IOException {
            indented(text);
        }

        void image(byte[] png, float maxWidth, float maxHeight) throws IOException {
            if (png == null) {
                return;
            }
            PDImageXObject image = PDImageXObject.createFromByteArray(document, png, "signature");
            float scale = Math.min(maxWidth / image.getWidth(), maxHeight / image.getHeight());
            float w = image.getWidth() * scale;
            float h = image.getHeight() * scale;
            ensure(h + 10);
            y -= h;
            stream.drawImage(image, MARGIN, y, w, h);
            y -= 6;
        }

        private void draw(String text, float size, float x, float yy) throws IOException {
            stream.beginText();
            stream.setFont(font, size);
            stream.newLineAtOffset(x, yy);
            stream.showText(text);
            stream.endText();
        }

        private String clean(String text) {
            return ConsentPdfRenderer.clean(font, text);
        }

        private List<String> wrap(String text, float size, float maxWidth) throws IOException {
            List<String> lines = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            int lastSpace = -1;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                current.append(c);
                if (c == ' ') {
                    lastSpace = current.length() - 1;
                }
                if (font.getStringWidth(current.toString()) / 1000f * size > maxWidth) {
                    int cut = lastSpace > 0 ? lastSpace : current.length() - 1;
                    lines.add(current.substring(0, cut).stripTrailing());
                    String rest = current.substring(cut).stripLeading();
                    current = new StringBuilder(rest);
                    lastSpace = -1;
                }
            }
            if (!current.isEmpty() || lines.isEmpty()) {
                lines.add(current.toString());
            }
            return lines;
        }

        @Override
        public void close() throws IOException {
            finishPage();
        }
    }
}
