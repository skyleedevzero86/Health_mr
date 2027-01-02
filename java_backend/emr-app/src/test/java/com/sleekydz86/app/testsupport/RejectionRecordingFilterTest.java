package com.sleekydz86.app.testsupport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RejectionRecordingFilterTest {

    @ParameterizedTest
    @CsvSource({"900101-1234567", "9001011234567", "010-6200-0001", "01062000001", "someone@example.com", "M12345678",
            "eyJhbGciOiJIUzUxMiJ9.eyJzdWIiOiI3In0.abc_DEF-123", "3f2b8c1e-77aa-4b0f-9c1d-0a1b2c3d4e5f", "20270012", "12가3456"})
    @DisplayName("거절 기록에는 주민번호와 연락처와 이메일과 여권번호와 토큰과 환자 번호와 차량 번호가 남지 않는다")
    void personalAndSecretValuesAreHidden(String secret) {
        // given
        String message = "처리할 수 없습니다. 값=" + secret + " 입니다.";

        // when
        String kept = RejectionRecordingFilter.hide(message);

        // then
        assertThat(kept).doesNotContain(secret).startsWith("처리할 수 없습니다.").endsWith("입니다.").contains("{");
    }

    @ParameterizedTest
    @CsvSource({"3f2b8c1e77aa4b0f9c1d9001011234567a9bfe12345f1cb4", "3f2b8c1e77aa4b0f9c1d0a1b2c3d4e5f", "aa010620000013f2b8c1e77aa4b0f9c1d0a1b2c3d4e5f"})
    @DisplayName("무작위 번호 안에 주민번호나 전화번호처럼 보이는 숫자가 우연히 들어 있어도 늘 같은 표시 하나로 바뀐다")
    void randomIdAlwaysBecomesOneMark(String id) {
        // given
        String path = "/api/staff-invites/" + id + "/cancel";

        // when
        String kept = RejectionRecordingFilter.hide(path);

        // then
        assertThat(kept).isEqualTo("/api/staff-invites/{긴 값}/cancel");
    }

    @Test
    @DisplayName("알 수 없는 모양의 본문은 내용을 적지 않고 오류 칸의 값도 적지 않는다")
    void unknownBodyIsNotKept() throws Exception {
        // given
        RejectionRecordingFilter filter = new RejectionRecordingFilter();
        RejectionRecordingFilter.clear();

        // when
        filter.doFilter(new MockHttpServletRequest("GET", "/api/plain"), new MockHttpServletResponse(), (request, response) -> {
            ((jakarta.servlet.http.HttpServletResponse) response).setStatus(400);
            response.getWriter().write("남도현 님의 기록");
        });
        filter.doFilter(new MockHttpServletRequest("GET", "/api/fields"), new MockHttpServletResponse(), (request, response) -> {
            ((jakarta.servlet.http.HttpServletResponse) response).setStatus(400);
            response.getWriter().write("{\"errorCode\":\"VALIDATION_ERROR\",\"message\":\"확인해 주세요\",\"details\":{\"patientName\":\"남도현\"}}");
        });
        Set<String> kept = RejectionRecordingFilter.seen();
        RejectionRecordingFilter.clear();

        // then
        assertThat(kept).containsExactlyInAnyOrder("GET /api/plain\t400\t코드 없음\t알 수 없는 본문",
                "GET /api/fields\t400\tVALIDATION_ERROR\t확인해 주세요 [patientName]");
    }
}
