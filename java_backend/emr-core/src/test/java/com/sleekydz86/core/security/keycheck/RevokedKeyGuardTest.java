package com.sleekydz86.core.security.keycheck;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RevokedKeyGuardTest {

    private static final String REVOKED = "sample-revoked-value";

    @Test
    @DisplayName("폐기된 키가 설정되면 시작을 막고 오류에 키 값을 남기지 않는다")
    void revokedKeyIsRejectedWithoutValue() {
        // given
        Set<String> revoked = Set.of(RevokedKeyGuard.fingerprint(REVOKED));

        // when
        // then
        for (String name : new String[]{"encryption.secret-key", "encryption.hmac-key", "jwt.secret"}) {
            assertThatThrownBy(() -> RevokedKeyGuard.requireNotRevoked(Map.of(name, " " + REVOKED + " "), revoked))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(name)
                    .hasMessageNotContaining(REVOKED);
        }
    }

    @Test
    @DisplayName("폐기된 키에서 Base64 채움 문자를 빼도 시작을 막는다")
    void revokedKeyWithoutPaddingIsRejected() {
        // given
        byte[] bytes = "sample-revoked-bytes-for-padding".getBytes(StandardCharsets.UTF_8);
        String withoutPadding = Base64.getEncoder().withoutPadding().encodeToString(bytes);
        Set<String> revoked = Set.of(RevokedKeyGuard.fingerprint(bytes));

        // when
        // then
        assertThat(Base64.getEncoder().encodeToString(bytes)).isNotEqualTo(withoutPadding);
        assertThatThrownBy(() -> RevokedKeyGuard.requireNotRevoked(Map.of("jwt.secret", withoutPadding), revoked))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("폐기 목록에는 지문만 있고 목록에 없는 키는 통과한다")
    void listHoldsFingerprintsOnly() {
        // given
        Set<String> revoked = RevokedKeyGuard.load();

        // when
        // then
        assertThat(revoked).isNotEmpty().allMatch(line -> line.matches("[0-9a-f]{64}"));
        assertThatCode(() -> new RevokedKeyGuard("new-encryption-value", "new-hmac-value", "")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("시험이 받은 키는 규격에 맞고 폐기된 키가 아니다")
    void testRunUsesGeneratedKeys() {
        // given
        String encryption = System.getenv("ENCRYPTION_SECRET_KEY");
        String hmac = System.getenv("ENCRYPTION_HMAC_KEY");
        String jwt = System.getenv("JWT_SECRET");

        // when
        // then
        assertThat(encryption != null && hmac != null && jwt != null).as("Gradle 이 시험 키를 넘겼는지").isTrue();
        assertThat(Base64.getDecoder().decode(encryption).length).isEqualTo(32);
        assertThat(Base64.getDecoder().decode(jwt).length).isEqualTo(64);
        assertThat(hmac.isBlank() || hmac.equals(encryption)).as("해시 키가 비었거나 암호화 키와 같은지").isFalse();
        assertThatCode(() -> new RevokedKeyGuard(encryption, hmac, jwt)).doesNotThrowAnyException();
    }
}
