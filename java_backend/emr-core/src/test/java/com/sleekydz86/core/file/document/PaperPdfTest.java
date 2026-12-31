package com.sleekydz86.core.file.document;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PaperPdfTest {

    private static final String FONT_PROPERTY = "consent.pdf.font-path";
    private static final Path CARE_FONT = Path.of("../emr-care/src/main/resources/fonts/NanumGothic-Regular.ttf");
    private static final String MARK = "미서명 / 정식 발급 전";
    private static final List<DocumentColumn> COLUMNS = List.of(
            DocumentColumn.left("처방 의약품의 명칭", 60), DocumentColumn.right("1회 투약량", 40));
    private static final PaperSheet.Signer SIGNER =
            new PaperSheet.Signer("정해인", "12345", "한빛병원", "서울시 중구", "02-1234-5678");

    private static boolean fontSet;

    @BeforeAll
    static void useBundledFont() {
        if (System.getProperty(FONT_PROPERTY) == null && Files.isRegularFile(CARE_FONT)) {
            System.setProperty(FONT_PROPERTY, CARE_FONT.toAbsolutePath().toString());
            fontSet = true;
        }
    }

    @AfterAll
    static void restoreFont() {
        if (fontSet) {
            System.clearProperty(FONT_PROPERTY);
        }
    }

    @Test
    @DisplayName("한 줄 칸에 줄바꿈을 많이 넣어도 칸이 쪽보다 커지지 않고 내용이 모두 나온다")
    void lineBreaksInCellStayOnPage() throws IOException {
        // given
        String long500 = "가\n".repeat(249) + "끝";
        PaperSheet sheet = new PaperSheet("진단서", "1", PaperSheet.Style.OPINION, List.of(new PaperSheet.Grid(List.of(30, 70),
                List.of(List.of(PaperSheet.Cell.label("용도"), PaperSheet.Cell.value(long500))))), SIGNER);

        // when
        byte[] pdf = PaperPdf.write(sheet, null, "발급 전", MARK);

        // then
        assertThat(PaperPdf.pages(pdf, null)).hasSize(1);
        assertThat(text(pdf)).contains("끝");
    }

    @Test
    @DisplayName("서명한 문서에는 내용과 서명 그림과 그림 서명이라는 안내가 들어간다")
    void signedPaper() throws IOException {
        // given
        PaperSheet sheet = sheet("1정", "식후에 드세요");

        // when
        byte[] pdf = PaperPdf.write(sheet, png(), "2026-12-30 10:00", null);

        // then
        assertThat(text(pdf)).contains("처방전", "아세트아미노펜정", "정해인", "12345", "한빛병원", "2026-12-30 10:00",
                PaperSheet.IMAGE_SIGNATURE_NOTE).doesNotContain("미서명", "서명 또는 날인");
        assertThat(images(pdf)).isEqualTo(1);
        save(pdf, null, "signed");
    }

    @Test
    @DisplayName("서명하지 않은 문서에는 미서명 표시와 빈 서명 칸이 있고 그림이 없다")
    void unsignedPaper() throws IOException {
        // given
        PaperSheet sheet = sheet("1정", "식후에 드세요");

        // when
        byte[] pdf = PaperPdf.write(sheet, null, "발급 전", MARK);

        // then
        assertThat(text(pdf)).contains("서명 또는 날인").doesNotContain(PaperSheet.IMAGE_SIGNATURE_NOTE);
        assertThat(images(pdf)).isZero();
        assertThat(red(PaperPdf.pages(pdf, null).get(0))).isPositive();
        save(pdf, null, "unsigned");
    }

    @Test
    @DisplayName("취소 표시는 보여 줄 때만 겹치고 보관한 파일은 바꾸지 않는다")
    void markIsOnlyOnView() throws IOException {
        // given
        byte[] pdf = PaperPdf.write(sheet("1정", "식후에 드세요"), png(), "2026-12-30 10:00", null);
        byte[] kept = pdf.clone();

        // when
        List<byte[]> plain = PaperPdf.pages(pdf, null);
        List<byte[]> cancelled = PaperPdf.pages(pdf, "취소된 문서");

        // then
        assertThat(red(plain.get(0))).isZero();
        assertThat(red(cancelled.get(0))).isPositive();
        assertThat(pdf).isEqualTo(kept);
        save(pdf, "취소된 문서", "cancelled");
    }

    @Test
    @DisplayName("글이 길면 다음 쪽으로 이어지고 잘리지 않는다")
    void longTextContinues() throws IOException {
        // given
        StringBuilder memo = new StringBuilder();
        for (int i = 1; i <= 120; i++) {
            memo.append("경과 기록 ").append(i).append(" 번째 줄\n");
        }

        // when
        byte[] pdf = PaperPdf.write(sheet("1정", memo.toString()), png(), "2026-12-30 10:00", MARK);

        // then
        List<byte[]> pages = PaperPdf.pages(pdf, null);
        assertThat(pages).hasSizeGreaterThan(2).allSatisfy(page -> assertThat(red(page)).isPositive());
        assertThat(text(pdf)).contains("경과 기록 1 번째 줄", "경과 기록 60 번째 줄", "경과 기록 120 번째 줄", "정해인");
    }

    @Test
    @DisplayName("표의 한 줄이 한 쪽보다 길어도 다음 쪽으로 이어지고 잘리지 않는다")
    void longRowContinues() throws IOException {
        // given
        StringBuilder drug = new StringBuilder("아세트아미노펜정");
        for (int i = 1; i <= 150; i++) {
            drug.append("\n주의 사항 ").append(i).append(" 번째 줄");
        }
        PaperSheet sheet = new PaperSheet("처방전", "1", PaperSheet.Style.PRESCRIPTION, List.of(
                new PaperSheet.Table(COLUMNS, List.of(List.of(drug.toString(), "1정"), List.of("이부프로펜정", "2정")), 0),
                PaperSheet.Grid.line(PaperSheet.Cell.signature("정해인"))), SIGNER);

        // when
        byte[] pdf = PaperPdf.write(sheet, png(), "2026-12-30 10:00", null);

        // then
        assertThat(lowest(pdf)).isGreaterThan(0);
        int pages = PaperPdf.pages(pdf, null).size();
        assertThat(pages).isGreaterThan(2);
        assertThat(text(pdf)).contains("이부프로펜정", "정해인", "1 / " + pages + " 쪽", pages + " / " + pages + " 쪽");
        assertThat(text(pdf).split("처방 의약품의 명칭", -1)).as("쪽이 넘어가면 머리글을 다시 넣는다").hasSizeGreaterThan(pages - 1);
        save(pdf, null, "long");
        for (int i = 1; i <= 150; i++) {
            assertThat(text(pdf)).contains("주의 사항 " + i + " 번째 줄");
        }
    }

    @Test
    @DisplayName("내용 값은 같은 내용이면 같고 한 칸만 달라도 다르며 칸 경계가 섞이지 않는다")
    void contentHash() {
        // given
        String first = sheet("1정", "식후에 드세요").contentSha256();

        // when then
        assertThat(sheet("1정", "식후에 드세요").contentSha256()).isEqualTo(first).hasSize(64);
        assertThat(sheet("2정", "식후에 드세요").contentSha256()).isNotEqualTo(first);
        assertThat(items("가", "나다").contentSha256()).isNotEqualTo(items("가나", "다").contentSha256());
    }

    @Test
    @DisplayName("편집용 사본은 사본이라고 밝히고 워드와 한글로 만들어진다")
    void editableCopy() throws IOException {
        // given
        DocumentReport copy = sheet("1정", "식후에 드세요\n물과 함께").editableCopy("2026-12-30 10:00");

        // when
        DocumentTable table = copy.tables().get(0);

        // then
        assertThat(table.title()).contains("사본");
        assertThat(table.rows().toString()).contains(PaperSheet.COPY_NOTE, "아세트아미노펜정", "물과 함께", "12345");
        for (DocumentFormat format : List.of(DocumentFormat.DOCX, DocumentFormat.HWP)) {
            assertThat(new DocumentExporter().write(copy, format)).isNotEmpty();
        }
    }

    private static PaperSheet items(String label, String value) {
        return new PaperSheet("처방전", "1", PaperSheet.Style.PRESCRIPTION, List.of(new PaperSheet.Grid(List.of(1, 1),
                List.of(List.of(PaperSheet.Cell.value(label), PaperSheet.Cell.value(value))))), SIGNER);
    }

    private static PaperSheet sheet(String dose, String memo) {
        return new PaperSheet("처방전", "2026-12-30 제 7 호", PaperSheet.Style.PRESCRIPTION, List.of(
                new PaperSheet.Grid(List.of(10, 20, 40, 30), List.of(
                        List.of(PaperSheet.Cell.label("환\n자").down(2), PaperSheet.Cell.label("성명"),
                                PaperSheet.Cell.value("남도현"), PaperSheet.Cell.signature("정해인").down(2)),
                        List.of(PaperSheet.Cell.label("환자번호"), PaperSheet.Cell.value("1001")),
                        List.of(PaperSheet.Cell.label("면허번호").across(2), PaperSheet.Cell.value("12345"),
                                PaperSheet.Cell.value("한빛병원")))),
                new PaperSheet.Table(COLUMNS, List.of(List.of("아세트아미노펜정\n빈속에는 피하세요", dose)), 3),
                new PaperSheet.Section("조제 시 참고사항", memo, false, 30),
                PaperSheet.Grid.line(PaperSheet.Cell.issued(DocumentColumn.Align.LEFT))), SIGNER);
    }

    private static void save(byte[] pdf, String mark, String name) throws IOException {
        String folder = System.getenv("HM_PAPER_OUT");
        if (folder != null) {
            java.nio.file.Files.write(java.nio.file.Path.of(folder, name + ".png"), PaperPdf.pages(pdf, mark).get(0));
            if (PaperPdf.pages(pdf, mark).size() > 1) {
                java.nio.file.Files.write(java.nio.file.Path.of(folder, name + "-2.png"), PaperPdf.pages(pdf, mark).get(1));
            }
        }
    }

    private static String text(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    private static float lowest(byte[] pdf) throws IOException {
        float[] lowest = {Float.MAX_VALUE};
        try (PDDocument document = Loader.loadPDF(pdf)) {
            new PDFTextStripper() {
                @Override
                protected void processTextPosition(org.apache.pdfbox.text.TextPosition position) {
                    lowest[0] = Math.min(lowest[0], position.getPageHeight() - position.getYDirAdj());
                    super.processTextPosition(position);
                }
            }.getText(document);
        }
        return lowest[0];
    }

    private static int images(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            var resources = document.getPage(0).getResources();
            int images = 0;
            for (var name : resources.getXObjectNames()) {
                images += resources.isImageXObject(name) ? 1 : 0;
            }
            return images;
        }
    }

    private static long red(byte[] png) throws IOException {
        BufferedImage image = ImageIO.read(new java.io.ByteArrayInputStream(png));
        long red = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                Color color = new Color(image.getRGB(x, y));
                red += color.getRed() - color.getBlue() > 30 ? 1 : 0;
            }
        }
        return red;
    }

    private static byte[] png() throws IOException {
        BufferedImage image = new BufferedImage(300, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D pen = image.createGraphics();
        pen.setColor(Color.BLACK);
        pen.fillRect(30, 40, 200, 6);
        pen.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
