package com.sleekydz86.domain.common.valueobject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@DisplayName("연락처 형식 오류 문구")
class ContactFormatErrorTest {

    @Test
    @DisplayName("형식이 틀린 이메일과 전화번호는 거절하되 입력한 값을 오류 문구에 담지 않는다")
    void errorMessageHasNoInput() {
        // given
        String email = "hana.kim@hospital";
        String phone = "010-12-34567890";

        // when
        Throwable emailError = catchThrowable(() -> Email.of(email));
        Throwable phoneError = catchThrowable(() -> PhoneNumber.of(phone));

        // then
        assertThat(emailError).isInstanceOf(IllegalArgumentException.class).hasMessage("올바른 이메일 형식이 아닙니다.");
        assertThat(phoneError).isInstanceOf(IllegalArgumentException.class).hasMessage("올바른 전화번호 형식이 아닙니다.");
    }
}
