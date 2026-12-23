package com.sleekydz86.app;

import com.sleekydz86.finance.medicalfee.dto.NonPaymentItemHospSummaryResponse;
import com.sleekydz86.finance.medicalfee.dto.NonPaymentItemHospDetailResponse;
import com.sleekydz86.finance.medicalfee.dto.NonPaymentItemCodeResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.stream.Collectors;
import com.sleekydz86.core.config.RedisConfig;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.dto.InpatientStatisticsResponse;
import com.sleekydz86.emrclinical.treatment.statistics.department.dto.TreatmentDepartmentStatisticsResponse;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeResponse;
import com.sleekydz86.finance.medicalfee.dto.NonPaymentItemStatisticsByRegionResponse;
import com.sleekydz86.finance.medicalfee.dto.NonPaymentItemStatisticsByTypeResponse;
import com.sleekydz86.finance.medicalfee.dto.ProcedureCodeStatisticsResponse;
import com.sleekydz86.finance.qualification.dto.AllQualificationsResponse;
import com.sleekydz86.support.healthcheckup.dto.HealthCheckupInstitutionPage;
import com.sleekydz86.support.healthcheckup.dto.HealthCheckupInstitutionResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class RedisCacheRoundTripTest {

    static Stream<Object> cachedValues() {
        return Stream.of(
                InpatientStatisticsResponse.builder().year("2026").internalStatistics(Map.of("treatmentCount", 3L))
                        .publicStatistics(List.of(InpatientStatisticsResponse.PublicStatistics.builder().visitDays(4L).build())).build(),
                TreatmentDepartmentStatisticsResponse.builder().year("2026").internalStatistics(Map.of("treatmentCount", 3L))
                        .publicStatistics(List.of(TreatmentDepartmentStatisticsResponse.PublicStatistics.builder().patientCount(4L).build())).build(),
                ProcedureCodeStatisticsResponse.builder().procedureCode("AA100").yearStatistics(List.of(
                        ProcedureCodeStatisticsResponse.YearStatistics.builder().year("2026").byInstitution(Map.of("의원",
                                ProcedureCodeStatisticsResponse.InstitutionStatistics.builder().patientCount(2L).build())).build())).build(),
                NonPaymentItemStatisticsByTypeResponse.builder().npayCd("N1").stdDate(LocalDate.of(2026, 12, 1))
                        .all(NonPaymentItemStatisticsByTypeResponse.PriceStatistics.builder().minPrice(100L).build()).build(),
                NonPaymentItemStatisticsByRegionResponse.builder().npayCd("N1").stdDate(LocalDate.of(2026, 12, 1))
                        .regionStatistics(Map.of("서울", NonPaymentItemStatisticsByRegionResponse.PriceStatistics.builder().maxPrice(200L).build())).build(),
                new HealthCheckupInstitutionPage(new ArrayList<>(List.of(HealthCheckupInstitutionResponse.builder().institutionId(1L).latitude(37.5).build())), 11L),
                Stream.of(new MedicalFeeResponse()).collect(Collectors.toList()),
                new HashMap<>(Map.of("items", new ArrayList<>(List.of(NonPaymentItemCodeResponse.builder().npayCd("N1")
                        .adtFrDd(LocalDate.of(2026, 1, 1)).build())), "totalCount", 1)),
                new HashMap<>(Map.of("items", new ArrayList<>(List.of(NonPaymentItemHospDetailResponse.builder().curAmt(100L).build(),
                        NonPaymentItemHospSummaryResponse.builder().npayCd("N1").build())))),
                new AllQualificationsResponse());
    }

    @ParameterizedTest
    @MethodSource("cachedValues")
    @DisplayName("캐시에 저장하는 값은 실제 직렬화 설정으로 다시 읽을 수 있다")
    void cachedValueIsReadable(Object value) {
        // given
        @SuppressWarnings("unchecked")
        RedisSerializer<Object> serializer = (RedisSerializer<Object>) new RedisConfig()
                .redisTemplate(mock(RedisConnectionFactory.class)).getValueSerializer();

        // when
        Object restored = serializer.deserialize(serializer.serialize(value));

        // then
        assertThat(restored).usingRecursiveComparison().isEqualTo(value);
    }
}
