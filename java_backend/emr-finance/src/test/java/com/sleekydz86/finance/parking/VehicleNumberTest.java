package com.sleekydz86.finance.parking;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class VehicleNumberTest {

    @ParameterizedTest
    @ValueSource(strings = {"12가3456", "123가4567", "서울12가3456", "12 가 3456", "12-가-3456", " 서울 12 가 3456 ", "69배1234"})
    @DisplayName("신형 구형 지역명 전기차 번호판과 공백 하이픈 표기는 통과한다")
    void validFormatsAreAccepted(String raw) {
        // given
        // when
        String normalized = VehicleNumber.normalize(raw);

        // then
        assertThat(normalized).doesNotContain(" ").doesNotContain("-");
        assertThat(normalized).matches(".*[0-9]{4}$");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "가1234", "1가3456", "12가345", "12가34567", "12a3456", "서울1가3456", "하와이12가3456", "12가34 56 78"})
    @DisplayName("형식이 맞지 않는 번호는 값을 드러내지 않는 메시지로 거절한다")
    void invalidFormatsAreRejected(String raw) {
        // given
        // when
        Throwable thrown = catchThrowable(() -> VehicleNumber.normalize(raw));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
        assertThat(thrown.getMessage()).doesNotContain(raw.strip().isEmpty() ? "zzzz" : raw.strip());
    }

    @Test
    @DisplayName("null 은 거절한다")
    void nullIsRejected() {
        // given
        // when
        Throwable thrown = catchThrowable(() -> VehicleNumber.normalize(null));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
    }

    @Test
    @DisplayName("공백과 하이픈 표기가 달라도 같은 번호로 정규화된다")
    void differentNotationsNormalizeToSameValue() {
        // given
        String compact = "서울12가3456";
        String spaced = "서울 12 가 3456";
        String hyphen = "서울-12-가-3456";

        // when
        String a = VehicleNumber.normalize(compact);
        String b = VehicleNumber.normalize(spaced);
        String c = VehicleNumber.normalize(hyphen);

        // then
        assertThat(a).isEqualTo(b).isEqualTo(c);
    }

    @Test
    @DisplayName("마스킹은 뒤 네 자리 중 앞 두 자리를 가린다")
    void maskHidesMiddleDigits() {
        // given
        String normalized = VehicleNumber.normalize("12가3456");
        String regional = VehicleNumber.normalize("서울12가3456");

        // when
        String masked = VehicleNumber.mask(normalized);
        String regionalMasked = VehicleNumber.mask(regional);

        // then
        assertThat(masked).isEqualTo("12가**56");
        assertThat(regionalMasked).isEqualTo("서울12가**56");
    }

    @Test
    @DisplayName("같은 번호라도 기관이 다르면 블라인드 색인이 달라 기관 간 추적이 되지 않는다")
    void blindIndexDiffersByInstitution() {
        // given
        BlindIndexService blindIndex = new BlindIndexService("test-hmac-key-for-vehicle");
        String normalized = VehicleNumber.normalize("12가3456");

        // when
        String t1 = blindIndex.hmacVehicleNo("T001", normalized);
        String t1Again = blindIndex.hmacVehicleNo("T001", normalized);
        String t2 = blindIndex.hmacVehicleNo("T002", normalized);

        // then
        assertThat(t1).isNotNull().isEqualTo(t1Again);
        assertThat(t1).isNotEqualTo(t2);
        assertThat(t1).doesNotContain("12가3456");
    }
}
