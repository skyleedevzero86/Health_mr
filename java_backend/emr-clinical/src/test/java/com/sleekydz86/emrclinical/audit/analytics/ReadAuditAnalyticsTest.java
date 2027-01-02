package com.sleekydz86.emrclinical.audit.analytics;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import com.sleekydz86.emrclinical.audit.analytics.controller.ReadAuditAnalyticsController;
import com.sleekydz86.emrclinical.audit.analytics.dto.ReadAuditDailyResponse;
import com.sleekydz86.emrclinical.audit.analytics.repository.ReadAuditAnalyticsRepository;
import com.sleekydz86.emrclinical.audit.analytics.service.ReadAuditAnalyticsService;
import com.sleekydz86.emrclinical.config.TreatmentClickHouseStatisticsProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.method.HandlerMethod;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class ReadAuditAnalyticsTest {

    private final ReadAuditAnalyticsRepository repository = mock(ReadAuditAnalyticsRepository.class);
    private final TreatmentClickHouseStatisticsProperties properties = new TreatmentClickHouseStatisticsProperties();
    private final ReadAuditAnalyticsService service = new ReadAuditAnalyticsService(repository, properties);
    private final ReadAuditAnalyticsController controller = new ReadAuditAnalyticsController(service);
    private final AuthInterceptor authInterceptor = new AuthInterceptor();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("날짜를 안 주면 어제까지 기본 기간으로 조회한다")
    void defaultRangeEndsYesterday() {
        // given
        LocalDate yesterday = LocalDate.now().minusDays(1);
        LocalDate expectedStart = yesterday.minusDays(properties.getDefaultRangeDays() - 1L);

        // when
        service.getDaily(null, null);

        // then
        verify(repository).findDaily(expectedStart, yesterday);
    }

    @Test
    @DisplayName("시작일이 종료일보다 늦으면 400이고 조회하지 않는다")
    void startAfterEndIs400() throws Exception {
        // given
        String start = "2026-12-14";
        String end = "2026-12-01";

        // when
        MvcResult result = mockMvc.perform(get("/api/audit/analytics/reads/daily")
                .param("startDate", start).param("endDate", end)).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("VALIDATION_ERROR 시작일은 종료일보다 늦을 수 없습니다.");
        verify(repository, never()).findDaily(any(), any());
    }

    @Test
    @DisplayName("최대 기간을 넘으면 400이다")
    void tooLongRangeIs400() {
        // given
        LocalDate end = LocalDate.of(2026, 12, 13);
        LocalDate start = end.minusDays(properties.getMaxRangeDays());

        // when
        Throwable thrown = catchThrowable(() -> service.getDaily(start, end));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
    }

    @ParameterizedTest
    @CsvSource({"0", "101", "-1"})
    @DisplayName("limit이 범위를 벗어나면 400이고 조회하지 않는다")
    void limitOutOfRangeIs400(int limit) {
        // given
        LocalDate day = LocalDate.of(2026, 12, 13);

        // when
        Throwable thrown = catchThrowable(() -> service.getTopUsers(day, day, limit));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
        verify(repository, never()).findTopUsers(any(), any(), anyInt());
    }

    @Test
    @DisplayName("일별 조회는 저장소 결과를 그대로 돌려준다")
    void dailyReturnsRepositoryRows() throws Exception {
        // given
        LocalDate day = LocalDate.of(2026, 12, 13);
        when(repository.findDaily(day, day)).thenReturn(List.of(new ReadAuditDailyResponse(day, 4, 2)));

        // when
        MvcResult result = mockMvc.perform(get("/api/audit/analytics/reads/daily")
                .param("startDate", "2026-12-13").param("endDate", "2026-12-13")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("\"readCount\":4").contains("\"userCount\":2");
    }

    @ParameterizedTest
    @CsvSource({
            "getDaily,ADMIN,true", "getTopUsers,ADMIN,true",
            "getDaily,DOCTOR,false", "getDaily,STAFF,false", "getDaily,NURSE,false",
            "getDaily,MEDICAL_RECORDS,false", "getTopUsers,DOCTOR,false", "getTopUsers,GUEST,false"
    })
    @DisplayName("관리자만 조회 기록 통계를 볼 수 있다")
    void onlyAdminCanRead(String method, String role, boolean allowed) throws Exception {
        // given
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        java.lang.reflect.Method target = Arrays.stream(ReadAuditAnalyticsController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(method)).findFirst().orElseThrow();
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        boolean result = authInterceptor.preHandle(
                new MockHttpServletRequest("GET", "/api/audit/analytics/reads/daily"), response,
                new HandlerMethod(controller, target));

        // then
        assertThat(result).isEqualTo(allowed);
        if (!allowed) {
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                    .isEqualTo("본문 없음 권한이 없습니다.");
        }
    }
}
