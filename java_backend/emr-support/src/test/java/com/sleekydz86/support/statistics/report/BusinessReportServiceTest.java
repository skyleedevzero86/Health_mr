package com.sleekydz86.support.statistics.report;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentChart;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentReport;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.visit.DoctorVisits;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsUnit;
import com.sleekydz86.emrclinical.treatment.statistics.visit.VisitCount;
import com.sleekydz86.emrclinical.treatment.statistics.visit.VisitReport;
import com.sleekydz86.emrclinical.treatment.statistics.visit.VisitStatisticsResponse;
import com.sleekydz86.emrclinical.treatment.statistics.visit.VisitStatisticsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BusinessReportServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);
    private static final StatisticsReflection REFLECTION = new StatisticsReflection(LocalDate.of(2026, 12, 27).atTime(14, 31, 20), false);

    private final VisitStatisticsService visitStatisticsService = mock(VisitStatisticsService.class);
    private final DoctorWorkRepository workRepository = mock(DoctorWorkRepository.class);
    private final AuditService auditService = mock(AuditService.class);
    private final BusinessReportService service = new BusinessReportService(visitStatisticsService, workRepository, auditService);

    @Test
    @DisplayName("의사 통계는 진료한 의사와 근무만 한 의사를 모두 담고 진료가 많은 순서로 두며 조회 기록을 남긴다")
    void joinsVisitsAndWork() {
        // given
        visits(StatisticsUnit.DAILY, List.of(count("내과", 6, 3, 2, 1)), 2, List.of(
                new DoctorVisits(1L, "이바다", 4, 1, 330, 12L), new DoctorVisits(2L, "김하늘", 2, 2, 5430, null)));
        when(workRepository.find(any())).thenReturn(List.of(
                new DoctorWork(2L, "김하늘", 1, DAY.atTime(8, 43), DAY.atTime(18, 5)),
                new DoctorWork(3L, "박나무", 1, DAY.atTime(9, 0), null)));

        // when
        BusinessReportResponse report = service.reportWithDoctors(7L, StatisticsUnit.DAILY, DAY, DAY);

        // then
        assertThat(report.doctors()).containsExactly(
                new BusinessReportResponse.Doctor("김하늘", "08:43 ~ 18:05", 2, 91, null),
                new BusinessReportResponse.Doctor("이바다", null, 1, 6, 12L),
                new BusinessReportResponse.Doctor("박나무", "09:00 ~", 0, 0, null));
        assertThat(report.departments()).hasSize(1);
        assertThat(report.outsideHours()).isEqualTo(2);
        assertThat(report.reflection()).isEqualTo(REFLECTION);
        verify(auditService).logRead(7L, "BusinessReport", "doctors:DAILY:2026-12-01~2026-12-01", null);
    }

    @Test
    @DisplayName("의사 통계를 뺀 업무 보고는 근무 기록을 읽지 않고 의사 줄을 비워 준다")
    void leavesOutDoctors() {
        // given
        visits(StatisticsUnit.DAILY, List.of(count("내과", 6, 3, 2, 1)), 0, List.of());

        // when
        BusinessReportResponse report = service.report(StatisticsUnit.DAILY, DAY, DAY);
        DocumentReport document = service.document(7L, StatisticsUnit.DAILY, DAY, DAY, false, DocumentFormat.PDF);

        // then
        assertThat(report.doctors()).isNull();
        assertThat(document.parts()).hasSize(2);
        verifyNoInteractions(workRepository);
        verify(auditService).logRead(7L, "BusinessReport", "export:pdf:DAILY:2026-12-01~2026-12-01", null);
    }

    @Test
    @DisplayName("일별 문서는 세로 용지에 요일과 진료과별 표와 그래프와 의사 통계를 차례로 담는다")
    void makesDailyDocument() {
        // given
        visits(StatisticsUnit.DAILY, List.of(count("내과", 6, 3, 2, 1)), 2, List.of(new DoctorVisits(2L, "김하늘", 2, 2, 5430, 15L)));
        when(workRepository.find(any())).thenReturn(List.of(new DoctorWork(2L, "김하늘", 1, DAY.atTime(8, 43), DAY.atTime(18, 5))));

        // when
        DocumentReport report = service.document(7L, StatisticsUnit.DAILY, DAY, DAY, true, DocumentFormat.DOCX);

        // then
        DocumentTable departments = (DocumentTable) report.parts().get(0);
        DocumentTable doctors = (DocumentTable) report.parts().get(2);
        assertThat(report.title()).isEqualTo("일별 병원 업무 보고");
        assertThat(report.condition()).isEqualTo("( 2026년 12월 01일 화요일 )");
        assertThat(report.portrait()).isTrue();
        assertThat(departments.unit()).isEqualTo("2026-12-27 14:31까지 반영      [단위: 건]");
        assertThat(departments.rows().get(0)).extracting(DocumentCell::text).containsExactly("내과", "6", "3", "2", "1", "50.0%");
        assertThat(departments.note()).isEqualTo("09:00 ~ 18:00 밖의 접수 2건은 넣지 않았습니다.");
        assertThat(report.parts().get(1)).isInstanceOf(DocumentChart.class);
        assertThat(doctors.columns()).extracting(DocumentColumn::title)
                .containsExactly("성  명", "근무 시간", "진료 건수", "진료 시간", "평균 대기", "비  고");
        assertThat(doctors.rows().get(0)).extracting(DocumentCell::text)
                .containsExactly("김하늘", "08:43 ~ 18:05", "2", "1시간 31분", "15분", "");
        verify(auditService).logRead(7L, "BusinessReport", "export:docx:doctors:DAILY:2026-12-01~2026-12-01", null);
    }

    @Test
    @DisplayName("여러 날 문서는 근무한 날의 수를 적고 진료과가 여덟 곳을 넘으면 그래프는 일곱 곳과 기타로 줄인다")
    void makesPeriodDocument() {
        // given
        LocalDate end = DAY.plusDays(6);
        when(visitStatisticsService.report(StatisticsUnit.PERIOD, DAY, end)).thenReturn(new VisitReport(response(StatisticsUnit.PERIOD,
                DAY, end, IntStream.rangeClosed(1, 10).mapToObj(i -> count("진료과" + i, 20 - i, 10, 10 - i, 0)).toList(), 0), List.of()));
        when(workRepository.find(any())).thenReturn(List.of(new DoctorWork(2L, "김하늘", 5, DAY.atTime(8, 43), null)));

        // when
        DocumentReport report = service.document(7L, StatisticsUnit.PERIOD, DAY, end, true, DocumentFormat.HWP);

        // then
        DocumentChart chart = (DocumentChart) report.parts().get(1);
        DocumentTable doctors = (DocumentTable) report.parts().get(2);
        assertThat(report.condition()).isEqualTo("( 2026년 12월 01일 ~ 2026년 12월 07일 )");
        assertThat(chart.bars()).extracting(DocumentChart.Bar::label)
                .containsExactly("진료과1", "진료과2", "진료과3", "진료과4", "진료과5", "진료과6", "진료과7", "기타");
        assertThat(chart.bars().getLast().segments().getFirst().value()).isEqualTo(30);
        assertThat(doctors.columns()).extracting(DocumentColumn::title).contains("근무 일수");
        assertThat(doctors.rows().get(0)).extracting(DocumentCell::text).containsExactly("김하늘", "5일", "0", "0분", "-", "");
    }

    @Test
    @DisplayName("조회 기록이 실패하면 의사 통계도 문서도 주지 않는다")
    void needsAudit() {
        // given
        visits(StatisticsUnit.DAILY, List.of(), 0, List.of());
        when(workRepository.find(any())).thenReturn(List.of());
        doThrow(new IllegalStateException("기록 실패")).when(auditService).logRead(anyLong(), anyString(), anyString(), any());

        // when
        // then
        assertThatThrownBy(() -> service.reportWithDoctors(7L, StatisticsUnit.DAILY, DAY, DAY)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.document(7L, StatisticsUnit.DAILY, DAY, DAY, false, DocumentFormat.PDF))
                .isInstanceOf(IllegalStateException.class);
    }

    private void visits(StatisticsUnit unit, List<VisitCount> departments, long outsideHours, List<DoctorVisits> doctors) {
        VisitStatisticsResponse response = response(unit, DAY, DAY, departments, outsideHours);
        when(visitStatisticsService.statistics(eq(unit), eq(DAY), eq(DAY), isNull())).thenReturn(response);
        when(visitStatisticsService.report(unit, DAY, DAY)).thenReturn(new VisitReport(response, doctors));
    }

    private static VisitStatisticsResponse response(StatisticsUnit unit, LocalDate start, LocalDate end, List<VisitCount> departments,
                                                    long outsideHours) {
        VisitCount total = count("합계", departments.stream().mapToLong(VisitCount::received).sum(),
                departments.stream().mapToLong(VisitCount::completed).sum(), departments.stream().mapToLong(VisitCount::unfinished).sum(),
                departments.stream().mapToLong(VisitCount::cancelled).sum());
        return new VisitStatisticsResponse(unit, start, end, null, List.of(), total, List.of(), departments, outsideHours,
                REFLECTION);
    }

    private static VisitCount count(String label, long received, long completed, long unfinished, long cancelled) {
        return new VisitCount(label, null, received, completed, unfinished, cancelled,
                received == 0 ? null : completed * 100.0 / received, null, null);
    }
}
