package com.sleekydz86.core.file.document;

import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.object.bodytext.control.ControlSectionDefine;
import kr.dogfoot.hwplib.object.bodytext.control.sectiondefine.PaperDirection;
import kr.dogfoot.hwplib.reader.HWPReader;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractMethod;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractor;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.PDFTextStripperByArea;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FontScheme;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFPicture;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.imageio.ImageIO;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class DocumentExporterTest {

    private static final String FONT_PROPERTY = "consent.pdf.font-path";
    private static final Path CARE_FONT = Path.of("../emr-care/src/main/resources/fonts/NanumGothic-Regular.ttf");
    private static final List<DocumentColumn> VISIT_COLUMNS = List.of(
            DocumentColumn.center("일  자", 28),
            DocumentColumn.center("접  수", 23),
            DocumentColumn.center("진료 완료", 25).under("처 리  결 과"),
            DocumentColumn.center("취  소", 23).under("처 리  결 과"),
            DocumentColumn.center("완료율", 24));

    private static boolean fontSet;

    private final DocumentExporter exporter = new DocumentExporter();

    @BeforeAll
    static void useFontOfConsentForm() {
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

    @ParameterizedTest
    @EnumSource(DocumentFormat.class)
    @DisplayName("네 형식 모두 제목과 조건과 단위와 머리글과 값과 합계와 안내를 담는다")
    void everyFormatHoldsWholeTable(DocumentFormat format) throws Exception {
        // given
        DocumentTable table = visits(3, "09:00 ~ 18:00 밖의 접수 2건은 넣지 않았습니다.");

        // when
        String text = text(exporter.write(table, format), format);

        // then
        assertThat(squeeze(text)).contains("월별진료통계", "조회기간:2026-12-01~2026-12-31", "[단위:건]", "일자", "접수", "처리결과",
                "진료완료", "취소", "완료율", "12월3일", "1,203", "75.5%", "합계", "3,606", "밖의접수2건은넣지않았습니다.");
    }

    @Test
    @DisplayName("엑셀은 숫자를 숫자로 적고 묶은 머리글과 반복할 머리글과 가로 인쇄를 갖춘다")
    void excelKeepsNumbersAndPrintSettings() throws Exception {
        // given
        DocumentTable table = visits(2, null);

        // when
        byte[] content = exporter.write(table, DocumentFormat.XLSX);

        // then
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(content))) {
            Sheet sheet = workbook.getSheetAt(0);
            Row firstDay = sheet.getRow(4);
            assertThat(firstDay.getCell(1).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(firstDay.getCell(1).getNumericCellValue()).isEqualTo(1201);
            assertThat(new DataFormatter().formatCellValue(firstDay.getCell(4))).isEqualTo("75.5%");
            assertThat(sheet.getMergedRegions()).extracting(Object::toString)
                    .anyMatch(region -> region.contains("A1:E1")).anyMatch(region -> region.contains("C3:D3"))
                    .anyMatch(region -> region.contains("A3:A4"));
            assertThat(sheet.getRepeatingRows().formatAsString()).isEqualTo("3:4");
            assertThat(sheet.getPrintSetup().getLandscape()).isTrue();
        }
    }

    @Test
    @DisplayName("엑셀은 등호로 시작하는 글자를 수식이 아니라 글자로 적고 칸보다 길면 글자를 줄인다")
    void excelWritesFormulaTextAsText() throws Exception {
        // given
        DocumentTable table = names(List.of("=1+1"));

        // when
        byte[] content = exporter.write(table, DocumentFormat.XLSX);

        // then
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(content))) {
            assertThat(workbook.getSheetAt(0).getRow(3).getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(workbook.getSheetAt(0).getRow(3).getCell(0).getStringCellValue()).isEqualTo("=1+1");
            assertThat(workbook.getSheetAt(0).getRow(3).getCell(0).getCellStyle().getShrinkToFit()).isTrue();
        }
    }

    @Test
    @DisplayName("한 달 31줄은 PDF 한 쪽에 들어가고 넘치면 쪽마다 머리글을 다시 적는다")
    void pdfFitsMonthOnOnePageAndRepeatsHeader() throws Exception {
        // given
        DocumentTable month = visits(31, null);
        DocumentTable many = visits(200, null);

        // when
        byte[] monthContent = exporter.write(month, DocumentFormat.PDF);
        byte[] manyContent = exporter.write(many, DocumentFormat.PDF);

        // then
        try (PDDocument one = Loader.loadPDF(monthContent); PDDocument several = Loader.loadPDF(manyContent)) {
            assertThat(one.getNumberOfPages()).isEqualTo(1);
            assertThat(several.getNumberOfPages()).isGreaterThan(1);
            for (int page = 1; page <= several.getNumberOfPages(); page++) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                assertThat(squeeze(stripper.getText(several))).contains("처리결과", page + "/" + several.getNumberOfPages());
            }
        }
    }

    @ParameterizedTest
    @EnumSource(DocumentFormat.class)
    @DisplayName("자료가 없으면 조회된 내용이 없다고 적는다")
    void everyFormatSaysNoRows(DocumentFormat format) throws Exception {
        // given
        DocumentTable table = visits(0, null);

        // when
        String text = text(exporter.write(table, format), format);

        // then
        assertThat(squeeze(text)).contains("조회된내용이없습니다.");
    }

    @ParameterizedTest
    @EnumSource(DocumentFormat.class)
    @DisplayName("칸보다 긴 글자는 잘리지 않고 제어 문자와 줄바꿈은 빈칸이 된다")
    void everyFormatKeepsLongText(DocumentFormat format) throws Exception {
        // given
        String longName = "가나다라마바사아자차".repeat(12);
        DocumentTable table = names(List.of(longName, "앞\u0001뒤\n끝<b>&\"'"));

        // when
        String text = text(exporter.write(table, format), format);

        // then
        assertThat(squeeze(text)).contains(longName, "앞뒤끝<b>&\"'");
    }

    @ParameterizedTest
    @EnumSource(DocumentFormat.class)
    @DisplayName("한 번에 만들 수 있는 가장 많은 줄도 빠짐없이 담는다")
    void everyFormatHoldsMaximumRows(DocumentFormat format) throws Exception {
        // given
        List<List<DocumentCell>> rows = IntStream.rangeClosed(1, ListDocumentService.MAX_ROWS)
                .mapToObj(i -> List.of(DocumentCell.text("가" + i + "끝"), DocumentCell.id(500 + i % 97), DocumentCell.text("김하늘"),
                        DocumentCell.text(String.format("2026-12-%02d %02d:%02d", 1 + i % 28, 9 + i % 9, i % 60)),
                        DocumentCell.text(i % 5 == 0 ? "취소" : "완료")))
                .toList();
        DocumentTable table = new DocumentTable("월별 접수 내역", "조회 기간: 2026-12-01 ~ 2026-12-31", "[총 3,000건]",
                List.of(DocumentColumn.center("접수번호", 22), DocumentColumn.center("환자번호", 22), DocumentColumn.center("담당의", 28),
                        DocumentColumn.center("접수일시", 36), DocumentColumn.center("상태", 22)), rows, null, null);

        // when
        String text = squeeze(text(exporter.write(table, format), format));

        // then
        assertThat(IntStream.rangeClosed(1, ListDocumentService.MAX_ROWS).filter(i -> !text.contains("가" + i + "끝"))).isEmpty();
    }

    @Test
    @DisplayName("내려받기 응답은 한글 파일 이름과 형식과 길이를 적고 저장해 두지 못하게 한다")
    void sendWritesDownloadHeaders() throws Exception {
        // given
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        exporter.send(visits(1, null), DocumentFormat.HWP, "진료통계_2026-12-01_2026-12-31", response);

        // then
        assertThat(response.getContentType()).isEqualTo("application/x-hwp");
        assertThat(response.getHeader("Content-Disposition")).startsWith("attachment")
                .contains("filename*=UTF-8''%EC%A7%84%EB%A3%8C%ED%86%B5%EA%B3%84_2026-12-01_2026-12-31.hwp");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getContentLength()).isEqualTo(response.getContentAsByteArray().length).isPositive();
    }

    @Test
    @DisplayName("머리글과 칸의 수가 다르면 문서를 만들지 않는다")
    void refusesRowsOfOtherSize() {
        // given
        List<List<DocumentCell>> rows = List.of(List.of(DocumentCell.text("하나")));

        // when
        // then
        assertThatThrownBy(() -> new DocumentTable("제목", "", "", VISIT_COLUMNS, rows, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(DocumentFormat.class)
    @DisplayName("업무 보고는 세로 용지에 제목 달린 표 여러 개와 그래프를 차례대로 담는다")
    void everyFormatHoldsReportWithChart(DocumentFormat format) throws Exception {
        // given
        DocumentReport report = report(List.of(new DocumentChart.Segment("진료 완료", 24, "257de0"),
                new DocumentChart.Segment("취소", 6, "00b894")));

        // when
        byte[] content = exporter.write(report, format);

        // then
        assertThat(squeeze(text(content, format))).containsSubsequence("일별병원업무보고", "(2026년12월27일일요일)", "1.진료과별접수", "[단위:건]",
                "내과", "30", "합계", "2.의사통계", "김하늘", "08:43~18:00");
        switch (format) {
            case PDF -> {
                try (PDDocument document = Loader.loadPDF(content)) {
                    assertThat(document.getNumberOfPages()).isEqualTo(1);
                    assertThat(document.getPage(0).getMediaBox().getHeight()).isGreaterThan(document.getPage(0).getMediaBox().getWidth());
                }
                assertThat(squeeze(text(content, format))).contains("진료과별결과", "결과비율", "24(80.0%)", "6(20.0%)");
            }
            case XLSX -> {
                try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(content))) {
                    assertThat(workbook.getAllPictures()).hasSize(1);
                    assertThat(workbook.getSheetAt(0).getPrintSetup().getLandscape()).isFalse();
                    assertThat(workbook.getSheetAt(0).getRepeatingRows()).isNull();
                }
            }
            case DOCX -> {
                try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(content))) {
                    assertThat(document.getAllPictures()).hasSize(1);
                }
            }
            case HWP -> {
                HWPFile file = HWPReader.fromInputStream(new ByteArrayInputStream(content));
                assertThat(file.getBinData().getEmbeddedBinaryDataList()).singleElement()
                        .satisfies(data -> assertThat(ImageIO.read(new ByteArrayInputStream(data.getData())).getWidth()).isGreaterThan(1000));
                assertThat(file.getDocInfo().getBorderFillList()).filteredOn(fill -> fill.getFillInfo().getType().hasImageFill())
                        .singleElement().satisfies(fill -> assertThat(fill.getFillInfo().getImageFill().getPictureInfo().getBinItemID()).isEqualTo(1));
            }
        }
    }

    @Test
    @DisplayName("엑셀 그래프는 표의 마지막 칸 안에서 끝나고 그린 비율을 지키며 그래프만 남은 쪽에 머리글을 다시 찍지 않는다")
    void excelChartStaysInsideTable() throws Exception {
        // given
        List<DocumentChart.Segment> segments = List.of(new DocumentChart.Segment("진료 완료", 24, "257de0"));
        DocumentReport report = new DocumentReport("월별 진료 통계", null, false, false, List.of(visits(31, null),
                new DocumentChart("진료 결과", List.of(new DocumentChart.Bar("내과", segments)), "결과 비율", segments)));

        // when
        byte[] content = exporter.write(report, DocumentFormat.XLSX);

        // then
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            XSSFClientAnchor anchor = ((XSSFPicture) sheet.getDrawingPatriarch().getShapes().getFirst()).getClientAnchor();
            double width = IntStream.range(0, 5).mapToDouble(i -> sheet.getColumnWidth(i) / 256.0 * 6).sum();
            double height = sheet.getRow(anchor.getRow1()).getHeightInPoints() / 0.75;
            assertThat(workbook.getFontAt(0).getScheme()).isEqualTo(FontScheme.NONE);
            assertThat(workbook.getFontAt(0).getFontName()).isEqualTo("굴림체");
            assertThat(sheet.getRow(4).getCell(0).getCellStyle().getFont().getFontName()).isEqualTo("굴림");
            assertThat(workbook.getFontAt(0).getFontHeightInPoints()).isEqualTo((short) 9);
            assertThat(anchor.getCol1()).isZero();
            assertThat(anchor.getCol2()).isEqualTo((short) 4);
            assertThat(anchor.getRow2()).isEqualTo(anchor.getRow1());
            assertThat(width / height).isCloseTo(267 / 62.0, within(0.02));
            assertThat(sheet.getRepeatingRows()).isNull();
        }
    }

    @ParameterizedTest
    @EnumSource(DocumentFormat.class)
    @DisplayName("한 달 31줄에 그래프가 붙은 통계는 글자를 줄이지 않고 세로 A4 한 장에 담는다")
    void monthWithChartFitsOnePage(DocumentFormat format) throws Exception {
        // given
        List<DocumentChart.Segment> segments = List.of(new DocumentChart.Segment("진료 완료", 24, "257de0"));
        DocumentReport report = new DocumentReport("월별 진료 통계", null, false, true, List.of(visits(31, null),
                new DocumentChart("진료 결과", List.of(new DocumentChart.Bar("내과", segments)), "결과 비율", segments)));

        // when
        byte[] content = exporter.write(report, format);

        // then
        assertThat(report.portrait()).isTrue();
        assertThat(report.scale()).isEqualTo(1);
        assertThat(squeeze(text(content, format))).contains("12월1일", "12월31일", "합계");
        switch (format) {
            case PDF -> {
                try (PDDocument document = Loader.loadPDF(content)) {
                    assertThat(document.getNumberOfPages()).isEqualTo(1);
                    assertThat(document.getPage(0).getMediaBox().getHeight()).isGreaterThan(document.getPage(0).getMediaBox().getWidth());
                }
            }
            case XLSX -> {
                try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(content))) {
                    assertThat(workbook.getSheetAt(0).getPrintSetup().getLandscape()).isFalse();
                    assertThat(workbook.getSheetAt(0).getPrintSetup().getFitWidth()).isEqualTo((short) 1);
                    assertThat(workbook.getSheetAt(0).getPrintSetup().getFitHeight()).isEqualTo((short) 1);
                }
            }
            case DOCX -> {
                try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(content))) {
                    assertThat(document.getDocument().getBody().getSectPr().getPgSz().getOrient()).hasToString("portrait");
                    assertThat(document.getTables().getFirst().getTopBorderSize()).isEqualTo(4);
                    assertThat(document.getTables().getFirst().getInsideHBorderSize()).isEqualTo(4);
                }
            }
            case HWP -> {
                HWPFile file = HWPReader.fromInputStream(new ByteArrayInputStream(content));
                ControlSectionDefine section = (ControlSectionDefine) file.getBodyText().getSectionList().getFirst().getParagraph(0).getControlList().getFirst();
                assertThat(section.getPageDef().getProperty().getPaperDirection()).isEqualTo(PaperDirection.Portrait);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"20,1,1,false", "50,1,1,true", "80,1,0.68,true", "200,3,0.66,true"})
    @DisplayName("줄이 많은 통계는 세로로 돌리고 글자를 6pt 까지 줄여 한 장에 담으며 그래도 넘칠 때만 다음 장으로 넘긴다")
    void shrinksToOnePageUntilSixPoints(int people, int pages, double atLeast, boolean portrait) throws Exception {
        // given
        List<String> names = IntStream.rangeClosed(1, people).mapToObj(i -> "가" + i + "끝").toList();
        DocumentReport report = DocumentReport.onePage(names(names));

        // when
        byte[] pdf = exporter.write(report, DocumentFormat.PDF);
        byte[] excel = exporter.write(report, DocumentFormat.XLSX);

        // then
        assertThat(report.portrait()).isEqualTo(portrait);
        assertThat(report.scale()).isBetween(atLeast, 1.0);
        assertThat(report.scale() * 9).isGreaterThanOrEqualTo(6);
        assertThat(squeeze(text(pdf, DocumentFormat.PDF))).contains(names);
        try (PDDocument document = Loader.loadPDF(pdf); Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(excel))) {
            assertThat(document.getNumberOfPages()).isEqualTo(pages);
            assertThat(middleOfFooter(document)).isEqualTo("1/" + pages);
            assertThat(workbook.getSheetAt(0).getPrintSetup().getFitHeight()).isEqualTo((short) (pages == 1 ? 1 : 0));
        }
    }

    @Test
    @DisplayName("세로 용지에 진료과가 열 개여도 머리글은 두 줄을 넘지 않고 막대 이름은 잘리지 않는다")
    void narrowColumnsKeepNames() throws Exception {
        // given
        List<String> names = List.of("내과", "정형외과", "소아청소년과", "이비인후과", "피부과", "신경외과", "마취통증의학과", "안과", "비뇨의학과", "기타");
        List<DocumentColumn> columns = new ArrayList<>(List.of(DocumentColumn.center("일  자", 24)));
        names.forEach(name -> columns.add(DocumentColumn.center(name, 20)));
        columns.add(DocumentColumn.center("계", 20));
        List<DocumentCell> row = columns.stream().map(column -> DocumentCell.number(7)).toList();
        DocumentTable table = new DocumentTable("월별 진료과별 접수 통계", "", "[단위: 건]", columns, Collections.nCopies(31, row), row, null);
        List<DocumentChart.Segment> shares = names.stream().map(name -> new DocumentChart.Segment(name, 217, "257de0")).toList();
        DocumentReport report = new DocumentReport(table.title(), null, false, true, List.of(table, new DocumentChart("건수",
                shares.stream().map(share -> new DocumentChart.Bar(share.name(), List.of(share))).toList(), "비율", shares.subList(0, 6))));

        // when
        String text = squeeze(text(exporter.write(report, DocumentFormat.PDF), DocumentFormat.PDF));

        // then
        assertThat(report.portrait()).isTrue();
        assertThat(table.headSize(report.fullWidth())).isEqualTo(9);
        assertThat(table.headLines(report.fullWidth())).isEqualTo(2);
        assertThat(text.chars().filter(letter -> letter == '취').count()).isEqualTo(2);
        assertThat(text.chars().filter(letter -> letter == '학').count()).isEqualTo(4);
        assertThat(text.chars().filter(letter -> letter == '과').count()).isEqualTo(25);
        assertThat(text).doesNotContain("..");
    }

    @Test
    @DisplayName("목록 문서는 줄이 많아도 글자를 줄이지 않고 가로 용지 여러 장에 나눈다")
    void listsKeepSize() throws Exception {
        // given
        DocumentReport report = DocumentReport.of(names(IntStream.rangeClosed(1, 80).mapToObj(i -> "가" + i + "끝").toList()));

        // when
        byte[] content = exporter.write(report, DocumentFormat.PDF);

        // then
        assertThat(report.portrait()).isFalse();
        assertThat(report.scale()).isEqualTo(1);
        try (PDDocument document = Loader.loadPDF(content)) {
            assertThat(document.getNumberOfPages()).isGreaterThan(1);
        }
    }

    @Test
    @DisplayName("건수가 네 자리여도 세로 용지의 비율 그래프는 이름을 줄이지 않는다")
    void shareLegendKeepsNames() throws Exception {
        // given
        DocumentReport report = report(List.of(new DocumentChart.Segment("진료 완료", 11827, "257de0"),
                new DocumentChart.Segment("미완료", 2252, "f47230"), new DocumentChart.Segment("취소", 137, "00b894")));

        // when
        String text = squeeze(text(exporter.write(report, DocumentFormat.PDF), DocumentFormat.PDF));

        // then
        assertThat(text).contains("진료완료11,827(83.2%)", "미완료2,252(15.8%)", "취소137(1.0%)").doesNotContain("...");
    }

    @Test
    @DisplayName("그래프에 넣을 값이 모두 없으면 자료가 없다고 적는다")
    void chartSaysNoData() throws Exception {
        // given
        DocumentReport report = report(List.of(new DocumentChart.Segment("진료 완료", 0, "257de0")));

        // when
        String text = squeeze(text(exporter.write(report, DocumentFormat.PDF), DocumentFormat.PDF));

        // then
        assertThat(text).containsSubsequence("자료가없습니다.", "자료가없습니다.");
    }

    @ParameterizedTest
    @CsvSource({"1,1", "5,1", "6,2", "25,5", "26,10", "78,20", "100,20", "101,50", "1234,500"})
    @DisplayName("그래프 눈금은 1과 2와 5로 떨어지는 값으로 다섯 칸을 넘지 않는다")
    void chartStepsAreRound(long max, long step) {
        // given
        // when
        long found = ChartPainter.step(max);

        // then
        assertThat(found).isEqualTo(step);
    }

    @Test
    @DisplayName("칸의 수가 다른 표는 한 문서에 함께 넣지 않는다")
    void refusesTablesOfOtherSize() {
        // given
        List<DocumentPart> parts = List.of(visits(1, null), names(List.of("김하늘")));

        // when
        // then
        assertThatThrownBy(() -> new DocumentReport("제목", null, false, false, parts)).isInstanceOf(IllegalArgumentException.class);
    }

    private static DocumentReport report(List<DocumentChart.Segment> segments) {
        List<DocumentColumn> departments = List.of(DocumentColumn.center("진료과", 40), DocumentColumn.center("접  수", 30),
                DocumentColumn.center("진료 완료", 30));
        List<DocumentColumn> doctors = List.of(DocumentColumn.center("성  명", 40), DocumentColumn.center("근무 시간", 30),
                DocumentColumn.center("진료 건수", 30));
        return new DocumentReport("일별 병원 업무 보고", "( 2026년 12월 27일 일요일 )", true, true, List.of(
                new DocumentTable("1. 진료과별 접수", null, "[단위: 건]", departments,
                        List.of(List.of(DocumentCell.text("내과"), DocumentCell.number(30), DocumentCell.number(24))),
                        List.of(DocumentCell.TOTAL_LABEL, DocumentCell.number(30), DocumentCell.number(24)), null),
                new DocumentChart("진료과별 결과", List.of(new DocumentChart.Bar("내과", segments)), "결과 비율", segments),
                new DocumentTable("2. 의사 통계", null, "", doctors,
                        List.of(List.of(DocumentCell.text("김하늘"), DocumentCell.text("08:43 ~ 18:00"), DocumentCell.number(24))), null, null)));
    }

    private static DocumentTable visits(int days, String note) {
        List<List<DocumentCell>> rows = new ArrayList<>();
        for (int day = 1; day <= days; day++) {
            rows.add(row(DocumentCell.text("12월 " + day + "일"), 1200L + day));
        }
        long sum = IntStream.rangeClosed(1, days).mapToLong(day -> 1200L + day).sum();
        return new DocumentTable("월별 진료 통계", "조회 기간: 2026-12-01 ~ 2026-12-31      진료과: 전체", "[단위: 건]", VISIT_COLUMNS, rows,
                row(DocumentCell.TOTAL_LABEL, sum), note);
    }

    private static List<DocumentCell> row(DocumentCell label, long received) {
        return List.of(label, DocumentCell.number(received), DocumentCell.number(received - 7), DocumentCell.number(7),
                DocumentCell.percent(75.5));
    }

    private static DocumentTable names(List<String> names) {
        return new DocumentTable("일별 접수 내역", "조회 기간: 2026-12-27 ~ 2026-12-27", "[총 " + names.size() + "건]",
                List.of(DocumentColumn.left("환자명", 30), DocumentColumn.center("상태", 22)),
                names.stream().map(name -> List.of(DocumentCell.text(name), DocumentCell.text("완료"))).toList(), null, null);
    }

    private static String middleOfFooter(PDDocument document) throws Exception {
        double width = document.getPage(0).getMediaBox().getWidth();
        double height = document.getPage(0).getMediaBox().getHeight();
        PDFTextStripperByArea stripper = new PDFTextStripperByArea();
        stripper.addRegion("footer", new Rectangle2D.Double(width * 0.45, height - 34, width * 0.1, 34));
        stripper.extractRegions(document.getPage(0));
        return squeeze(stripper.getTextForRegion("footer"));
    }

    private static String squeeze(String text) {
        return text.replaceAll("\\s+", "");
    }

    private static String text(byte[] content, DocumentFormat format) throws Exception {
        return switch (format) {
            case XLSX -> excelText(content);
            case PDF -> {
                try (PDDocument document = Loader.loadPDF(content)) {
                    yield new PDFTextStripper().getText(document);
                }
            }
            case HWP -> {
                HWPFile file = HWPReader.fromInputStream(new ByteArrayInputStream(content));
                yield TextExtractor.extract(file, TextExtractMethod.InsertControlTextBetweenParagraphText);
            }
            case DOCX -> {
                try (XWPFWordExtractor extractor = new XWPFWordExtractor(new XWPFDocument(new ByteArrayInputStream(content)))) {
                    yield extractor.getText();
                }
            }
        };
    }

    private static String excelText(byte[] content) throws Exception {
        StringBuilder text = new StringBuilder();
        DataFormatter formatter = new DataFormatter();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(content))) {
            workbook.getSheetAt(0).forEach(row -> row.forEach(cell -> text.append(formatter.formatCellValue(cell)).append('\n')));
        }
        return text.toString();
    }
}
