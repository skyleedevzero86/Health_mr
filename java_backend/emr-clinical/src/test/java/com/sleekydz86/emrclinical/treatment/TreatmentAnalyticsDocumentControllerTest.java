package com.sleekydz86.emrclinical.treatment;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.emrclinical.treatment.controller.TreatmentAnalyticsStatisticsController;
import com.sleekydz86.emrclinical.treatment.statistics.analytics.document.TreatmentAnalyticsDocumentController;
import com.sleekydz86.emrclinical.treatment.statistics.analytics.service.TreatmentAnalyticsStatisticsService;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.dto.ClickHouseDailyTreatmentStatisticsResponse;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.dto.ClickHouseTreatmentDepartmentStatisticsResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TreatmentAnalyticsDocumentControllerTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 1);
    private static final LocalDate END = LocalDate.of(2026, 12, 31);

    private final TreatmentAnalyticsStatisticsService statistics = mock();
    private final AuditService audits = mock();
    private final TreatmentAnalyticsDocumentController controller =
            new TreatmentAnalyticsDocumentController(statistics, new DocumentExporter(), audits);

    @BeforeEach
    void prepare() {
        StatisticsReflection reflection = mock();
        when(reflection.text()).thenReturn("2026-12-31 14:30까지 반영");
        when(statistics.reflection()).thenReturn(reflection);
        when(statistics.resolveStartDate(START, END)).thenReturn(START);
        when(statistics.resolveEndDate(START, END)).thenReturn(END);
        when(statistics.getAuditActionType()).thenReturn("READ");
        when(statistics.getSourceDatabase()).thenReturn("CLICKHOUSE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"xlsx", "pdf", "hwp", "docx"})
    @DisplayName("일별과 진료과별 통계를 네 형식으로 주고 받은 파일 이름과 줄 수를 기록한다")
    void givesEveryFormat(String format) throws Exception {
        // given
        when(statistics.getDailyStatistics(START, END)).thenReturn(START.datesUntil(END.plusDays(1))
                .map(day -> ClickHouseDailyTreatmentStatisticsResponse.builder().metricDate(day).visitPatientCount(5L)
                        .uniquePatientCount(4L).treatmentCount(6L).totalMedicalFee(1_000L).build()).toList());
        when(statistics.getDepartmentStatistics(START, END)).thenReturn(List.of(ClickHouseTreatmentDepartmentStatisticsResponse.builder()
                .departmentName("내과").visitPatientCount(5L).uniquePatientCount(4L).treatmentCount(6L).build()));
        MockHttpServletResponse daily = new MockHttpServletResponse();
        MockHttpServletResponse departments = new MockHttpServletResponse();

        // when
        controller.daily(7L, format, START, END, daily);
        controller.departments(7L, format, START, END, departments);

        // then
        assertThat(daily.getContentAsByteArray()).isNotEmpty();
        assertThat(departments.getContentAsByteArray()).isNotEmpty();
        verify(audits).logAudit(eq(7L), eq("READ"), eq("CLICKHOUSE"), eq("TREATMENT_DAILY_EXPORT"), any(),
                eq(Map.of("fileName", "일별진료통계_2026-12-01_2026-12-31." + format, "rowCount", 31)), any(), any());
        verify(audits).logAudit(eq(7L), eq("READ"), eq("CLICKHOUSE"), eq("TREATMENT_DEPARTMENT_EXPORT"), any(),
                eq(Map.of("fileName", "진료과별진료통계_2026-12-01_2026-12-31." + format, "rowCount", 1)), any(), any());
    }

    @Test
    @DisplayName("문서저장은 기존 엑셀 내려받기와 같은 역할에게만 준다")
    void keepsRolesOfExcel() {
        // given
        List<String> excel = roles(TreatmentAnalyticsStatisticsController.class, "exportDailyStatistics");

        // when
        List<List<String>> documents = List.of(roles(TreatmentAnalyticsDocumentController.class, "daily"),
                roles(TreatmentAnalyticsDocumentController.class, "departments"));

        // then
        assertThat(excel).containsExactlyInAnyOrder("STAFF", "DOCTOR", "ADMIN");
        assertThat(documents).allSatisfy(roles -> assertThat(roles).containsExactlyInAnyOrderElementsOf(excel));
    }

    private static List<String> roles(Class<?> controller, String method) {
        return Arrays.stream(controller.getDeclaredMethods()).filter(one -> one.getName().equals(method))
                .map(one -> List.of(one.getAnnotation(AuthRole.class).value())).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("모르는 형식은 통계를 읽기 전에 거절하고 기록도 남기지 않는다")
    void refusesUnknownFormat() {
        // given
        String format = "txt";

        // when
        assertThatThrownBy(() -> controller.daily(7L, format, START, END, new MockHttpServletResponse())).isInstanceOf(ValidationException.class);

        // then
        verifyNoInteractions(statistics, audits);
    }
}
