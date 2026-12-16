package com.sleekydz86.core.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class AiErrorClassifierTest {

    @Test
    @DisplayName("상태 코드별로 오류 종류를 나눈다")
    void classifiesByStatus() {
        // given
        // when
        // then
        assertThat(AiErrorClassifier.byStatus(429, false).kind()).isEqualTo(AiErrorKind.RATE_LIMITED);
        assertThat(AiErrorClassifier.byStatus(429, true).kind()).isEqualTo(AiErrorKind.SPEND_LIMIT);
        assertThat(AiErrorClassifier.byStatus(529, false).kind()).isEqualTo(AiErrorKind.SERVER_ERROR);
        assertThat(AiErrorClassifier.byStatus(500, false).kind()).isEqualTo(AiErrorKind.SERVER_ERROR);
        assertThat(AiErrorClassifier.byStatus(401, false).kind()).isEqualTo(AiErrorKind.CLIENT_ERROR);
        assertThat(AiErrorClassifier.byStatus(408, false).kind()).isEqualTo(AiErrorKind.TIMEOUT);
    }

    @Test
    @DisplayName("감싼 예외 안쪽의 시간 초과와 입출력 오류를 찾는다")
    void findsNestedCauses() {
        // given
        RuntimeException timeout = new RuntimeException(new TimeoutException("t"));
        RuntimeException io = new RuntimeException(new IOException("reset"));

        // when
        AiErrorClassifier.Classified first = AiErrorClassifier.classify(timeout);
        AiErrorClassifier.Classified second = AiErrorClassifier.classify(io);
        AiErrorClassifier.Classified third = AiErrorClassifier.classify(new IllegalStateException("x"));

        // then
        assertThat(first.kind()).isEqualTo(AiErrorKind.TIMEOUT);
        assertThat(second.kind()).isEqualTo(AiErrorKind.IO_ERROR);
        assertThat(third.kind()).isEqualTo(AiErrorKind.UNKNOWN);
    }

    @Test
    @DisplayName("같은 모델 재시도는 속도 제한과 서버 오류와 입출력 오류만 한다")
    void retryableKinds() {
        // given
        // when
        // then
        assertThat(AiErrorKind.RATE_LIMITED.retryableOnSameModel()).isTrue();
        assertThat(AiErrorKind.SERVER_ERROR.retryableOnSameModel()).isTrue();
        assertThat(AiErrorKind.SPEND_LIMIT.retryableOnSameModel()).isFalse();
        assertThat(AiErrorKind.TIMEOUT.retryableOnSameModel()).isFalse();
        assertThat(AiErrorKind.CLIENT_ERROR.retryableOnSameModel()).isFalse();
    }
}
