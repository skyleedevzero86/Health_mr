package com.sleekydz86.care.consent.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;

import java.awt.Color;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

final class ConsentFormPage implements AutoCloseable {

    private static final float UNIT = PDRectangle.A4.getWidth() / 992f;
    private static final float LEFT = 120f;
    private static final float RIGHT = 874f;
    private static final float CENTER = 498f;
    private static final float ROW = 33.8f;
    private static final float TEXT = 15.5f;
    private static final float SIGNATURE_WIDTH = 150f;
    private static final float WORD_GAP = 8.5f;
    private static final float BODY_LEFT = 128f;
    private static final float BODY_RIGHT = 866f;
    private static final float BODY_TOP = 386f;
    private static final float BODY_BOTTOM = 680f;
    private static final float BODY_PITCH = 24f;
    private static final Color LABEL_FILL = new Color(243, 243, 243);
    private static final Color DOTTED = new Color(162, 162, 162);
    private static final Color GRAY = new Color(95, 95, 95);
    private static final String MORE = "뒤쪽 설명 기록 참조";
    private static final String NOTICE_FIRST = "본 동의서는 본인의 서명이나 날인으로 유효하나 미성년자 또는 본인이 서명하기 어려운 신체적, 정신적";
    private static final String NOTICE_SECOND = "지장이 있을 때는 보호자 또는 가까운 가족이 대리 서명날인 해야 합니다.";

    private final PDDocument document;
    private final PDType0Font font;
    private final UnaryOperator<String> clean;
    private final PDPageContentStream stream;

    ConsentFormPage(PDDocument document, PDType0Font font, UnaryOperator<String> clean) throws IOException {
        this.document = document;
        this.font = font;
        this.clean = clean;
        PDPage page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        this.stream = new PDPageContentStream(document, page);
    }

    void write(ConsentPdfModel m) throws IOException {
        ConsentPdfModel.Form form = m.form();
        centered(clean.apply(m.title()), CENTER, 157f, 35f, Color.BLACK, true, 740f);

        float top = 226f;
        row(top, "성   명", m.patientName(), "성   별", gender(form.gender()));
        row(top + ROW, "주민등록번호", form.maskedRrn(), procedureLabel(form), procedure(form));
        wideRow(top + ROW * 2, "주   소", form.address(), 261f, Color.BLACK);
        solid(LEFT, RIGHT, top, 2f);

        body(m.bodyText());
        centered(date(m.signedAt()), CENTER, 722f, TEXT, GRAY, false, 400f);

        top = 770f;
        row(top, "기왕력", form.value("pastHistory"), "천   식", form.value("asthma"));
        row(top + ROW, "특이체질", form.value("constitution"), "알레르기", form.value("allergy"));
        row(top + ROW * 2, "고/저혈압", form.value("bloodPressure"), "당뇨병", form.value("diabetes"));
        row(top + ROW * 3, "심장병", form.value("heartDisease"), "출혈소인", form.value("bleeding"));
        row(top + ROW * 4, "약으로 인한 사고", form.value("drugAccident"), "마약사고", form.value("narcoticAccident"));
        dotted(LEFT, top, RIGHT, top);
        boolean proxy = "PROXY".equals(m.signerType());
        wideRow(top + ROW * 5, "상기 환자 또는 대리인", signer(m, proxy), 318f, RIGHT - SIGNATURE_WIDTH - 10, GRAY);
        signature(m.signaturePng(), top + ROW * 5);
        wideRow(top + ROW * 6, "주   소", proxy ? "" : form.address(), 318f, Color.BLACK);
        wideRow(top + ROW * 7, "주민등록번호", proxy ? "" : form.maskedRrn(), 318f, GRAY);

        justified(NOTICE_FIRST, 1090f, BODY_LEFT, 851f);
        sentence(NOTICE_SECOND, BODY_LEFT, 1114f, WORD_GAP);
        centered(date(m.signedAt()), CENTER, 1186f, TEXT, GRAY, false, 400f);
        dotted(LEFT, 1226f, RIGHT, 1226f);
        centered(clean.apply(form.institutionName()), CENTER, 1274f, 23f, Color.BLACK, true, 740f);
        solid(LEFT, RIGHT, 1306f, 1.2f);
        if (m.correctsConsentId() != null) {
            centered("정정본. 동의서 번호 " + m.consentId() + ". 정정 대상 번호 " + m.correctsConsentId(), CENTER, 1334f, 12f,
                    GRAY, false, 740f);
        }
    }

    static boolean bodyFits(PDType0Font font, String body, UnaryOperator<String> clean) throws IOException {
        return bodyLines(font, body, clean).size() <= maxBodyLines();
    }

    private static int maxBodyLines() {
        return (int) ((BODY_BOTTOM - BODY_TOP) / BODY_PITCH) + 1;
    }

    private void body(String body) throws IOException {
        List<BodyLine> lines = bodyLines(font, body, clean);
        if (lines.size() > maxBodyLines()) {
            lines = new ArrayList<>(lines.subList(0, maxBodyLines() - 1));
            lines.add(new BodyLine("안내문 전체는 " + MORE, false, 0f));
        }
        float y = BODY_TOP;
        for (BodyLine line : lines) {
            if (line.wrapped()) {
                justified(line.text(), y, BODY_LEFT + line.indent(), BODY_RIGHT);
            } else {
                sentence(line.text(), BODY_LEFT + line.indent(), y, WORD_GAP);
            }
            y += BODY_PITCH;
        }
    }

    private static List<BodyLine> bodyLines(PDType0Font font, String body, UnaryOperator<String> clean)
            throws IOException {
        List<BodyLine> lines = new ArrayList<>();
        for (String raw : body.split("\\R", -1)) {
            float indent = raw.startsWith(" ") ? 16f : 0f;
            float room = BODY_RIGHT - BODY_LEFT - indent;
            StringBuilder line = new StringBuilder();
            float used = 0;
            for (String word : clean.apply(raw).strip().split(" +")) {
                for (String piece : pieces(font, word, room)) {
                    float needed = width(font, piece, TEXT);
                    if (!line.isEmpty() && used + WORD_GAP + needed > room) {
                        lines.add(new BodyLine(line.toString(), true, indent));
                        line.setLength(0);
                    }
                    used = line.isEmpty() ? needed : used + WORD_GAP + needed;
                    line.append(line.isEmpty() ? "" : " ").append(piece);
                }
            }
            lines.add(new BodyLine(line.toString(), false, indent));
        }
        return lines;
    }

    private void row(float top, String label, String value, String secondLabel, String secondValue)
            throws IOException {
        cell(top, LEFT, 261f, label, Color.BLACK);
        cell(top, 497f, 638f, secondLabel, Color.BLACK);
        value(value, 261f, 497f, top);
        value(secondValue, 638f, RIGHT, top);
        dotted(261f, top, 261f, top + ROW);
        dotted(497f, top, 497f, top + ROW);
        dotted(638f, top, 638f, top + ROW);
        dotted(LEFT, top + ROW, RIGHT, top + ROW);
    }

    private void wideRow(float top, String label, String value, float split, Color color) throws IOException {
        wideRow(top, label, value, split, RIGHT, color);
    }

    private void wideRow(float top, String label, String value, float split, float valueRight, Color color)
            throws IOException {
        cell(top, LEFT, split, label, color);
        value(value, split, valueRight, top);
        dotted(split, top, split, top + ROW);
        dotted(LEFT, top + ROW, RIGHT, top + ROW);
    }

    private void cell(float top, float left, float right, String label, Color color) throws IOException {
        stream.setNonStrokingColor(LABEL_FILL);
        stream.addRect(x(left), y(top + ROW - 0.6f), (right - left) * UNIT, (ROW - 1.2f) * UNIT);
        stream.fill();
        centered(label, (left + right) / 2, top + 22.5f, TEXT, color, false, right - left - 8);
    }

    private void value(String value, float left, float right, float top) throws IOException {
        String shown = clean.apply(value).strip();
        float room = right - left - 20;
        float size = TEXT;
        while (size > 10f && width(font, shown, size) > room) {
            size -= 0.5f;
        }
        if (width(font, shown, size) > room) {
            shown = MORE;
            size = 13f;
        }
        text(shown, left + 10, top + 22.5f, size, Color.BLACK, false);
    }

    private void signature(byte[] png, float top) throws IOException {
        if (png == null) {
            return;
        }
        PDImageXObject image = PDImageXObject.createFromByteArray(document, png, "signature");
        float height = ROW - 4;
        float scale = Math.min(SIGNATURE_WIDTH / image.getWidth(), height / image.getHeight());
        float w = image.getWidth() * scale;
        float h = image.getHeight() * scale;
        stream.drawImage(image, x(RIGHT - 10 - w), y(top + 2 + h + (height - h) / 2), w * UNIT, h * UNIT);
    }

    private void centered(String value, float center, float baseline, float size, Color color, boolean bold, float room)
            throws IOException {
        float fitted = size;
        while (fitted > 9f && width(font, value, fitted) > room) {
            fitted -= 0.5f;
        }
        text(value, center - width(font, value, fitted) / 2, baseline, fitted, color, bold);
    }

    private void justified(String value, float baseline, float left, float right) throws IOException {
        String[] words = value.split(" +");
        float used = 0;
        for (String word : words) {
            used += width(font, word, TEXT);
        }
        sentence(value, left, baseline, words.length > 1 ? (right - left - used) / (words.length - 1) : 0);
    }

    private void sentence(String value, float left, float baseline, float gap) throws IOException {
        float cursor = left;
        for (String word : value.split(" +")) {
            text(word, cursor, baseline, TEXT, GRAY, false);
            cursor += width(font, word, TEXT) + gap;
        }
    }

    private static List<String> pieces(PDType0Font font, String word, float room) throws IOException {
        if (width(font, word, TEXT) <= room) {
            return List.of(word);
        }
        List<String> found = new ArrayList<>();
        StringBuilder piece = new StringBuilder();
        float used = 0;
        for (int codePoint : word.codePoints().toArray()) {
            String letter = Character.toString(codePoint);
            float needed = width(font, letter, TEXT);
            if (used + needed > room) {
                found.add(piece.toString());
                piece.setLength(0);
                used = 0;
            }
            piece.append(letter);
            used += needed;
        }
        found.add(piece.toString());
        return found;
    }

    private void text(String value, float left, float baseline, float size, Color color, boolean bold)
            throws IOException {
        if (value.isEmpty()) {
            return;
        }
        stream.setNonStrokingColor(color);
        stream.beginText();
        if (bold) {
            stream.setStrokingColor(color);
            stream.setLineWidth(size * UNIT * 0.045f);
            stream.setRenderingMode(RenderingMode.FILL_STROKE);
        } else {
            stream.setRenderingMode(RenderingMode.FILL);
        }
        stream.setFont(font, size * UNIT);
        stream.newLineAtOffset(x(left), y(baseline));
        stream.showText(value);
        stream.endText();
    }

    private void dotted(float x1, float y1, float x2, float y2) throws IOException {
        stream.setStrokingColor(DOTTED);
        stream.setLineWidth(UNIT);
        stream.setLineDashPattern(new float[]{2 * UNIT, 2 * UNIT}, 0);
        line(x1, y1, x2, y2);
        stream.setLineDashPattern(new float[]{}, 0);
    }

    private void solid(float x1, float x2, float at, float thickness) throws IOException {
        stream.setStrokingColor(Color.BLACK);
        stream.setLineWidth(thickness * UNIT);
        line(x1, at, x2, at);
    }

    private void line(float x1, float y1, float x2, float y2) throws IOException {
        stream.moveTo(x(x1), y(y1));
        stream.lineTo(x(x2), y(y2));
        stream.stroke();
    }

    private static String signer(ConsentPdfModel m, boolean proxy) {
        String relation = m.signerRelation();
        return m.signerName() + (proxy && relation != null && !relation.isBlank() ? " (" + relation + ")" : "");
    }

    private static String procedureLabel(ConsentPdfModel.Form form) {
        return form.values().containsKey("procedure") ? "수술명" : "진단명";
    }

    private static String procedure(ConsentPdfModel.Form form) {
        return form.values().containsKey("procedure") ? form.value("procedure") : form.value("diagnosis");
    }

    private static String gender(String code) {
        if ("M".equalsIgnoreCase(code)) {
            return "남";
        }
        return "F".equalsIgnoreCase(code) ? "여" : code;
    }

    private static String date(LocalDateTime time) {
        return time == null ? "20      년      월      일"
                : "%d 년   %d 월   %d 일".formatted(time.getYear(), time.getMonthValue(), time.getDayOfMonth());
    }

    private static float width(PDType0Font font, String value, float size) throws IOException {
        return font.getStringWidth(value) / 1000f * size;
    }

    private static float x(float value) {
        return value * UNIT;
    }

    private static float y(float value) {
        return PDRectangle.A4.getHeight() - value * UNIT;
    }

    @Override
    public void close() throws IOException {
        stream.close();
    }

    private record BodyLine(String text, boolean wrapped, float indent) {
    }
}
