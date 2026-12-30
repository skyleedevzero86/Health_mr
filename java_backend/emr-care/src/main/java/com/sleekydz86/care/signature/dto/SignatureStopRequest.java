package com.sleekydz86.care.signature.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "내 서명 사용 중지 요청")
public record SignatureStopRequest(
        @Schema(description = "본인 확인용 로그인 비밀번호", requiredMode = Schema.RequiredMode.REQUIRED)
        String password) {

    @Override
    public String toString() {
        return "SignatureStopRequest[]";
    }
}
