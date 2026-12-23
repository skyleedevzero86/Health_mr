package com.sleekydz86.core.common;

import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerExposureTest {

    @Test
    @DisplayName("예상하지 못한 오류 응답은 예외 이름과 원문과 스택 추적을 담지 않는다")
    void unexpectedErrorResponseHidesInternals() throws Exception {
        // given
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/patient/1");

        // when
        ResponseEntity<?> response = handler.handleException(new IllegalStateException("internal-detail-7391"), request);
        String body = Jackson2ObjectMapperBuilder.json().build().writeValueAsString(response.getBody());

        // then
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(body).contains("INTERNAL_SERVER_ERROR")
                .doesNotContain("stackTrace").doesNotContain("internal-detail-7391")
                .doesNotContain("IllegalStateException").doesNotContain("com.sleekydz86");
    }
}
