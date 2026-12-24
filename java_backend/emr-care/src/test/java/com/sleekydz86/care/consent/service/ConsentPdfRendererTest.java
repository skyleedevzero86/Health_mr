package com.sleekydz86.care.consent.service;

import com.sleekydz86.care.consent.dto.StaffEntry;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ConsentPdfRendererTest {

    private final ConsentPdfRenderer renderer = new ConsentPdfRenderer();

    @Test
    @DisplayName("한글 동의서가 PDF로 만들어지고 글자와 서명이 들어간다")
    void rendersKoreanTextAndSignature() throws IOException {
        // given
        ConsentPdfModel model = model("수술의 필요성과 방법을 설명했습니다", png(), null, null);

        // when
        byte[] pdf = renderer.render(model);

        // then
        assertThat(new String(pdf, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(loaded);
            assertThat(text).contains("수술 동의서").contains("홍길동").contains("수술의 필요성과 방법을 설명했습니다")
                    .contains("김의사").contains("[v]").contains("대리인").contains("가상 데이터");
            assertThat(loaded.getPage(0).getResources().getXObjectNames()).isNotEmpty();
        }
    }

    @Test
    @DisplayName("글꼴이 문서에 들어가고 서로 다른 한글은 화면에 서로 다른 모양으로 그려진다")
    void drawsKoreanGlyphs() throws IOException {
        // given
        byte[] first = renderer.render(model("가나다라마바사", null, null, null));
        byte[] second = renderer.render(model("아자차카타파하", null, null, null));

        // when
        BufferedImage firstPage = firstPage(first);
        BufferedImage secondPage = firstPage(second);

        // then
        try (PDDocument loaded = Loader.loadPDF(first)) {
            for (var name : loaded.getPage(0).getResources().getFontNames()) {
                PDFont font = loaded.getPage(0).getResources().getFont(name);
                assertThat(font.isEmbedded()).isTrue();
            }
        }
        assertThat(differentPixels(firstPage, secondPage)).isGreaterThan(100);
    }

    private static BufferedImage firstPage(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFRenderer(document).renderImageWithDPI(0, 96);
        }
    }

    private static int differentPixels(BufferedImage a, BufferedImage b) {
        int count = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    count++;
                }
            }
        }
        return count;
    }

    @Test
    @DisplayName("글꼴에 없는 글자가 있어도 만들기가 실패하지 않는다")
    void unsupportedCharactersDoNotFail() throws IOException {
        // given
        ConsentPdfModel model = model("이모지 😀 와 특수문자 \u0007 포함", png(), null, null);

        // when
        byte[] pdf = renderer.render(model);

        // then
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            assertThat(loaded.getNumberOfPages()).isGreaterThanOrEqualTo(1);
        }
    }

    @Test
    @DisplayName("내용이 길면 여러 쪽으로 나뉘고 쪽 번호가 붙는다")
    void longContentSpansPages() throws IOException {
        // given
        ConsentPdfModel model = model("가나다라 ".repeat(1800), png(), null, null);

        // when
        byte[] pdf = renderer.render(model);

        // then
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            assertThat(loaded.getNumberOfPages()).isGreaterThan(1);
            assertThat(new PDFTextStripper().getText(loaded)).contains("- 2 -");
        }
    }

    @Test
    @DisplayName("정정본에는 정정 대상과 사유가 적힌다")
    void correctionIsShown() throws IOException {
        // given
        ConsentPdfModel model = model("내용", png(), 5L, "수술 부위 오기 정정");

        // when
        byte[] pdf = renderer.render(model);

        // then
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            assertThat(new PDFTextStripper().getText(loaded)).contains("정정본").contains("수술 부위 오기 정정");
        }
    }

    @Test
    @DisplayName("같은 내용은 같은 문서 본문을 만든다")
    void sameInputGivesSameText() throws IOException {
        // given
        ConsentPdfModel model = model("동일 내용", png(), null, null);

        // when
        byte[] first = renderer.render(model);
        byte[] second = renderer.render(model);

        // then
        try (PDDocument a = Loader.loadPDF(first); PDDocument b = Loader.loadPDF(second)) {
            assertThat(new PDFTextStripper().getText(a)).isEqualTo(new PDFTextStripper().getText(b));
        }
    }

    @Test
    @DisplayName("글꼴 경로를 지정하면 그 글꼴로 만들고 없는 경로면 분명히 실패한다")
    void configuredFontPathIsUsed() throws IOException {
        // given
        java.nio.file.Path copy = java.nio.file.Files.createTempFile("font", ".ttf");
        try (java.io.InputStream in = getClass().getResourceAsStream("/fonts/NanumGothic-Regular.ttf")) {
            java.nio.file.Files.copy(in, copy, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        System.setProperty(ConsentPdfRenderer.FONT_PATH_PROPERTY, copy.toString());
        try {
            // when
            byte[] pdf = renderer.render(model("지정 글꼴", png(), null, null));

            // then
            assertThat(new String(pdf, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
            System.setProperty(ConsentPdfRenderer.FONT_PATH_PROPERTY, copy + ".missing");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> renderer.render(model("x", png(), null, null)))
                    .hasRootCauseInstanceOf(IOException.class);
        } finally {
            System.clearProperty(ConsentPdfRenderer.FONT_PATH_PROPERTY);
            java.nio.file.Files.deleteIfExists(copy);
        }
    }

    @Test
    @DisplayName("병원 양식 첫 쪽에 환자와 병력과 병원 이름이 들어가고 설명 기록은 다음 쪽에 남는다")
    void hospitalFormFirstPage() throws IOException {
        // given
        ConsentPdfModel model = formModel("SELF", null, "없음");

        // when
        byte[] pdf = renderer.render(model);

        // then
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            String form = pageText(loaded, 1);
            String record = pageText(loaded, 2);
            assertThat(form).contains("수술동의서", "홍길동", "남", "900101-1******", "복강경 충수 절제술", "한빛병원")
                    .contains("기왕력", "특이체질", "고/저혈압", "심장병", "약으로 인한 사고", "알레르기", "당뇨병", "출혈소인", "마약사고")
                    .contains("상기 환자 또는 대리인", "2026 년", "12 월", "16 일");
            assertThat(record).contains("설명 기록", "급성 충수염", "김의사 집도의 전문의", "[v]", "환자가 알린 병력")
                    .contains("동의서 번호 7   - 2 -");
            assertThat(form).doesNotContain("정정본");
        }
    }

    @Test
    @DisplayName("대리인이 서명하면 관계를 적고 받지 않은 대리인의 주소와 주민등록번호는 비워 둔다")
    void proxySignerLeavesUnknownFieldsBlank() throws IOException {
        // given
        ConsentPdfModel model = formModel("PROXY", "부모", "없음");

        // when
        byte[] pdf = renderer.render(model);

        // then
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            String form = pageText(loaded, 1);
            assertThat(form).contains("홍부모 (부모)");
            assertThat(form.split("900101-1", -1)).hasSize(2);
            assertThat(form.split("종로구", -1)).hasSize(2);
        }
    }

    @Test
    @DisplayName("칸보다 긴 병력은 잘라 쓰지 않고 뒤쪽 기록을 보라고 적고 전체 내용을 남긴다")
    void longHistoryIsKeptInRecord() throws IOException {
        // given
        String history = "페니실린 투여 뒤 두드러기와 호흡 곤란이 있었고 응급실에서 치료받은 적이 있음 끝부분확인";

        // when
        byte[] pdf = renderer.render(formModel("SELF", null, history));

        // then
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            assertThat(pageText(loaded, 1)).contains("뒤쪽 설명 기록 참조").doesNotContain("페니실린");
            assertThat(new PDFTextStripper().getText(loaded)).contains("끝부분확인");
        }
    }

    @Test
    @DisplayName("첫 쪽에 들어가지 않는 긴 안내문은 다음 쪽에 전체를 남긴다")
    void longBodyIsKeptInRecord() throws IOException {
        // given
        String body = "안내 문장입니다. ".repeat(200) + "안내문마지막";
        ConsentPdfModel source = formModel("SELF", null, "없음");
        ConsentPdfModel model = withBody(source, body);

        // when
        byte[] pdf = renderer.render(model);

        // then
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            assertThat(pageText(loaded, 1)).contains("안내문 전체는 뒤쪽 설명 기록 참조").contains("한빛병원");
            assertThat(new PDFTextStripper().getText(loaded)).contains("안내문마지막");
        }
    }

    @Test
    @DisplayName("정정본은 첫 쪽 아래 여백에 정정 대상 번호를 적는다")
    void correctionIsMarkedOnFirstPage() throws IOException {
        // given
        ConsentPdfModel m = formModel("SELF", null, "없음");
        ConsentPdfModel corrected = new ConsentPdfModel(m.title(), m.templateCode(), m.templateVersion(), m.bodyText(),
                m.patientName(), m.patientNo(), m.treatmentId(), m.explanation(), m.staff(), m.checks(),
                m.doctorName(), m.explainedAt(), m.signerType(), m.signerName(), m.signerRelation(), m.signedAt(),
                m.signaturePng(), m.confirmedAt(), 8L, 7L, "수술명 오기", m.form());

        // when
        byte[] pdf = renderer.render(corrected);

        // then
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            assertThat(pageText(loaded, 1)).contains("정정본. 동의서 번호 8. 정정 대상 번호 7");
        }
    }

    @Test
    @DisplayName("허용하는 가장 긴 안내문도 화면 제한 시간 안에 문서가 만들어진다")
    void longestBodyRendersInTime() throws IOException {
        // given
        String spaced = "안내 문장입니다. ".repeat(500);
        String joined = "가".repeat(5000);

        // when
        long started = System.nanoTime();
        renderer.render(withBody(formModel("SELF", null, "없음"), spaced));
        renderer.render(withBody(formModel("SELF", null, "없음"), joined));
        long seconds = java.time.Duration.ofNanos(System.nanoTime() - started).toSeconds();

        // then
        assertThat(seconds).isLessThan(10);
    }

    @Test
    @DisplayName("병원 양식 첫 쪽은 글꼴에 따라 없을 수 있는 전각 공백을 쓰지 않는다")
    void formPageHasNoIdeographicSpace() throws IOException {
        // given
        ConsentPdfModel model = formModel("SELF", null, "없음");

        // when
        byte[] pdf = renderer.render(model);

        // then
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setEndPage(1);
            assertThat(stripper.getText(document))
                    .doesNotContain("\u3000")
                    .containsPattern("성 +명")
                    .containsPattern("주 +소");
        }
    }

    private static String pageText(PDDocument document, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(document).replace('\u3000', ' ');
    }

    private static ConsentPdfModel withBody(ConsentPdfModel m, String body) {
        return new ConsentPdfModel(m.title(), m.templateCode(), m.templateVersion(), body, m.patientName(),
                m.patientNo(), m.treatmentId(), m.explanation(), m.staff(), m.checks(), m.doctorName(),
                m.explainedAt(), m.signerType(), m.signerName(), m.signerRelation(), m.signedAt(), m.signaturePng(),
                m.confirmedAt(), m.consentId(), m.correctsConsentId(), m.correctionReason(), m.form());
    }

    private static ConsentPdfModel formModel(String signerType, String relation, String allergy) throws IOException {
        com.sleekydz86.care.consent.dto.TemplateRequest template;
        try (java.io.InputStream in = ConsentPdfRendererTest.class.getResourceAsStream("/consent/templates/surgery.tpl")) {
            template = ConsentJson.mapper().readValue(in, com.sleekydz86.care.consent.dto.TemplateRequest.class);
        }
        Map<String, String> values = new LinkedHashMap<>();
        template.sections().forEach(section -> values.put(section.key(), "없음"));
        values.put("diagnosis", "급성 충수염");
        values.put("procedure", "복강경 충수 절제술");
        values.put("allergy", allergy);
        List<ConsentPdfModel.Line> all = template.sections().stream()
                .map(section -> new ConsentPdfModel.Line(section.label(), values.get(section.key()))).toList();
        List<ConsentPdfModel.Line> lines = all.subList(0, 6);
        return new ConsentPdfModel(template.title(), template.code(), 2, template.bodyText(), "홍길동", 1001L, 10L,
                lines, List.of(new StaffEntry("김의사", "집도의", true)),
                List.of(new ConsentPdfModel.CheckLine("충분한 설명을 들었습니다", true, true)),
                "김의사", LocalDateTime.of(2026, 12, 16, 10, 0), signerType,
                "PROXY".equals(signerType) ? "홍부모" : "홍길동", relation,
                LocalDateTime.of(2026, 12, 16, 10, 5), signature(), LocalDateTime.of(2026, 12, 16, 10, 10),
                7L, null, null,
                new ConsentPdfModel.Form("한빛병원", "M", "900101-1******", "서울특별시 종로구 ***", values,
                        all.subList(6, all.size())));
    }

    private static byte[] signature() throws IOException {
        BufferedImage image = new BufferedImage(200, 70, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D graphics = image.createGraphics();
        graphics.setColor(java.awt.Color.BLACK);
        graphics.setStroke(new java.awt.BasicStroke(4));
        graphics.drawPolyline(new int[]{15, 60, 80, 120, 150, 185}, new int[]{50, 15, 55, 20, 52, 30}, 6);
        graphics.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static ConsentPdfModel model(String explanation, byte[] signature, Long corrects, String reason) {
        List<StaffEntry> staff = new ArrayList<>(List.of(new StaffEntry("김의사", "집도의", true)));
        return new ConsentPdfModel("수술 동의서", "SURGERY", 1, "안내문입니다.", "홍길동", 1001L, null,
                List.of(new ConsentPdfModel.Line("진단명", explanation)), staff,
                List.of(new ConsentPdfModel.CheckLine("충분한 설명을 들었습니다", true, true)),
                "김의사", LocalDateTime.of(2026, 12, 16, 10, 0), "PROXY", "홍부모", "부모",
                LocalDateTime.of(2026, 12, 16, 10, 5), signature, LocalDateTime.of(2026, 12, 16, 10, 10),
                7L, corrects, reason);
    }

    static byte[] png() throws IOException {
        BufferedImage image = new BufferedImage(120, 40, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 120; x++) {
            image.setRGB(x, 20, 0xFFFFFF);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
