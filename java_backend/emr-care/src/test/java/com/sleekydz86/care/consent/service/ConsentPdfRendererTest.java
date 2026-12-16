package com.sleekydz86.care.consent.service;

import com.sleekydz86.care.consent.dto.StaffEntry;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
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
import java.util.List;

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
