package com.sleekydz86.core.ai.ops;

import com.sleekydz86.core.ai.AiBlockReason;
import com.sleekydz86.core.ai.AiDataGrade;
import com.sleekydz86.core.ai.AiDataPolicy;
import com.sleekydz86.core.ai.AiPromptMasker;
import com.sleekydz86.core.ai.AiRequest;
import com.sleekydz86.core.ai.AiSource;
import com.sleekydz86.core.ai.AiTask;
import com.sleekydz86.core.ai.ForeignOrigin;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class AiDataPolicyTest {

    private final AiDataPolicy policy = new AiDataPolicy(new AiPromptMasker());

    @Test
    @DisplayName("등록된 경로가 만든 합성 데이터 G0는 허용한다")
    void syntheticProbeIsAllowed() {
        // given
        AiRequest request = AiPayloads.healthProbe();

        // when
        Optional<AiBlockReason> result = policy.check(request);

        // then
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("허용 필드와 숫자 값만 있는 운영 데이터 G1은 허용한다")
    void operationalMetricsAreAllowed() {
        // given
        AiRequest request = AiPayloads.opsMetrics(java.time.LocalDate.of(2026, 12, 16), 120, 3, 7, 1800, new java.math.BigDecimal("12.5"));

        // when
        Optional<AiBlockReason> result = policy.check(request);

        // then
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("출처나 등급이 없는 입력은 막는다")
    void unclassifiedIsBlocked() {
        // given
        AiRequest noSource = AiRequest.of(AiTask.SYNTHETIC_EVAL, null, AiDataGrade.G0_SYNTHETIC,
                Map.of("text", "가상"));
        AiRequest noGrade = AiRequest.of(AiTask.SYNTHETIC_EVAL, AiSource.SYNTHETIC_EVAL, null,
                Map.of("text", "가상"));

        // when
        Optional<AiBlockReason> first = policy.check(noSource);
        Optional<AiBlockReason> second = policy.check(noGrade);

        // then
        assertThat(first).contains(AiBlockReason.UNCLASSIFIED);
        assertThat(second).contains(AiBlockReason.UNCLASSIFIED);
    }

    @ParameterizedTest
    @EnumSource(value = AiDataGrade.class, names = {"G2_PSEUDONYMIZED", "G3_IDENTIFIABLE"})
    @DisplayName("가명 G2와 식별 G3 등급은 외부로 보내지 않는다")
    void pseudonymizedAndIdentifiableAreBlocked(AiDataGrade grade) {
        // given
        AiRequest request = AiRequest.of(AiTask.SYNTHETIC_EVAL, AiSource.SYNTHETIC_EVAL, grade,
                Map.of("caseId", "c1", "text", "진료 요약"));

        // when
        Optional<AiBlockReason> result = policy.check(request);

        // then
        assertThat(result).contains(AiBlockReason.GRADE_NOT_ALLOWED);
    }

    @Test
    @DisplayName("출처에 정해진 등급과 다르게 선언하면 막는다")
    void wrongGradeDeclarationIsBlocked() {
        // given
        AiRequest request = AiRequest.of(AiTask.SYNTHETIC_EVAL, AiSource.SYNTHETIC_EVAL,
                AiDataGrade.G1_OPERATIONAL, Map.of("caseId", "c1", "text", "가상"));

        // when
        Optional<AiBlockReason> result = policy.check(request);

        // then
        assertThat(result).contains(AiBlockReason.GRADE_MISMATCH);
    }

    @Test
    @DisplayName("출처에 허용되지 않은 작업에 쓰면 막는다")
    void wrongTaskIsBlocked() {
        // given
        AiRequest request = AiRequest.of(AiTask.PRESCRIPTION_EXPLANATION, AiSource.SYNTHETIC_EVAL,
                AiDataGrade.G0_SYNTHETIC, Map.of("caseId", "c1", "text", "가상"));

        // when
        Optional<AiBlockReason> result = policy.check(request);

        // then
        assertThat(result).contains(AiBlockReason.TASK_NOT_ALLOWED);
    }

    @Test
    @DisplayName("운영 데이터에 허용 목록에 없는 필드를 넣으면 막는다")
    void unknownFieldIsBlocked() {
        // given
        AiRequest request = AiRequest.of(AiTask.OPS_DAILY_SUMMARY, AiSource.OPS_METRICS,
                AiDataGrade.G1_OPERATIONAL, Map.of("date", "2026-12-16", "patientCount", "25"));

        // when
        Optional<AiBlockReason> result = policy.check(request);

        // then
        assertThat(result).contains(AiBlockReason.FIELD_NOT_ALLOWED);
    }

    @Test
    @DisplayName("운영 데이터 값에 문장이나 한글 이름이 들어가면 막는다")
    void freeTextInOperationalValueIsBlocked() {
        // given
        AiRequest request = AiRequest.of(AiTask.OPS_DAILY_SUMMARY, AiSource.OPS_METRICS,
                AiDataGrade.G1_OPERATIONAL, Map.of("date", "홍길동 환자"));

        // when
        Optional<AiBlockReason> result = policy.check(request);

        // then
        assertThat(result).contains(AiBlockReason.VALUE_NOT_ALLOWED);
    }

    @Test
    @DisplayName("합성 데이터라도 주민번호 연락처 이메일 형식이 보이면 가리지 않고 막는다")
    void personalDataPatternBlocksSynthetic() {
        // given
        AiRequest phone = syntheticWith("연락처 010-1234-5678");
        AiRequest rrn = syntheticWith("번호 900101-1234567");
        AiRequest email = syntheticWith("메일 someone@example.com");

        // when
        Optional<AiBlockReason> first = policy.check(phone);
        Optional<AiBlockReason> second = policy.check(rrn);
        Optional<AiBlockReason> third = policy.check(email);

        // then
        assertThat(first).contains(AiBlockReason.PERSONAL_DATA_DETECTED);
        assertThat(second).contains(AiBlockReason.PERSONAL_DATA_DETECTED);
        assertThat(third).contains(AiBlockReason.PERSONAL_DATA_DETECTED);
    }

    private static AiRequest syntheticWith(String text) {
        return AiRequest.of(AiTask.SYNTHETIC_EVAL, AiSource.SYNTHETIC_EVAL, AiDataGrade.G0_SYNTHETIC,
                Map.of("caseId", "case-01", "text", text));
    }

    @Test
    @DisplayName("합성 사례 번호가 목록에 없거나 문장이 목록과 다르면 막는다")
    void syntheticTextMustMatchCatalog() {
        // given
        AiRequest unknownCase = AiRequest.of(AiTask.SYNTHETIC_EVAL, AiSource.SYNTHETIC_EVAL,
                AiDataGrade.G0_SYNTHETIC, Map.of("caseId", "case-99", "text", "가상"));
        AiRequest changedText = AiRequest.of(AiTask.SYNTHETIC_EVAL, AiSource.SYNTHETIC_EVAL,
                AiDataGrade.G0_SYNTHETIC, Map.of("caseId", "case-01", "text", "실제 환자 홍길동 진단명 당뇨"));

        // when
        Optional<AiBlockReason> first = policy.check(unknownCase);
        Optional<AiBlockReason> second = policy.check(changedText);

        // then
        assertThat(first).contains(AiBlockReason.VALUE_NOT_ALLOWED);
        assertThat(second).contains(AiBlockReason.VALUE_NOT_ALLOWED);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> AiPayloads.syntheticEval("case-99")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("운영 데이터의 숫자 칸에 글자나 환자번호 모양이 들어가면 막는다")
    void operationalNumbersMustBeNumbers() {
        // given
        AiRequest nameInNumber = AiRequest.of(AiTask.OPS_DAILY_SUMMARY, AiSource.OPS_METRICS,
                AiDataGrade.G1_OPERATIONAL, Map.of("date", "2026-12-16", "calls", "Hong"));
        AiRequest badDate = AiRequest.of(AiTask.OPS_DAILY_SUMMARY, AiSource.OPS_METRICS,
                AiDataGrade.G1_OPERATIONAL, Map.of("date", "PatientA", "calls", "3"));
        AiRequest badCost = AiRequest.of(AiTask.OPS_DAILY_SUMMARY, AiSource.OPS_METRICS,
                AiDataGrade.G1_OPERATIONAL, Map.of("date", "2026-12-16", "costWon", "12abc"));

        // when
        Optional<AiBlockReason> first = policy.check(nameInNumber);
        Optional<AiBlockReason> second = policy.check(badDate);
        Optional<AiBlockReason> third = policy.check(badCost);

        // then
        assertThat(first).contains(AiBlockReason.VALUE_NOT_ALLOWED);
        assertThat(second).contains(AiBlockReason.VALUE_NOT_ALLOWED);
        assertThat(third).contains(AiBlockReason.VALUE_NOT_ALLOWED);
    }

    @Test
    @DisplayName("개인정보 형식 탐지는 국제 번호와 구분자 없는 지역번호도 잡는다")
    void detectorCoversMoreFormats() {
        // given
        AiPromptMasker detector = new AiPromptMasker();

        // when
        // then
        assertThat(detector.containsPersonalData("+82 10-1234-5678")).isTrue();
        assertThat(detector.containsPersonalData("+821012345678")).isTrue();
        assertThat(detector.containsPersonalData("0212345678")).isTrue();
        assertThat(detector.containsPersonalData("0311234567")).isTrue();
        assertThat(detector.containsPersonalData("900101-1234567")).isTrue();
        assertThat(detector.containsPersonalData("2026-12-16 calls 120")).isFalse();
    }

    @Test
    @DisplayName("등록된 경로가 아닌 클래스가 만든 요청은 등급이 맞아도 막는다")
    void foreignOriginIsBlocked() {
        // given
        AiRequest request = ForeignOrigin.build();

        // when
        Optional<AiBlockReason> result = policy.check(request);

        // then
        assertThat(result).contains(AiBlockReason.ORIGIN_NOT_ALLOWED);
    }
}
