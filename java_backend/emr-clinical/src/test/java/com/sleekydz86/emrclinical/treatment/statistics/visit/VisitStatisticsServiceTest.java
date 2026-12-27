package com.sleekydz86.emrclinical.treatment.statistics.visit;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class VisitStatisticsServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);

    private static final StatisticsReflection REFLECTION = new StatisticsReflection(LocalDate.of(2026, 12, 27).atTime(14, 31, 20), false);

    private final VisitStatisticsRepository repository = mock(VisitStatisticsRepository.class);
    private final StatisticsDatabase database = mock(StatisticsDatabase.class);
    private final AuditService auditService = mock(AuditService.class);
    private final VisitStatisticsService service = new VisitStatisticsService(repository, database, auditService);

    @BeforeEach
    void reflected() {
        when(database.reflection()).thenReturn(REFLECTION);
    }

    @Test
    @DisplayName("접수는 진료 완료와 미완료와 취소의 합이고 완료율과 평균 시간은 서버가 셈하며 09시부터 18시 밖은 따로 센다")
    void countsDayByHour() {
        // given
        when(repository.tallies(any())).thenReturn(List.of(
                new VisitTally(9, "내과", 1L, "김하늘", 4, 2, 1, 1800, 3, 1200, 2),
                new VisitTally(9, "외과", 2L, "이바다", 2, 2, 0, 600, 2, 900, 2),
                new VisitTally(17, "내과", 1L, "김하늘", 2, 0, 0, 0, 0, 0, 0),
                new VisitTally(8, "내과", 1L, "김하늘", 1, 1, 0, 60, 1, 60, 1),
                new VisitTally(18, "외과", 2L, "이바다", 3, 0, 3, 0, 0, 0, 0)));

        // when
        VisitStatisticsResponse response = service.statistics(StatisticsUnit.DAILY, DAY, DAY, " ");

        // then
        assertThat(response.periods()).hasSize(9);
        assertThat(response.periods().get(0)).isEqualTo(new VisitCount("09:00 ~ 10:00", null, 6, 4, 1, 1, 66.7, 8L, 9L));
        assertThat(response.periods().get(1)).isEqualTo(new VisitCount("10:00 ~ 11:00", null, 0, 0, 0, 0, null, null, null));
        assertThat(response.total()).isEqualTo(new VisitCount("합계", null, 8, 4, 3, 1, 50.0, 8L, 9L));
        assertThat(response.departments()).extracting(VisitCount::label).containsExactly("내과", "외과");
        assertThat(response.departments()).extracting(VisitCount::received).containsExactly(6L, 2L);
        assertThat(response.outsideHours()).isEqualTo(4);
        assertThat(response.department()).isNull();
        assertThat(response.reflection()).isEqualTo(REFLECTION);
        verifyNoInteractions(auditService);
    }

    @Test
    @DisplayName("진료과를 고르면 그 진료과만 세되 고를 수 있는 진료과 이름은 모두 준다")
    void countsChosenDepartmentOnly() {
        // given
        when(repository.tallies(any())).thenReturn(List.of(
                new VisitTally(0, "외과", 2L, "이바다", 5, 5, 0, 0, 0, 0, 0),
                new VisitTally(0, "내과", 1L, "김하늘", 3, 1, 1, 0, 0, 0, 0)));

        // when
        VisitStatisticsResponse response = service.statistics(StatisticsUnit.MONTHLY, DAY.minusMonths(1), DAY.minusDays(1), "내과");

        // then
        assertThat(response.total().received()).isEqualTo(3);
        assertThat(response.departments()).extracting(VisitCount::label).containsExactly("내과");
        assertThat(response.departmentNames()).containsExactly("내과", "외과");
        assertThat(response.outsideHours()).isZero();
    }

    @Test
    @DisplayName("이름이 같은 의사도 번호가 다르면 따로 세고 담당의가 없는 접수도 한 줄로 세며 조회 기록을 남긴다")
    void countsDoctorsByNumber() {
        // given
        when(repository.tallies(any())).thenReturn(List.of(
                new VisitTally(0, "내과", 1L, "김하늘", 3, 3, 0, 0, 0, 0, 0),
                new VisitTally(1, "내과", 1L, "김하늘", 2, 1, 0, 0, 0, 0, 0),
                new VisitTally(0, "내과", 9L, "김하늘", 4, 0, 4, 0, 0, 0, 0),
                new VisitTally(0, "내과", null, "담당의 없음", 1, 0, 0, 0, 0, 0, 0)));

        // when
        VisitDoctorStatisticsResponse response = service.doctors(7L, StatisticsUnit.PERIOD, DAY, DAY.plusDays(6), null);

        // then
        assertThat(response.doctors()).extracting(VisitCount::received).containsExactly(5L, 4L, 1L);
        assertThat(response.doctors()).extracting(VisitCount::label).containsExactly("김하늘", "김하늘", "담당의 없음");
        assertThat(response.total().received()).isEqualTo(10);
        verify(auditService).logRead(7L, "VisitStatistics", "doctors:PERIOD:2026-12-01~2026-12-07", null);
    }

    @Test
    @DisplayName("문서는 묶은 머리글과 줄과 마지막 합계와 넣지 않은 접수 안내를 갖추고 조회 기록을 남긴다")
    void makesDocument() {
        // given
        when(repository.tallies(any())).thenReturn(List.of(
                new VisitTally(9, "내과", 1L, "김하늘", 4, 2, 1, 1800, 3, 1200, 2),
                new VisitTally(20, "내과", 1L, "김하늘", 2, 0, 0, 0, 0, 0, 0)));

        // when
        DocumentTable table = service.document(7L, StatisticsUnit.DAILY, DAY, DAY, "내과", DocumentFormat.HWP);

        // then
        assertThat(table.title()).isEqualTo("일별 진료 통계");
        assertThat(table.condition())
                .isEqualTo("조회 기간: 2026-12-01 09:00 ~ 18:00      진료과: 내과      2026-12-27 14:31까지 반영");
        assertThat(table.columns()).extracting(DocumentColumn::group).containsExactly(null, null, "처 리  결 과", "처 리  결 과",
                "처 리  결 과", null, "평 균  시 간", "평 균  시 간");
        assertThat(table.rows()).hasSize(9);
        assertThat(table.rows().get(0)).extracting(DocumentCell::text)
                .containsExactly("09:00 ~ 10:00", "4", "2", "1", "1", "50.0%", "10분", "10분");
        assertThat(table.rows().get(1)).extracting(DocumentCell::text).containsExactly("10:00 ~ 11:00", "0", "0", "0", "0", "-", "-", "-");
        assertThat(table.total()).extracting(DocumentCell::text).startsWith("합  계", "4");
        assertThat(table.note()).isEqualTo("09:00 ~ 18:00 밖의 접수 2건은 넣지 않았습니다.");
        verify(auditService).logRead(7L, "VisitStatistics", "export:hwp:DAILY:2026-12-01~2026-12-01", null);
    }

    @Test
    @DisplayName("의사별 문서는 의사와 진료과를 앞에 두고 조회 기록이 실패하면 문서도 실패한다")
    void makesDoctorDocumentOnlyWithAudit() {
        // given
        when(repository.tallies(any())).thenReturn(List.of(new VisitTally(0, "내과", 1L, "김하늘", 4, 2, 1, 0, 0, 0, 0)));

        // when
        DocumentTable table = service.doctorDocument(7L, StatisticsUnit.PERIOD, DAY, DAY, null, DocumentFormat.PDF);

        // then
        assertThat(table.rows().get(0)).extracting(DocumentCell::text).startsWith("김하늘", "내과", "4");
        assertThat(table.total()).hasSize(table.columns().size());
        verify(auditService).logRead(7L, "VisitStatistics", "export:pdf:doctors:PERIOD:2026-12-01~2026-12-01", null);
        doThrow(new IllegalStateException("기록 실패")).when(auditService).logRead(anyLong(), anyString(), anyString(), any());
        assertThatThrownBy(() -> service.doctorDocument(7L, StatisticsUnit.PERIOD, DAY, DAY, null, DocumentFormat.PDF))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("반영 시각은 자료보다 먼저 읽고 업무 보고에 쓸 합계와 의사별 건수는 한 번 읽은 같은 자료로 만든다")
    void readsReflectionFirstAndTalliesOnce() {
        // given
        when(repository.tallies(any())).thenReturn(List.of(
                new VisitTally(9, "내과", 1L, "김하늘", 4, 2, 1, 1800, 3, 1200, 2),
                new VisitTally(10, "외과", 1L, "김하늘", 1, 1, 0, 600, 1, 300, 1),
                new VisitTally(11, "외과", null, "담당의 없음", 2, 0, 0, 0, 0, 0, 0),
                new VisitTally(20, "외과", 1L, "김하늘", 1, 1, 0, 60, 1, 60, 1)));

        // when
        VisitReport report = service.report(StatisticsUnit.DAILY, DAY, DAY);

        // then
        assertThat(report.statistics().total().received()).isEqualTo(7);
        assertThat(report.statistics().outsideHours()).isEqualTo(1);
        assertThat(report.doctors()).containsExactly(new DoctorVisits(1L, "김하늘", 5, 3, 1500, 10L));
        InOrder order = inOrder(database, repository);
        order.verify(database).reflection();
        order.verify(repository).tallies(any());
        verify(repository, times(1)).tallies(any());
    }

    @Test
    @DisplayName("반영 시각을 읽지 못하면 자료를 읽지도 조회 기록을 남기지도 않고 실패한다")
    void stopsWithoutReflection() {
        // given
        when(database.reflection()).thenThrow(new IllegalStateException("읽기 실패"));

        // when
        // then
        assertThatThrownBy(() -> service.statistics(StatisticsUnit.DAILY, DAY, DAY, null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.doctors(7L, StatisticsUnit.DAILY, DAY, DAY, null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.document(7L, StatisticsUnit.DAILY, DAY, DAY, null, DocumentFormat.PDF))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(repository, auditService);
    }
}
