package com.sleekydz86.support.statistics.category;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentChart;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentReport;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CategoryStatisticsServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);

    private static final StatisticsReflection REFLECTION = new StatisticsReflection(LocalDate.of(2026, 12, 27).atTime(14, 31, 20), false);

    private final CategoryStatisticsRepository repository = mock(CategoryStatisticsRepository.class);
    private final StatisticsDatabase database = mock(StatisticsDatabase.class);
    private final AuditService auditService = mock(AuditService.class);
    private final CategoryStatisticsService service = new CategoryStatisticsService(repository, database, auditService);

    @BeforeEach
    void reflected() {
        when(database.reflection()).thenReturn(REFLECTION);
    }

    @ParameterizedTest
    @EnumSource(value = StatisticsCategory.class, names = {"TREATMENT_TYPE", "RESERVATION", "PRESCRIPTION"})
    @DisplayName("정해진 유형은 저장되는 값을 하나도 빠뜨리지 않고 이름과 색이 서로 다르다")
    void fixedTypesCoverEveryStoredValue(StatisticsCategory category) {
        // given
        Object[] stored = category.types().getFirst().code().getDeclaringClass().getEnumConstants();

        // when
        List<StatisticsCategory.Type> types = category.types();

        // then
        assertThat(types).extracting(type -> (Object) type.code()).containsExactlyInAnyOrder(stored);
        assertThat(types).extracting(StatisticsCategory.Type::name).doesNotHaveDuplicates();
        assertThat(types).extracting(StatisticsCategory.Type::color).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("상태별 통계는 정해진 순서로 없는 상태도 0 으로 보이고 일별은 09시부터 18시 밖을 따로 센다")
    void countsStatusesInFixedOrder() {
        // given
        when(repository.tallies(eq(StatisticsCategory.RESERVATION), any())).thenReturn(List.of(
                new CategoryTally(9, "COMPLETED", 5), new CategoryTally(9, "PENDING", 1), new CategoryTally(17, "PENDING", 2),
                new CategoryTally(8, "COMPLETED", 3), new CategoryTally(18, "CANCELLED", 4)));

        // when
        CategoryStatisticsResponse response = service.statistics(StatisticsCategory.RESERVATION, StatisticsUnit.DAILY, DAY, DAY);

        // then
        assertThat(response.types()).extracting(CategoryStatisticsResponse.Type::name).containsExactly("대기 중", "확인됨", "완료", "취소");
        assertThat(response.types()).extracting(CategoryStatisticsResponse.Type::total).containsExactly(3L, 0L, 5L, 0L);
        assertThat(response.rows()).hasSize(9);
        assertThat(response.rows().get(0)).isEqualTo(new CategoryStatisticsResponse.Row("09:00 ~ 10:00", List.of(1L, 0L, 5L, 0L), 6));
        assertThat(response.rows().get(8)).isEqualTo(new CategoryStatisticsResponse.Row("17:00 ~ 18:00", List.of(2L, 0L, 0L, 0L), 2));
        assertThat(response.total()).isEqualTo(8);
        assertThat(response.outsideHours()).isEqualTo(7);
        assertThat(response.reflection()).isEqualTo(REFLECTION);
        verifyNoInteractions(auditService);
    }

    @Test
    @DisplayName("이름이 열 가지를 넘으면 많은 순서로 아홉 가지만 두고 나머지는 이름이 기타인 것까지 한 칸으로 묶으며 합은 그대로다")
    void foldsManyNamesIntoOther() {
        // given
        List<CategoryTally> tallies = new ArrayList<>(List.of(new CategoryTally(0, "기타", 100)));
        for (int i = 1; i <= 11; i++) {
            tallies.add(new CategoryTally(0, "검사" + i, 20 - i));
        }
        when(repository.tallies(eq(StatisticsCategory.EXAMINATION), any())).thenReturn(tallies);

        // when
        CategoryStatisticsResponse response = service.statistics(StatisticsCategory.EXAMINATION, StatisticsUnit.PERIOD, DAY, DAY);

        // then
        assertThat(response.types()).extracting(CategoryStatisticsResponse.Type::name)
                .containsExactly("검사1", "검사2", "검사3", "검사4", "검사5", "검사6", "검사7", "검사8", "검사9", "기타");
        assertThat(response.types().getLast().total()).isEqualTo(100 + 10 + 9);
        assertThat(response.total()).isEqualTo(tallies.stream().mapToLong(CategoryTally::count).sum());
        assertThat(response.rows()).singleElement().satisfies(row -> assertThat(row.total()).isEqualTo(response.total()));
    }

    @Test
    @DisplayName("이름이 열 가지까지면 묶지 않고 이름이 기타인 것은 맨 뒤에 둔다")
    void keepsTenNames() {
        // given
        List<CategoryTally> tallies = new ArrayList<>(List.of(new CategoryTally(0, "기타", 100)));
        for (int i = 1; i <= 9; i++) {
            tallies.add(new CategoryTally(0, "검사" + i, 20 - i));
        }
        when(repository.tallies(eq(StatisticsCategory.EXAMINATION), any())).thenReturn(tallies);

        // when
        CategoryStatisticsResponse response = service.statistics(StatisticsCategory.EXAMINATION, StatisticsUnit.PERIOD, DAY, DAY);

        // then
        assertThat(response.types()).hasSize(10);
        assertThat(response.types().getLast().name()).isEqualTo("기타");
        assertThat(response.types().getLast().total()).isEqualTo(100);
    }

    @Test
    @DisplayName("문서는 기간을 줄로 유형을 칸으로 적고 그래프를 붙이며 조회 기록을 남긴다")
    void makesDocumentWithChart() {
        // given
        when(repository.tallies(eq(StatisticsCategory.PRESCRIPTION), any())).thenReturn(List.of(
                new CategoryTally(9, "DISPENSED", 3), new CategoryTally(20, "PENDING", 2)));

        // when
        DocumentReport report = service.document(7L, StatisticsCategory.PRESCRIPTION, StatisticsUnit.DAILY, DAY, DAY, DocumentFormat.HWP);

        // then
        DocumentTable table = (DocumentTable) report.parts().get(0);
        DocumentChart chart = (DocumentChart) report.parts().get(1);
        assertThat(report.title()).isEqualTo("일별 처방 상태별 통계");
        assertThat(table.condition()).isEqualTo("조회 기간: 2026-12-01 09:00 ~ 18:00      2026-12-27 14:31까지 반영");
        assertThat(table.columns()).extracting(DocumentColumn::title).containsExactly("시  간", "대기", "처방 완료", "조제 완료", "취소", "계");
        assertThat(table.rows().get(0)).extracting(DocumentCell::text).containsExactly("09:00 ~ 10:00", "0", "0", "3", "0", "3");
        assertThat(table.total()).extracting(DocumentCell::text).containsExactly("합  계", "0", "0", "3", "0", "3");
        assertThat(table.note()).isEqualTo("처방한 때를 기준으로 셉니다. 09:00 ~ 18:00 밖의 2건은 넣지 않았습니다.");
        assertThat(chart.bars()).extracting(DocumentChart.Bar::label).containsExactly("대기", "처방 완료", "조제 완료", "취소");
        verify(auditService).logRead(7L, "CategoryStatistics", "export:hwp:PRESCRIPTION:DAILY:2026-12-01~2026-12-01", null);
    }

    @Test
    @DisplayName("연도 전체 문서는 유형을 줄로 달을 칸으로 적고 원 그래프는 다섯 가지와 기타로 줄인다")
    void makesYearDocumentByMonth() {
        // given
        LocalDate first = LocalDate.of(2025, 1, 1);
        List<CategoryTally> tallies = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            tallies.add(new CategoryTally(i, "진료과" + i, 20 - i));
        }
        when(repository.tallies(eq(StatisticsCategory.DEPARTMENT), any())).thenReturn(tallies);

        // when
        DocumentReport report = service.document(7L, StatisticsCategory.DEPARTMENT, StatisticsUnit.YEARLY, first,
                LocalDate.of(2025, 12, 31), DocumentFormat.PDF);

        // then
        DocumentTable table = (DocumentTable) report.parts().get(0);
        DocumentChart chart = (DocumentChart) report.parts().get(1);
        assertThat(table.columns()).extracting(DocumentColumn::title).startsWith("구  분", "1월", "2월").endsWith("12월", "계").hasSize(14);
        assertThat(table.rows()).hasSize(8);
        assertThat(table.rows().get(1)).extracting(DocumentCell::text).startsWith("진료과2", "0", "18", "0").endsWith("0", "18");
        assertThat(table.total()).extracting(DocumentCell::text).startsWith("합  계", "19", "18", "17").endsWith("0", "124");
        assertThat(table.note()).isEqualTo("접수한 때를 기준으로 셉니다. 취소한 접수도 넣습니다.");
        assertThat(chart.bars()).hasSize(8);
        assertThat(chart.shares()).extracting(DocumentChart.Segment::name)
                .containsExactly("진료과1", "진료과2", "진료과3", "진료과4", "진료과5", "기타");
        assertThat(chart.shares().getLast().value()).isEqualTo(14 + 13 + 12);
    }

    @Test
    @DisplayName("조회 기록이 실패하면 문서도 실패하고 모르는 통계 종류는 거절한다")
    void needsAuditAndKnownCategory() {
        // given
        when(repository.tallies(any(), any())).thenReturn(List.of());
        doThrow(new IllegalStateException("기록 실패")).when(auditService).logRead(anyLong(), anyString(), anyString(), any());

        // when
        // then
        assertThatThrownBy(() -> service.document(7L, StatisticsCategory.DEPARTMENT, StatisticsUnit.PERIOD, DAY, DAY, DocumentFormat.PDF))
                .isInstanceOf(IllegalStateException.class);
        Arrays.asList(null, "", "PATIENT", "department").forEach(value ->
                assertThatThrownBy(() -> StatisticsCategory.of(value)).isInstanceOf(ValidationException.class));
    }
}
