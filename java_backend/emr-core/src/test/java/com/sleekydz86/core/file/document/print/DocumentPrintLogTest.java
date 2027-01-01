package com.sleekydz86.core.file.document.print;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.core.tenant.TenantContext;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentPrintLogTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(DocumentPrintLog.LOGGER_NAME);
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
    private final StaffNameFinder names = mock(StaffNameFinder.class);
    private final DocumentPrintLog printLog = new DocumentPrintLog(provider(names));
    private final PaperPrintController controller = new PaperPrintController(printLog);

    @SuppressWarnings("unchecked")
    private static ObjectProvider<StaffNameFinder> provider(StaffNameFinder finder) {
        ObjectProvider<StaffNameFinder> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(finder);
        return provider;
    }

    @BeforeEach
    void signInAsCashier() {
        lines.start();
        logger.addAppender(lines);
        TenantContext.setTenantId("T001");
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("7", null, "ROLE_STAFF"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.5");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(names.findName(7L)).thenReturn(Optional.of("박하준"));
    }

    @AfterEach
    void clear() {
        logger.detachAppender(lines);
        TenantContext.clear();
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    private List<String> written() {
        return lines.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private static PaperPrintRequest papers(PaperPrintRequest.Paper... papers) {
        return new PaperPrintRequest(List.of(papers));
    }

    @Test
    @DisplayName("종이로 출력하면 문서마다 누가 어디서 무엇을 출력했는지 한 줄씩 남긴다")
    void writesOneLineForEachPaper() {
        // given
        PaperPrintRequest request = papers(new PaperPrintRequest.Paper(PaperKind.RECEIPT, 16L),
                new PaperPrintRequest.Paper(PaperKind.CERTIFICATE, 3L));

        // when
        controller.record(request);

        // then
        assertThat(written()).containsExactly(
                "종이 출력 | 병원 T001 | 출력한 사람 박하준 직원번호 7 역할 STAFF | 문서 진료비 영수증 16번 | 형식 종이 | 접속 주소 10.0.0.5",
                "종이 출력 | 병원 T001 | 출력한 사람 박하준 직원번호 7 역할 STAFF | 문서 진단서 3번 | 형식 종이 | 접속 주소 10.0.0.5");
    }

    @Test
    @DisplayName("병원을 고르지 않은 로그인은 기록하지 않고 거절한다")
    void refusesWithoutInstitution() {
        // given
        TenantContext.clear();

        // when
        Throwable refused = catchThrowable(() -> controller.record(papers(new PaperPrintRequest.Paper(PaperKind.RECEIPT, 16L))));

        // then
        assertThat(refused).isInstanceOf(ForbiddenException.class);
        assertThat(written()).isEmpty();
    }

    @Test
    @DisplayName("문서 파일과 예전 엑셀을 저장해도 출력 기록이 남는다")
    void writesWhenFilesAreSaved() throws Exception {
        // given
        DocumentExporter exporter = new DocumentExporter(printLog);
        ExcelExportService excel = new ExcelExportService(printLog);

        // when
        exporter.send(new byte[] {1}, DocumentFormat.PDF, "수납 내역 2026-12-28", new MockHttpServletResponse());
        excel.exportToExcel(List.of("번호"), List.of(Map.of("번호", 1)), "payments", new MockHttpServletResponse());

        // then
        assertThat(written()).hasSize(2);
        assertThat(written().get(0)).startsWith("파일 저장").contains("문서 수납 내역 2026-12-28", "형식 pdf", "박하준");
        assertThat(written().get(1)).contains("문서 payments", "형식 xlsx");
    }

    @Test
    @DisplayName("줄을 읽다가 중간에 실패하면 파일도 파일 이름도 보내지 않고 출력 기록도 남기지 않는다")
    void sendsNothingWhenReadingFails() {
        // given
        ExcelExportService excel = new ExcelExportService(printLog);
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        Throwable failed = catchThrowable(() -> excel.exportRows(List.of("번호"), sink -> {
            sink.accept(Map.of("번호", 1));
            throw new IllegalStateException("둘째 묶음을 읽지 못함");
        }, "payments", response));

        // then
        assertThat(failed).isInstanceOf(IllegalStateException.class);
        assertThat(response.isCommitted()).isFalse();
        assertThat(response.getContentAsByteArray()).isEmpty();
        assertThat(response.getHeaderNames()).isEmpty();
        assertThat(written()).isEmpty();
    }

    @Test
    @DisplayName("이름에 줄바꿈이나 칸 나눔 글자가 있어도 기록 한 줄이 나뉘지 않는다")
    void keepsOneLine() {
        // given
        when(names.findName(7L)).thenReturn(Optional.of("박하준\r\n2026-01-01 | 거짓\u0085\u202E"));

        // when
        printLog.recordFile("목록", "pdf");

        // then
        assertThat(written().get(0)).doesNotContain("\n", "\r", "\u0085", "\u202E");
        assertThat(written().get(0).split("\\|")).hasSize(6);
    }

    @Test
    @DisplayName("직원 이름을 찾지 못해도 직원번호로 기록한다")
    void writesNumberWhenNameFails() {
        // given
        when(names.findName(7L)).thenThrow(new IllegalStateException("연결 끊김"));

        // when
        printLog.recordFile("목록", "pdf");

        // then
        assertThat(written().get(0)).contains("확인 안 됨 직원번호 7");
    }

    @Test
    @DisplayName("문서를 고르지 않았거나 번호가 없거나 20장을 넘으면 입력 오류로 본다")
    void refusesWrongRequest() {
        // given
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        PaperPrintRequest.Paper receipt = new PaperPrintRequest.Paper(PaperKind.RECEIPT, 1L);

        // when
        int none = validator.validate(new PaperPrintRequest(List.of())).size();
        int noNumber = validator.validate(papers(new PaperPrintRequest.Paper(PaperKind.RECEIPT, null))).size();
        int tooMany = validator.validate(new PaperPrintRequest(java.util.Collections.nCopies(21, receipt))).size();
        int right = validator.validate(papers(receipt)).size();

        // then
        assertThat(List.of(none, noNumber, tooMany, right)).containsExactly(1, 1, 1, 0);
    }
}
