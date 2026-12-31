package com.sleekydz86.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;

@Getter
@Schema(name = "PasswordResetMailRequest")
public class PasswordResetRequest {
    @NotBlank(message = "아이디는 필수항목입니다.")
    private String loginId;

    @NotBlank(message = "이메일은 필수항목입니다.")
    @Email(message = "유효한 이메일을 입력해주세요.")
    private String email;
}
